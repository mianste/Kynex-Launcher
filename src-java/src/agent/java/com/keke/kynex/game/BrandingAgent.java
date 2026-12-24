package com.keke.kynex.game;

import java.io.File;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Load the display adapter with its own ASM, independent of the game's loader. */
public final class BrandingAgent {
    public static void premain(String encoded, Instrumentation instrumentation) {
        try {
            URL agent = BrandingAgent.class.getProtectionDomain().getCodeSource().getLocation();
            File folder = new File(agent.toURI()).getParentFile();
            URL asm = new File(folder, "kxl-branding-asm.jar").toURI().toURL();
            URLClassLoader loader = new URLClassLoader(new URL[]{agent, asm}, Instrumentation.class.getClassLoader());
            String name = "com.keke.kynex.game.BrandingTransformer";
            String suffix = encoded == null ? "" : new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
            ClassFileTransformer adapter = (ClassFileTransformer) loader.loadClass(name).getConstructor(String.class).newInstance(suffix);
            instrumentation.addTransformer(adapter);
        } catch (Exception | LinkageError unavailable) {
            System.err.println("KXL version display: " + unavailable);
        }
    }
}
