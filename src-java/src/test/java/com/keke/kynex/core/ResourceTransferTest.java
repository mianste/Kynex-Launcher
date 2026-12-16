package com.keke.kynex.core;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class ResourceTransferTest {
    private static final String URL = "https://cdn.modrinth.com/data/test.jar";
    private static final String HASH = "356a192b7913b04c54574d18c28d46e6395428ab";

    @Test void streamsFromWindowsAndFallsBackAfterAConnectionFailure(@TempDir Path root) throws Exception {
        var javaCalls = new AtomicInteger();
        var windowsCalls = new AtomicInteger();
        var downloads = new GameDownloads(uri -> {
            javaCalls.incrementAndGet();
            return new ByteArrayInputStream(new byte[]{'1'});
        }, (uri, limit, stopped) -> {
            windowsCalls.incrementAndGet();
            return new ByteArrayInputStream(new byte[]{'1'});
        });
        var received = new ArrayList<Long>();
        downloads.file(URL, false, root.resolve("native.jar"), HASH, 10, () -> false, received::add);
        assertEquals(1, windowsCalls.get());
        assertEquals(0, javaCalls.get());
        assertEquals(java.util.List.of(0L, 1L), received);
        var fallback = new GameDownloads(uri -> {
            javaCalls.incrementAndGet();
            return new ByteArrayInputStream(new byte[]{'1'});
        }, (uri, limit, stopped) -> { throw new SocketException("low speed timeout"); });
        fallback.file(URL, false, root.resolve("fallback.jar"), HASH, 10, () -> false);
        assertEquals(1, javaCalls.get());
        assertEquals("1", Files.readString(root.resolve("fallback.jar")));
    }

    @Test void neverPublishesCorruptOrCancelledNativeDownloads(@TempDir Path root) throws Exception {
        var javaCalls = new AtomicInteger();
        var cancelled = new AtomicBoolean();
        var downloads = new GameDownloads(uri -> {
            javaCalls.incrementAndGet();
            return new ByteArrayInputStream(new byte[]{'1'});
        }, (uri, limit, stopped) -> new ByteArrayInputStream(new byte[]{'2'}));
        Path output = Files.writeString(root.resolve("existing.jar"), "old");
        assertThrows(IOException.class, () -> downloads.file(URL, false, output, HASH, 10, cancelled::get));
        assertEquals("old", Files.readString(output));
        assertEquals(0, javaCalls.get());
        assertThrows(IOException.class, () -> downloads.file(URL, false, output, HASH, 10, cancelled::get,
            bytes -> { if (bytes > 0) cancelled.set(true); }));
        assertEquals("old", Files.readString(output));
        try (var files = Files.list(root)) { assertEquals(1, files.count()); }
    }

    @Test void advancesWhileAFileIsDownloadingAndResetsAfterARetry() {
        var stages = new ArrayList<String>();
        var values = new ArrayList<Integer>();
        var progress = new MinecraftInstaller.Progress() {
            @Override public void update(String stage, int done, int total, String detail) {
                stages.add(detail);
                values.add(done);
                assertEquals(2000, total);
            }
        };
        var transfer = new ResourceTransferProgress(progress, "iris.jar", 100, 1, 2);
        transfer.accept(0);
        transfer.accept(50);
        assertEquals(1500, values.getLast());
        assertTrue(stages.getLast().contains("/s"));
        transfer.accept(100);
        assertEquals(1999, values.getLast());
        transfer.accept(0);
        assertEquals(1000, values.getLast());
    }

    @Test void desktopEventsClearOldTransferDetailsWhenTheStageChanges() {
        var events = new ArrayList<com.google.gson.JsonObject>();
        var task = new DesktopInstallTask("install_project", new com.google.gson.JsonObject(), events::add);
        task.update("下载", 500, 1000, "1 MiB / 2 MiB · 100 KiB/s");
        assertTrue(events.getLast().get("detail").getAsString().contains("KiB/s"));
        task.update("校验完成", 1000, 1000);
        assertEquals("", events.getLast().get("detail").getAsString());
    }

    @Test void cancellingQueuedOrRunningDesktopTaskRespondsImmediately() throws Exception {
        var queuedEvents = new ArrayList<com.google.gson.JsonObject>();
        var queued = new DesktopInstallTask("install_game", new com.google.gson.JsonObject(), queuedEvents::add);
        assertTrue(queued.cancel());
        assertTrue(queued.stopped());
        assertTrue(queuedEvents.getLast().get("finished").getAsBoolean());
        assertEquals("已取消", queuedEvents.getLast().get("stage").getAsString());

        var runningEvents = new ArrayList<com.google.gson.JsonObject>();
        var running = new DesktopInstallTask("install_game", new com.google.gson.JsonObject(), runningEvents::add);
        var started = new java.util.concurrent.CountDownLatch(1);
        var interrupted = new java.util.concurrent.atomic.AtomicBoolean();
        var worker = Thread.ofVirtual().start(() -> {
            try {
                running.attachThread();
                started.countDown();
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                interrupted.set(true);
            } catch (java.io.IOException ignored) {
            } finally {
                running.detachThread();
            }
        });
        assertTrue(started.await(2, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(running.cancel());
        worker.join(1000);
        assertTrue(interrupted.get());
        assertEquals("正在取消", runningEvents.getLast().get("stage").getAsString());
    }

    @Test void parallelPermanentDeleteRemovesManyFilesCleanly(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
        var target = java.nio.file.Files.createDirectory(temp.toRealPath().resolve("instance-many"));
        var sub = java.nio.file.Files.createDirectories(target.resolve("saves/world/region"));
        for (int i = 0; i < 64; i++) {
            java.nio.file.Files.writeString(sub.resolve("r." + i + ".mca"), "chunk-" + i);
        }
        GameFiles.deletePermanently(target);
        assertFalse(java.nio.file.Files.exists(target));
    }
}
