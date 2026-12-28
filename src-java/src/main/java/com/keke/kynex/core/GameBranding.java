package com.keke.kynex.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/** Package only the display adapter in this launch's private temporary directory. */
final class GameBranding {
    private static final String AGENT = "com.keke.kynex.game.BrandingAgent";
    private static final String PACKAGE = "com/keke/kynex/game/";
    private GameBranding() {}

    record Title(String version, String suffix) {}

    static boolean usable(Path directory) {
        String path = directory.toString();
        return !path.contains("=") && java.nio.charset.Charset.forName(
            System.getProperty("native.encoding", "UTF-8"), StandardCharsets.US_ASCII).newEncoder().canEncode(path);
    }

    static String argument(Path directory, String suffix) throws IOException {
        Path file = directory.resolve("kxl-branding.jar");
        if (!usable(file)) throw new IOException("系统编码无法表示 Java 代理路径或路径含等号");
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Premain-Class", AGENT);
        try (var source = resource("game-branding/asm.jar")) {
            Files.copy(source, directory.resolve("kxl-branding-asm.jar"));
        }
        try (var jar = new JarOutputStream(Files.newOutputStream(file, java.nio.file.StandardOpenOption.CREATE_NEW), manifest)) {
            for (String name : java.util.List.of("BrandingAgent", "BrandingTransformer", "BrandingTransformer$LocalCounts",
                    "BrandingTransformer$CountMethod", "BrandingTransformer$VersionClass", "BrandingTransformer$VersionMethod")) {
                String entry = PACKAGE + name + ".class";
                jar.putNextEntry(new JarEntry(entry));
                try (var source = resource(entry)) {
                    source.transferTo(jar);
                }
            }
        }
        return "-javaagent:" + file + "=" + Base64.getEncoder().encodeToString(suffix.getBytes(StandardCharsets.UTF_8));
    }

    private static java.io.InputStream resource(String entry) throws IOException {
        var stream = GameBranding.class.getResourceAsStream("/" + entry);
        if (stream == null) throw new IOException("缺少游戏版本标记组件：" + entry);
        return stream;
    }
}
