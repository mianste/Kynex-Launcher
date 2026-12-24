package com.keke.kynex.game;

import java.lang.instrument.ClassFileTransformer;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import static org.objectweb.asm.Opcodes.*;

/** Adds launcher attribution at Minecraft's menu text, after the loader has transformed its classes. */
public final class BrandingTransformer implements ClassFileTransformer {
    private static final String STRING = "java/lang/String";
    private static final String FORMAT = "kynex$formatVersion";
    private static final String PATTERN = "kynex$versionPattern";
    private static final String REGEX = "Ljava/util/regex/Pattern;";
    private static final String STRING_TRANSFORM = "(Ljava/lang/String;)Ljava/lang/String;";
    private static final String VERSION_PREFIX =
        "^(Minecraft (?:(?:Alpha|Beta|Classic|Indev|Infdev) )?(?:[0-9]|v[0-9])[^\\s/(（]*+"
        + "(?: (?i:(?:experimental )?Snapshot|Pre-Release|Release Candidate) [0-9]++)?+)(?!/kxl(?:\\b|$))";
    private static final byte[] SINGLEPLAYER = ascii("menu.singleplayer");
    private static final byte[] MULTIPLAYER = ascii("menu.multiplayer");
    private static final byte[] OPTIONS = ascii("menu.options");
    private static final byte[] QUIT = ascii("menu.quit");
    private static final byte[] OLD_LOGO = ascii("title/mclogo.png");
    private static final byte[] GAME_NAME = ascii("Minecraft ");
    private final String suffix;

    public BrandingTransformer(String suffix) { this.suffix = suffix; }

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> previous,
                                      ProtectionDomain domain, byte[] bytes) {
        if (name == null) return null;
        boolean window = !suffix.isEmpty() && name.equals("net/minecraft/client/Minecraft");
        boolean forge = name.equals("net/minecraftforge/fml/common/FMLCommonHandler")
            || name.equals("cpw/mods/fml/common/FMLCommonHandler")
            || (name.endsWith("/BrandingControl")
                && (name.startsWith("net/minecraftforge/") || name.startsWith("net/neoforged/")));
        boolean menu = isMenu(name, bytes);
        if (!window && !forge && !menu) return null;
        try {
            ClassReader reader = new ClassReader(bytes);
            Map<String, Integer> locals = new HashMap<>();
            if (menu) reader.accept(new LocalCounts(locals), ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            VersionClass visitor = new VersionClass(writer, name, window, forge, menu, locals, suffix);
            reader.accept(visitor, 0);
            return visitor.changed ? writer.toByteArray() : null;
        } catch (RuntimeException | LinkageError incompatible) {
            System.err.println("KXL version display: " + name + ": " + incompatible);
            return null;
        }
    }

    private static boolean isMenu(String name, byte[] bytes) {
        if (name.equals("net/minecraft/client/gui/screens/TitleScreen")
            || name.equals("net/minecraft/client/gui/GuiMainMenu")) return true;
        // Obfuscated vanilla names change between releases. Menu translation keys survive remapping.
        if (name.indexOf('/') >= 0 && !name.startsWith("net/minecraft/")) return false;
        if (contains(bytes, SINGLEPLAYER) && contains(bytes, MULTIPLAYER)
            && (contains(bytes, OPTIONS) || contains(bytes, QUIT))) return true;
        // Early menus predate translation keys.
        return name.indexOf('/') < 0 && contains(bytes, OLD_LOGO) && contains(bytes, GAME_NAME);
    }

    private static byte[] ascii(String text) { return text.getBytes(StandardCharsets.US_ASCII); }

    private static boolean contains(byte[] bytes, byte[] text) {
        for (int i = 0; i <= bytes.length - text.length; i++) {
            if (bytes[i] != text[0]) continue;
            int j = 1;
            while (j < text.length && bytes[i + j] == text[j]) j++;
            if (j == text.length) return true;
        }
        return false;
    }

    static final class LocalCounts extends ClassVisitor {
        private final Map<String, Integer> locals;

        LocalCounts(Map<String, Integer> locals) {
            super(Opcodes.ASM9);
            this.locals = locals;
        }

        @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                   String signature, String[] exceptions) {
            return new CountMethod(locals, name + descriptor);
        }
    }

    static final class CountMethod extends MethodVisitor {
        private final Map<String, Integer> locals;
        private final String key;

        CountMethod(Map<String, Integer> locals, String key) {
            super(Opcodes.ASM9);
            this.locals = locals;
            this.key = key;
        }

        @Override public void visitMaxs(int stack, int count) { locals.put(key, count); }
    }

    static final class VersionClass extends ClassVisitor {
        final String owner;
        final String suffix;
        private final boolean window, forge, menu;
        private final Map<String, Integer> locals;
        boolean changed;
        boolean formatsText;

        VersionClass(ClassVisitor writer, String owner, boolean window, boolean forge, boolean menu,
                     Map<String, Integer> locals, String suffix) {
            super(Opcodes.ASM9, writer);
            this.owner = owner;
            this.window = window;
            this.forge = forge;
            this.menu = menu;
            this.locals = locals;
            this.suffix = suffix;
        }

        @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                   String signature, String[] exceptions) {
            MethodVisitor output = super.visitMethod(access, name, descriptor, signature, exceptions);
            boolean title = window && "createTitle".equals(name) && "()Ljava/lang/String;".equals(descriptor);
            boolean branding = forge && "computeBranding".equals(name) && "()V".equals(descriptor);
            // In modded clients the render method can include injected helpers that also draw the version.
            Integer count = menu ? locals.get(name + descriptor) : null;
            if (!title && !branding && count == null) return output;
            return new VersionMethod(output, this, title, branding, count);
        }

        @Override public void visitEnd() {
            if (formatsText) {
                // Keep the compiled expression on the screen class, out of the per-frame draw work.
                super.visitField(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, PATTERN, REGEX, null, null).visitEnd();
                MethodVisitor method = super.visitMethod(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC,
                    FORMAT, STRING_TRANSFORM, null, null);
                Label checkPrefix = new Label();
                Label format = new Label();
                Label ready = new Label();
                method.visitCode();
                method.visitVarInsn(ALOAD, 0);
                method.visitJumpInsn(IFNONNULL, checkPrefix);
                method.visitInsn(ACONST_NULL);
                method.visitInsn(ARETURN);
                method.visitLabel(checkPrefix);
                method.visitFrame(F_SAME, 0, null, 0, null);
                method.visitVarInsn(ALOAD, 0);
                method.visitLdcInsn("Minecraft ");
                method.visitMethodInsn(INVOKEVIRTUAL, STRING, "startsWith", "(Ljava/lang/String;)Z", false);
                method.visitJumpInsn(IFNE, format);
                method.visitVarInsn(ALOAD, 0);
                method.visitInsn(ARETURN);
                method.visitLabel(format);
                method.visitFrame(F_SAME, 0, null, 0, null);
                method.visitFieldInsn(GETSTATIC, owner, PATTERN, REGEX);
                method.visitJumpInsn(IFNONNULL, ready);
                method.visitLdcInsn(VERSION_PREFIX);
                method.visitMethodInsn(INVOKESTATIC, "java/util/regex/Pattern", "compile",
                    "(Ljava/lang/String;)" + REGEX, false);
                method.visitFieldInsn(PUTSTATIC, owner, PATTERN, REGEX);
                method.visitLabel(ready);
                method.visitFrame(F_SAME, 0, null, 0, null);
                method.visitFieldInsn(GETSTATIC, owner, PATTERN, REGEX);
                method.visitVarInsn(ALOAD, 0);
                method.visitMethodInsn(INVOKEVIRTUAL, "java/util/regex/Pattern", "matcher",
                    "(Ljava/lang/CharSequence;)Ljava/util/regex/Matcher;", false);
                method.visitLdcInsn("$1/kxl");
                method.visitMethodInsn(INVOKEVIRTUAL, "java/util/regex/Matcher", "replaceFirst", STRING_TRANSFORM, false);
                method.visitInsn(ARETURN);
                method.visitMaxs(0, 0);
                method.visitEnd();
            }
            super.visitEnd();
        }
    }

    static final class VersionMethod extends MethodVisitor {
        private final VersionClass patch;
        private final boolean title, branding;
        private final Integer locals;

        VersionMethod(MethodVisitor output, VersionClass patch, boolean title, boolean branding, Integer locals) {
            super(Opcodes.ASM9, output);
            this.patch = patch;
            this.title = title;
            this.branding = branding;
            this.locals = locals;
        }

        @Override public void visitInsn(int opcode) {
            if (title && opcode == ARETURN) {
                visitLdcInsn(" - .*");
                visitLdcInsn("");
                super.visitMethodInsn(INVOKEVIRTUAL, STRING, "replaceFirst",
                    "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", false);
                append(patch.suffix);
            }
            super.visitInsn(opcode);
        }

        @Override public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... args) {
            super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
            if (branding && "java/lang/invoke/StringConcatFactory".equals(bootstrap.getOwner())
                    && args.length > 0 && args[0] instanceof String && "Minecraft \u0001".equals(args[0])) {
                append("/kxl");
            }
        }

        @Override public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean itf) {
            Type[] args = Type.getArgumentTypes(descriptor);
            if (locals != null && !owner.startsWith("java/") && !name.equals("<init>")) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i].equals(Type.getObjectType(STRING)) && rendersText(args, i, descriptor, opcode)) {
                        // Keep the receiver and earlier arguments. Temporaries are dead after the draw call.
                        int slot = locals;
                        for (int j = args.length - 1; j > i; j--) {
                            super.visitVarInsn(args[j].getOpcode(ISTORE), slot);
                            slot += args[j].getSize();
                        }
                        formatText();
                        for (int j = i + 1; j < args.length; j++) {
                            slot -= args[j].getSize();
                            super.visitVarInsn(args[j].getOpcode(ILOAD), slot);
                        }
                        break;
                    }
                }
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, itf);
            if (branding && "()Ljava/lang/String;".equals(descriptor)
                    && (name.equals("getMCVersionString") || (owner.equals("java/lang/StringBuilder") && name.equals("toString"))))
                formatText();
        }

        private static boolean rendersText(Type[] args, int text, String descriptor, int opcode) {
            if (text + 2 < args.length) {
                return coordinate(args[text + 1]) && coordinate(args[text + 2]);
            }
            Type result = Type.getReturnType(descriptor);
            return opcode == INVOKESTATIC && args.length == 1 && result.getSort() == Type.OBJECT
                && !result.getInternalName().startsWith("java/");
        }

        private static boolean coordinate(Type type) {
            return type == Type.INT_TYPE || type == Type.FLOAT_TYPE || type == Type.DOUBLE_TYPE;
        }

        private void formatText() {
            super.visitMethodInsn(INVOKESTATIC, patch.owner, FORMAT, STRING_TRANSFORM, false);
            patch.formatsText = true;
            patch.changed = true;
        }

        private void append(String text) {
            visitLdcInsn(text);
            super.visitMethodInsn(INVOKEVIRTUAL, STRING, "concat", STRING_TRANSFORM, false);
            patch.changed = true;
        }
    }
}
