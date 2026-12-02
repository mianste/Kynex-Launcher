package com.keke.kynex.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Stores WebView preferences independently of the loopback port chosen at startup. */
final class DesktopStorage implements AutoCloseable {
    private static final int LIMIT = 16 * 1024 * 1024;
    private final Path file;
    private final long flushDelayMs;
    private final Object lock = new Object();
    private final ScheduledExecutorService writer;
    private JsonObject values = new JsonObject();
    private byte[] pendingBytes;
    private ScheduledFuture<?> pendingFlush;
    private boolean closed;

    DesktopStorage(Path dataRoot, Path oldProfile) throws IOException {
        this(dataRoot, oldProfile, 0);
    }

    DesktopStorage(Path dataRoot, Path oldProfile, long flushDelayMs) throws IOException {
        this.flushDelayMs = Math.max(0, flushDelayMs);
        this.writer = this.flushDelayMs > 0
            ? Executors.newSingleThreadScheduledExecutor(runnable -> {
                var thread = new Thread(runnable, "kynex-storage-writer");
                thread.setDaemon(true);
                return thread;
            })
            : null;
        file = GameFiles.target(dataRoot, "web-preferences.json");
        if (!Files.exists(file)) {
            if (oldProfile != null) {
                values = LegacyWebPreferences.read(oldProfile, dataRoot);
                if (!values.isEmpty()) JsonFiles.write(file, values);
            }
            return;
        }
        try {
            if (Files.size(file) > LIMIT || !(JsonFiles.read(file) instanceof JsonObject stored)) {
                throw new IOException("启动器界面设置文件格式无效");
            }
            values = stored;
        } catch (JsonParseException invalid) {
            throw new IOException("启动器界面设置文件无法读取", invalid);
        }
    }

    String read() {
        synchronized (lock) {
            return values.toString();
        }
    }

    void change(String action, String key, String value) throws IOException {
        // Persist emits unchanged preferences during progress updates as well. Avoid
        // copying or disk I/O on the SWT thread for no-op or rapid slider writes.
        synchronized (lock) {
            if ("set".equals(action) && values.has(key) && values.get(key).isJsonPrimitive()
                && values.get(key).getAsJsonPrimitive().isString() && value.equals(values.get(key).getAsString())) return;
            if ("remove".equals(action) && !values.has(key) || "clear".equals(action) && values.isEmpty()) return;
            JsonObject updated = values.deepCopy();
            switch (action) {
                case "set" -> updated.addProperty(key, value);
                case "remove" -> updated.remove(key);
                case "clear" -> updated = new JsonObject();
                default -> throw new IOException("设置操作无效");
            }
            if (values.equals(updated)) return;
            byte[] encoded = updated.toString().getBytes(StandardCharsets.UTF_8);
            if (encoded.length > LIMIT) throw new IOException("启动器界面设置超过 16 MB");
            values = updated;
            pendingBytes = encoded;
            if (writer == null || closed) {
                writePendingNow();
                return;
            }
            if (pendingFlush != null) pendingFlush.cancel(false);
            pendingFlush = writer.schedule(this::flushQuietly, flushDelayMs, TimeUnit.MILLISECONDS);
        }
    }

    private void flushQuietly() {
        try {
            writePendingNow();
        } catch (IOException ignored) {
            // Keep latest in-memory state; next change or close() will retry.
        }
    }

    private void writePendingNow() throws IOException {
        byte[] snapshot;
        synchronized (lock) {
            snapshot = pendingBytes;
            if (snapshot == null) return;
            pendingBytes = null;
        }
        JsonFiles.atomicWrite(file, snapshot);
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            if (pendingFlush != null) pendingFlush.cancel(false);
        }
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        flushQuietly();
    }
}
