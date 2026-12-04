package com.keke.kynex.core;

import java.util.Locale;
import java.util.function.LongConsumer;

/** Reports actual bytes while reserving the last step for checksum verification. */
final class ResourceTransferProgress implements LongConsumer {
    private final MinecraftInstaller.Progress progress;
    private final String filename;
    private final long size;
    private final int completed;
    private final int files;
    private long started;
    private long last;

    ResourceTransferProgress(MinecraftInstaller.Progress progress, String filename, long size, int completed, int files) {
        this.progress = progress;
        this.filename = filename;
        this.size = size;
        this.completed = completed;
        this.files = files;
    }

    @Override public void accept(long received) {
        long now = System.nanoTime();
        if (received == 0) {
            started = now;
            last = 0;
            progress.update("连接下载：" + filename, completed * 1000, files * 1000,
                completed + " / " + files + " 个文件 · 等待服务器响应");
            return;
        }
        if (last != 0 && now - last < 250_000_000L && received != size) return;
        last = now;
        double seconds = Math.max(0.001, (now - started) / 1_000_000_000d);
        String amount = amount(received) + (size > 0 ? " / " + amount(size) : "");
        int fraction = size > 0 ? (int) Math.min(999d, received * 1000d / size) : 0;
        progress.update("下载：" + filename, completed * 1000 + fraction, files * 1000,
            completed + " / " + files + " 个文件 · " + amount + " · " + amount((long) (received / seconds)) + "/s");
    }

    private static String amount(long bytes) {
        return bytes < 1024 * 1024 ? String.format(Locale.ROOT, "%.1f KiB", bytes / 1024d)
            : String.format(Locale.ROOT, "%.2f MiB", bytes / (1024d * 1024));
    }
}
