package com.keke.kynex.core;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class ToolboxTest {
    @Test
    void multiThreadedRangeDownloadMatchesPayloadAndDeduplicatesFilename(@TempDir Path dir) throws Exception {
        byte[] payload = new byte[1_600_000];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) ((i * 31 + 17) & 0xFF);
        var rangeRequests = new AtomicInteger();
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        var gate = new AtomicReference<>(new CountDownLatch(64));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 128);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/files/archive", exchange -> {
            String range = exchange.getRequestHeaders().getFirst("Range");
            exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
            exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"demo-pack.zip\"");
            if (range != null && range.startsWith("bytes=")) {
                rangeRequests.incrementAndGet();
                String[] parts = range.substring("bytes=".length()).split("-");
                int start = Integer.parseInt(parts[0]);
                int end = parts.length > 1 && !parts[1].isEmpty() ? Integer.parseInt(parts[1]) : payload.length - 1;
                byte[] slice = Arrays.copyOfRange(payload, start, end + 1);
                exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
                boolean probe = range.equals("bytes=0-0");
                if (!probe) {
                    peak.accumulateAndGet(active.incrementAndGet(), Math::max);
                    gate.get().countDown();
                }
                try (exchange) {
                    if (!probe && !gate.get().await(5, TimeUnit.SECONDS)) return;
                    exchange.sendResponseHeaders(206, slice.length);
                    exchange.getResponseBody().write(slice);
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                } finally {
                    if (!probe) active.decrementAndGet();
                }
            } else {
                exchange.sendResponseHeaders(200, payload.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            }
        });
        server.start();
        try (var downloader = new ToolboxDownloader()) {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/files/archive";
            JsonObject first = runDownload(downloader, url, dir, 64);
            assertEquals("completed", first.get("status").getAsString());
            assertTrue(first.get("multiThread").getAsBoolean());
            assertEquals(64, first.get("configuredThreads").getAsInt());
            assertEquals(64, first.get("peakThreads").getAsInt());
            assertEquals(64, peak.get());
            assertEquals("demo-pack.zip", first.get("filename").getAsString());
            assertTrue(rangeRequests.get() >= 3, "Expected multiple range chunk requests");
            assertArrayEquals(payload, Files.readAllBytes(Path.of(first.get("savePath").getAsString())));

            // Second download to same directory should deduplicate instead of overwriting.
            gate.set(new CountDownLatch(7));
            peak.set(0);
            JsonObject second = runDownload(downloader, url, dir, 7);
            assertEquals("completed", second.get("status").getAsString());
            assertEquals(7, peak.get());
            assertEquals(7, second.get("peakThreads").getAsInt());
            assertEquals("demo-pack (1).zip", second.get("filename").getAsString());
            assertArrayEquals(payload, Files.readAllBytes(Path.of(second.get("savePath").getAsString())));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void restartsCleanlyWhenServerStopsServingRanges(@TempDir Path dir) throws Exception {
        byte[] payload = new byte[96 * 1024 + 7];
        new java.util.Random(3).nextBytes(payload);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/partial", exchange -> {
            try (exchange) {
                String range = exchange.getRequestHeaders().getFirst("Range");
                if (range != null) {
                    exchange.getResponseHeaders().set("Content-Range", "bytes 0-0/" + payload.length);
                    exchange.sendResponseHeaders(206, 1);
                    exchange.getResponseBody().write(payload[0]);
                } else {
                    exchange.sendResponseHeaders(200, payload.length);
                    exchange.getResponseBody().write(payload);
                }
            }
        });
        server.start();
        try (var downloader = new ToolboxDownloader()) {
            var result = runDownload(downloader, "http://127.0.0.1:" + server.getAddress().getPort() + "/partial", dir, 4);
            assertEquals("completed", result.get("status").getAsString());
            assertFalse(result.get("multiThread").getAsBoolean());
            assertEquals(payload.length, result.get("downloadedBytes").getAsInt());
            assertArrayEquals(payload, Files.readAllBytes(Path.of(result.get("savePath").getAsString())));
        } finally { server.stop(0); }
    }

    @Test
    void fallsBackToSingleStreamWhenServerIgnoresRangeAndFollowsRedirects(@TempDir Path dir) throws Exception {
        byte[] payload = "Kynex Launcher single stream payload test!".repeat(200).getBytes(java.nio.charset.StandardCharsets.UTF_8);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().set("Location", "/final/readme%20test.txt");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/final/readme test.txt", exchange -> {
            exchange.sendResponseHeaders(200, payload.length);
            try (var out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
        try (var downloader = new ToolboxDownloader()) {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/redirect";
            JsonObject finished = runDownload(downloader, url, dir, 16);
            assertEquals("completed", finished.get("status").getAsString());
            assertFalse(finished.get("multiThread").getAsBoolean());
            assertEquals("readme test.txt", finished.get("filename").getAsString());
            assertArrayEquals(payload, Files.readAllBytes(Path.of(finished.get("savePath").getAsString())));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cancelsActiveDownloadAndCleansPartFile(@TempDir Path dir) throws Exception {
        var started = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/slow.bin", exchange -> {
            exchange.sendResponseHeaders(200, 10_000_000L);
            try (var out = exchange.getResponseBody()) {
                out.write(new byte[4096]);
                out.flush();
                started.countDown();
                Thread.sleep(10_000);
            } catch (InterruptedException | IOException ignored) {
                // Expected when client disconnects on cancel.
            }
        });
        server.start();
        try (var downloader = new ToolboxDownloader()) {
            var done = new CountDownLatch(1);
            var finalState = new AtomicReference<JsonObject>();
            var req = new JsonObject();
            req.addProperty("url", "http://127.0.0.1:" + server.getAddress().getPort() + "/slow.bin");
            req.addProperty("directory", dir.toString());
            req.addProperty("threads", 4);
            JsonObject initial = downloader.start(req, event -> {
                String status = event.get("status").getAsString();
                if ("cancelled".equals(status) || "completed".equals(status) || "error".equals(status)) {
                    finalState.set(event);
                    done.countDown();
                }
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(downloader.cancel(initial.get("id").getAsString()));
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals("cancelled", finalState.get().get("status").getAsString());
            try (var files = Files.list(dir)) {
                assertTrue(files.toList().isEmpty(), "Cancelled download should not leave temp files");
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void validatesUrlsAndSanitizesFilenames() {
        assertThrows(IOException.class, () -> ToolboxDownloader.parseUrl(""));
        assertThrows(IOException.class, () -> ToolboxDownloader.parseUrl("file:///C:/Windows/win.ini"));
        assertThrows(IOException.class, () -> ToolboxDownloader.parseUrl("ftp://example.com/a.zip"));
        assertDoesNotThrow(() -> ToolboxDownloader.parseUrl("https://example.com/file.zip"));
        assertEquals("evil_name_.zip", ToolboxDownloader.sanitizeFilename("../evil:name?.zip"));
        assertEquals("_CON.txt", ToolboxDownloader.sanitizeFilename("CON.txt"));
        assertEquals("你好 世界.zip", ToolboxDownloader.extractFilename(
            "attachment; filename*=UTF-8''%E4%BD%A0%E5%A5%BD%20%E4%B8%96%E7%95%8C.zip",
            URI.create("https://example.com/download")));
    }

    @Test
    void readsAndOptimizesWindowsMemory() throws Exception {
        JsonObject status = WindowsMemory.status();
        assertTrue(status.get("totalBytes").getAsLong() > 0);
        assertTrue(status.get("availableBytes").getAsLong() >= 0);
        assertTrue(status.get("usedBytes").getAsLong() >= 0);
        int load = status.get("loadPercent").getAsInt();
        assertTrue(load >= 0 && load <= 100);
        assertTrue(status.get("systemCacheBytes").getAsLong() >= 0);
        assertTrue(status.get("commitUsedBytes").getAsLong() > 0);
        assertTrue(status.get("processCount").getAsInt() > 0);
        assertTrue(status.get("launcherWorkingSetBytes").getAsLong() > 0);

        var flagOpts = new JsonObject();
        flagOpts.addProperty("workingSets", true);
        flagOpts.addProperty("modifiedList", false);
        flagOpts.addProperty("standbyList", true);
        flagOpts.addProperty("systemFileCache", false);
        flagOpts.addProperty("combinePages", false);
        assertEquals(WindowsMemory.FLAG_WORKING_SETS | WindowsMemory.FLAG_STANDBY_LIST,
            WindowsMemory.flagsFromOptions(flagOpts));

        var stdOptions = new JsonObject();
        stdOptions.addProperty("mode", "standard");
        JsonObject result = WindowsMemory.optimize(stdOptions);
        String expectedMode = result.get("elevated").getAsBoolean() ? "deep" : "standard";
        assertEquals(expectedMode, result.get("mode").getAsString());
        assertTrue(result.get("trimmedProcesses").getAsInt() >= 1);
        assertTrue(result.get("freedBytes").getAsLong() >= 0);
        assertTrue(result.get("workingSetFreedBytes").getAsLong() >= 0);
        assertTrue(result.get("durationMs").getAsLong() >= 1);
        assertNotNull(result.getAsJsonObject("before"));
        assertNotNull(result.getAsJsonObject("after"));
        assertTrue(result.getAsJsonArray("appliedSteps").size() >= 1);
    }

    private static JsonObject runDownload(ToolboxDownloader downloader, String url, Path dir, int threads) throws Exception {
        var done = new CountDownLatch(1);
        var result = new AtomicReference<JsonObject>();
        var req = new JsonObject();
        req.addProperty("url", url);
        req.addProperty("directory", dir.toString());
        req.addProperty("threads", threads);
        downloader.start(req, event -> {
            String status = event.get("status").getAsString();
            if ("completed".equals(status) || "error".equals(status) || "cancelled".equals(status)) {
                result.set(event);
                done.countDown();
            }
        });
        assertTrue(done.await(15, TimeUnit.SECONDS), "Download timed out");
        return result.get();
    }
}
