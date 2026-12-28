package com.keke.kynex.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class GameBrandingTest {
    @Test void decoratesLegacyForgeAndObfuscatedVanillaOnJava8Bytecode(@TempDir Path root) throws Exception {
        Path loader = Files.writeString(root.resolve("Loader.java"), """
            package net.minecraftforge.fml.common;
            public class Loader {
                String getMCVersionString() { return "Minecraft 1.8.9"; }
            }
            """);
        Path common = Files.writeString(root.resolve("FMLCommonHandler.java"), """
            package net.minecraftforge.fml.common;
            public class FMLCommonHandler {
                public String text;
                public void computeBranding() { text = new Loader().getMCVersionString() + "|MCP 9.19|3 mods loaded"; }
                public String unmarkedVersion() { return new Loader().getMCVersionString(); }
            }
            """);
        Path early = Files.writeString(root.resolve("OldMenu.java"), """
            public class OldMenu {
                static final String LOGO = "/title/mclogo.png";
                static String render() { return abc.draw("Minecraft Alpha v1.2.6", 2, 4, 0xffffff); }
            }
            """);
        Path screen = Files.writeString(root.resolve("abc.java"), """
            import net.minecraftforge.fml.common.FMLCommonHandler;
            public class abc {
                static final String S = "menu.singleplayer", M = "menu.multiplayer", O = "menu.options";
                static String draw(String text, int x, int y, int color) { return text; }
                static String render(String text, boolean alt) {
                    if (alt) return draw(text, 8, 9, 0xffffff);
                    return draw(text, 2, 4, 0);
                }
                public static void main(String[] args) {
                    FMLCommonHandler forge = new FMLCommonHandler();
                    forge.computeBranding();
                    if (!"Minecraft 1.8.9/kxl|MCP 9.19|3 mods loaded".equals(forge.text))
                        throw new AssertionError(forge.text);
                    if (!"Minecraft 1.8.9".equals(forge.unmarkedVersion()))
                        throw new AssertionError(forge.unmarkedVersion());
                    if (!"Minecraft Beta 1.7.3/kxl".equals(render("Minecraft Beta 1.7.3", false)))
                        throw new AssertionError(render("Minecraft Beta 1.7.3", false));
                    if (!"Minecraft Alpha v1.2.6/kxl".equals(OldMenu.render())) throw new AssertionError(OldMenu.render());
                    if (!"Minecraft 26.4 Snapshot 7/kxl (3 mods)".equals(render("Minecraft 26.4 Snapshot 7 (3 mods)", true)))
                        throw new AssertionError(render("Minecraft 26.4 Snapshot 7 (3 mods)", true));
                    if (render(null, true) != null || !S.equals(render(S, false))) throw new AssertionError();
                }
            }
            """);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "8", "-encoding", "UTF-8",
            "-d", root.toString(), loader.toString(), common.toString(), early.toString(), screen.toString()));
        verify(root, "", "abc");
    }

    @Test void marksBothForgeBrandingFormats(@TempDir Path root) throws Exception {
        for (String namespace : new String[]{"net.minecraftforge", "net.neoforged.neoforge"}) {
            Path control = Files.writeString(root.resolve("BrandingControl.java"), """
                package %s.internal;
                public class BrandingControl {
                    static String version = "1.21.1";
                    static String modern, old, other;
                    static void computeBranding() {
                        modern = "Minecraft " + version;
                        old = new StringBuilder("Minecraft ").append(version).toString();
                        other = new StringBuilder("Forge ").append(version).toString();
                    }
                    public static void main(String[] args) {
                        computeBranding();
                        if (!"Minecraft 1.21.1/kxl".equals(modern) || !modern.equals(old)
                                || !"Forge 1.21.1".equals(other)) throw new AssertionError(modern + old + other);
                    }
                }
                """.formatted(namespace));
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", root.toString(), control.toString()));
            verify(root, "", namespace + ".internal.BrandingControl");
        }
    }

    @Test void runsInGameJvmAndKeepsVersionAndModCount(@TempDir Path temp) throws Exception {
        Path root = Files.createDirectory(temp.resolve("游戏 26.2"));
        Path menu = Files.writeString(root.resolve("TitleScreen.java"), """
            package net.minecraft.client.gui.screens;
            public class TitleScreen {
                public static String line(String version, int count) {
                    String base = "Minecraft " + version;
                    return draw(base + " (" + count + " 个模组)", 2, 4, 0xffffff);
                }
                private static String draw(String text, int x, int y, int color) { return text; }
            }
            """);
        Path game = Files.writeString(root.resolve("Minecraft.java"), """
            package net.minecraft.client;
            public class Minecraft {
                static String state = "";
                private static String createTitle() { return "Minecraft* 26.2" + state; }
                public static void main(String[] args) {
                    String menu = net.minecraft.client.gui.screens.TitleScreen.line("26.2", 98);
                    if (!menu.equals("Minecraft 26.2/kxl (98 个模组)")) throw new AssertionError(menu);
                    String marked = net.minecraft.client.gui.screens.TitleScreen.line("1.21.1/kxl", 0);
                    if (!marked.equals("Minecraft 1.21.1/kxl (0 个模组)")) throw new AssertionError(marked);
                    for (String s : new String[]{"", " - 单人游戏", " - 多人游戏", ""}) {
                        state = s;
                        if (!createTitle().equals("Minecraft* 26.2" + (args.length == 0 ? s : "(珂珂)")))
                            throw new AssertionError(createTitle());
                    }
                }
            }
            """);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8",
            "-d", root.toString(), menu.toString(), game.toString()));
        for (String suffix : new String[]{"(珂珂)", ""}) verify(root, suffix, "net.minecraft.client.Minecraft");
    }

    @Test void usesPrivateTemporaryDirectoryForInvalidAgentPaths(@TempDir Path temp) throws Exception {
        Path dir;
        try (var workspace = LaunchWorkspace.create(Files.createDirectory(temp.resolve("a=b")))) {
            dir = workspace.brandingDirectory();
            assertFalse(dir.startsWith(workspace.natives));
            assertEquals(dir, workspace.brandingDirectory());
            GameBranding.argument(dir, "");
        }
        assertFalse(Files.exists(dir));
    }

    private static void verify(Path root, String suffix, String main) throws Exception {
        try (var workspace = LaunchWorkspace.create(root)) {
            verify(root, suffix, main, workspace.brandingDirectory());
        }
    }

    private static void verify(Path root, String suffix, String main, Path dir) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-Xverify:all", GameBranding.argument(dir, suffix), "-cp", ".", main).directory(root.toFile());
        if (!suffix.isEmpty()) process.command().add("custom");
        var runner = process.redirectErrorStream(true).start();
        try {
            assertTrue(runner.waitFor(15, TimeUnit.SECONDS));
            assertEquals(0, runner.exitValue(), () -> runner.inputReader().lines().collect(java.util.stream.Collectors.joining("\n")));
        } finally {
            runner.destroyForcibly();
        }
    }
}
