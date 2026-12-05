package com.keke.kynex.core;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.swt.widgets.Shell;

final class WindowsShell {
    private static final String NAME = "Kynex Launcher";
    private static final String EXECUTABLE = ProcessHandle.current().info().command().orElse("");

    private WindowsShell() {}

    static void identify() { ShellApi.API.SetCurrentProcessExplicitAppUserModelID(new WString("com.keke.kynex")); }

    static String iconPath() { return EXECUTABLE; }

    static String name() { return NAME; }

    static void revealInExplorer(Path path) throws java.io.IOException {
        Path normalized = path.toAbsolutePath().normalize();
        if (Files.isRegularFile(normalized)) {
            new ProcessBuilder("explorer.exe", "/select," + normalized).start();
        } else {
            Path dir = Files.isDirectory(normalized) ? normalized : normalized.getParent();
            if (dir == null || !Files.isDirectory(dir)) throw new java.io.IOException("找不到目标文件或目录");
            java.awt.Desktop.getDesktop().open(dir.toFile());
        }
    }

    static void applyIcon(Shell shell) { applyIcon(shell, EXECUTABLE); }

    static void applyIcon(Shell shell, String executable) {
        if (executable.isEmpty()) return;
        var large = new PointerByReference();
        var small = new PointerByReference();
        // One icon group can produce two handles. Check the outputs rather than expecting a count of one.
        ShellApi.API.ExtractIconExW(new WString(executable), 0, large, small, 1);
        Pointer largeIcon = large.getValue();
        Pointer smallIcon = small.getValue();
        if (largeIcon == null && smallIcon == null) return;
        var window = new Pointer(shell.handle);
        UserApi.API.SendMessageW(window, 0x0080, Pointer.createConstant(1), largeIcon != null ? largeIcon : smallIcon); // WM_SETICON / ICON_BIG
        UserApi.API.SendMessageW(window, 0x0080, null, smallIcon != null ? smallIcon : largeIcon); // WM_SETICON / ICON_SMALL
        shell.addDisposeListener(event -> {
            if (largeIcon != null) UserApi.API.DestroyIcon(largeIcon);
            if (smallIcon != null && !smallIcon.equals(largeIcon)) UserApi.API.DestroyIcon(smallIcon);
        });
    }

    interface ShellApi extends StdCallLibrary {
        ShellApi API = Native.load("shell32", ShellApi.class);
        int SetCurrentProcessExplicitAppUserModelID(WString id);
        int ExtractIconExW(WString executable, int index, PointerByReference large, PointerByReference small, int count);
    }

    interface UserApi extends StdCallLibrary {
        UserApi API = Native.load("user32", UserApi.class);
        Pointer SendMessageW(Pointer window, int message, Pointer parameter, Pointer data);
        boolean DestroyIcon(Pointer icon);
    }
}
