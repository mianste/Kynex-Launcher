package com.keke.kynex.core;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

/** Maintains the title of windows owned by this launch, including recreated fullscreen windows. */
final class GameWindowTitle {
    private final String suffix;
    private String base;
    private Pointer gameWindow;

    GameWindowTitle(GameBranding.Title title) {
        suffix = title.suffix();
        base = "Minecraft " + title.version();
    }

    static void watch(Process process, GameBranding.Title title) {
        if (title.suffix().isBlank() || !System.getProperty("os.name").startsWith("Windows")) return;
        Thread.ofPlatform().name("kynex-game-title-" + process.pid()).daemon().start(() -> {
            try {
                var state = new GameWindowTitle(title);
                while (process.isAlive()) {
                    state.apply(process.pid());
                    Thread.sleep(150);
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException | LinkageError unavailable) {
                System.err.println("无法设置游戏窗口标题：" + unavailable.getMessage());
            }
        });
    }

    String format(String current) {
        if (current.equals(base + suffix)) return current;
        if (current.startsWith("Minecraft* ") || current.startsWith("Minecraft ")) {
            if (current.endsWith(suffix)) current = current.substring(0, current.length() - suffix.length());
            int status = current.indexOf(" - ");
            base = status < 0 ? current : current.substring(0, status);
        }
        return base + suffix;
    }

    void apply(long processId) {
        if (gameWindow != null && update(gameWindow, processId)) return;
        gameWindow = null;
        User32.API.EnumWindows((window, ignored) -> !update(window, processId), Pointer.NULL);
    }

    private boolean update(Pointer window, long processId) {
        var owner = new IntByReference();
        User32.API.GetWindowThreadProcessId(window, owner);
        if (Integer.toUnsignedLong(owner.getValue()) != processId || !User32.API.IsWindowVisible(window)
            || User32.API.GetWindow(window, 4) != null) return false;
        char[] text = new char[1024];
        User32.API.GetWindowTextW(window, text, text.length);
        String current = Native.toString(text);
        if (gameWindow == null && !current.startsWith("Minecraft")) return false;
        gameWindow = window;
        String desired = format(current);
        if (!desired.equals(current)) {
            User32.API.SendMessageTimeoutW(window, 0x000C, Pointer.NULL, new WString(desired),
                0x0002 | 0x0020, 250, new PointerByReference());
        }
        return true;
    }

    public interface User32 extends StdCallLibrary {
        User32 API = Native.load("user32", User32.class);
        interface WindowCallback extends StdCallCallback { boolean invoke(Pointer window, Pointer context); }
        boolean EnumWindows(WindowCallback callback, Pointer context);
        int GetWindowThreadProcessId(Pointer window, IntByReference processId);
        boolean IsWindowVisible(Pointer window);
        Pointer GetWindow(Pointer window, int command);
        int GetWindowTextW(Pointer window, char[] title, int length);
        Pointer SendMessageTimeoutW(Pointer window, int message, Pointer wParam, WString text,
                                   int flags, int timeout, PointerByReference result);
    }
}
