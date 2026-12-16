package com.keke.kynex.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class DomesticDownloadTest {
    private static final String NEO = "https://maven.neoforged.net/releases/net/neoforged/neoforge/";
    private static final String INSTALLER = NEO + "26.1.1.15-beta/neoforge-26.1.1.15-beta-installer.jar";
    @TempDir Path root;

    private static InputStream text(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    @Test void slowOfficialDoesNotBlockQuiltMirrorAndLoserIsInterrupted() throws Exception {
        var interrupted = new CountDownLatch(1);
        var downloads = new GameDownloads(uri -> {
            if (GameDownloads.isMirror(uri)) {
                assertEquals("/quilt-meta/v3/versions/game", uri.getPath());
                return text("[1]");
            }
            try { Thread.sleep(6000); }
            catch (InterruptedException expected) { interrupted.countDown(); }
            throw new SocketTimeoutException();
        });
        var result = downloads.document("https://meta.quiltmc.org/v3/versions/game", false, "",
            value -> value.isJsonArray(), () -> false);
        assertEquals(1, result.value().getAsJsonArray().size());
        assertTrue(interrupted.await(2, TimeUnit.SECONDS));
    }

    @Test void badMirrorXmlDoesNotWinAndRefreshReplacesFreshCache() throws Exception {
        var requests = new AtomicInteger();
        var catalog = new ForgeInstall(new GameDownloads(uri -> {
            if (GameDownloads.isMirror(uri)) return text("<html>unavailable</html>");
            if (!uri.getHost().equals("mirrors.qlu.edu.cn")) throw new IOException("offline");
            assertEquals("/bmclapi/net/neoforged/neoforge/maven-metadata.xml", uri.getPath());
            return text("<metadata><version>26.1.1." + requests.incrementAndGet() + "-beta</version></metadata>");
        }));
        assertEquals("26.1.1.1-beta", catalog.versions(root, "26.1.1", "neoforge", true, true).get(0).getAsString());
        assertEquals("26.1.1.2-beta", catalog.versions(root, "26.1.1", "neoforge", true, true).get(0).getAsString());
        assertEquals("26.1.1.2-beta", catalog.versions(root, "26.1.1", "neoforge", true, false).get(0).getAsString());
        assertEquals(2, requests.get());
    }

    @Test void sidecarAndHeadFailureStillAllowDomesticGetAndRepairBrokenCache() throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var archive = new ZipOutputStream(bytes)) {
            archive.putNextEntry(new ZipEntry("install_profile.json"));
            archive.write("{}".getBytes(StandardCharsets.UTF_8));
        }
        var downloads = new GameDownloads(new GameDownloads.Connection() {
            public InputStream open(URI uri) throws IOException {
                if (uri.getPath().endsWith(".sha1")) throw new GameDownloads.HttpError(404);
                if (!uri.getHost().equals("mirrors.qlu.edu.cn")) throw new SocketTimeoutException();
                assertTrue(uri.getPath().startsWith("/bmclapi/net/neoforged/"));
                return new ByteArrayInputStream(bytes.toByteArray());
            }
            public GameDownloads.RangeInfo probeRange(URI uri, int timeout) throws IOException {
                throw new SocketTimeoutException();
            }
        });
        Path target = Files.writeString(root.resolve("installer.jar"), "broken");
        downloads.downloadInstaller(INSTALLER, true, target, 8, () -> false, (n, total) -> {});
        assertArrayEquals(bytes.toByteArray(), Files.readAllBytes(target));
    }

    @Test void checksumFailureSwitchesSourceWithoutPublishingBadBytes() throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(new byte[]{42}));
        Path target = root.resolve("installer.jar");
        var downloads = new GameDownloads(uri -> {
            if (uri.getPath().endsWith(".sha1")) return text(hash);
            assertFalse(Files.exists(target));
            return GameDownloads.isMirror(uri) ? text("corrupt") : new ByteArrayInputStream(new byte[]{42});
        });
        downloads.downloadInstaller(INSTALLER, true, target, 1, () -> false, (n, total) -> {});
        assertArrayEquals(new byte[]{42}, Files.readAllBytes(target));
        try (var files = Files.list(root)) { assertEquals(1, files.count()); }
    }

    @Test void assetFailureDoesNotDisableTheLoaderMirror() throws Exception {
        var downloads = new GameDownloads(uri -> {
            if (uri.getPath().startsWith("/assets/")) throw new SocketTimeoutException();
            if (uri.getPath().contains("neoforge") && !GameDownloads.isMirror(uri)) throw new IOException("offline");
            return text("ok");
        });
        downloads.file("https://resources.download.minecraft.net/ab/abc", true, root.resolve("asset"), "", 32, () -> false);
        downloads.file(INSTALLER, true, root.resolve("neo"), "", 32, () -> false);
        assertEquals("ok", Files.readString(root.resolve("neo")));
    }

    @Test void verifiedNeoFormZipSurvivesOfficialTimeoutAndBusyMirror() throws Exception {
        String path = "/net/neoforged/neoform/1.21.6-20250617.151856/neoform-1.21.6-20250617.151856.zip";
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(new byte[]{42}));
        var downloads = new GameDownloads(uri -> {
            if (uri.getHost().equals("mirrors.cernet.edu.cn")) {
                assertEquals("/bmclapi" + path, uri.getPath());
                return new ByteArrayInputStream(new byte[]{42});
            }
            if (uri.getHost().equals("mirrors.qlu.edu.cn")) throw new GameDownloads.HttpError(429);
            throw new SocketTimeoutException("unreachable");
        });
        Path dest = root.resolve("neoform.zip");
        downloads.file("https://maven.neoforged.net/releases" + path, false, dest, hash, 1024, () -> false);
        assertArrayEquals(new byte[]{42}, Files.readAllBytes(dest));
    }

    @Test void installerUsesSelectedParallelismAndOnlyRetriesThrottledPart() throws Exception {
        byte[] bytes = new byte[6_193_834];
        new java.util.Random(13).nextBytes(bytes);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        for (int threads : new int[]{7, 32, 64}) {
            var gate = new CountDownLatch(threads);
            var calls = new AtomicInteger();
            var limited = new java.util.concurrent.atomic.AtomicBoolean();
            var downloads = new GameDownloads(new GameDownloads.Connection() {
                public InputStream open(URI uri) { throw new AssertionError("Unexpected full download"); }
                public GameDownloads.RangeInfo probeRange(URI uri, int timeout) {
                    return new GameDownloads.RangeInfo(uri, bytes.length);
                }
                public InputStream range(URI uri, long start, long end, long total) throws IOException {
                    calls.incrementAndGet();
                    gate.countDown();
                    try {
                        if (!gate.await(4, TimeUnit.SECONDS)) throw new IOException("Not enough workers");
                    } catch (InterruptedException e) { throw new IOException(e); }
                    if (start == 0 && limited.compareAndSet(false, true)) throw new GameDownloads.HttpError(429);
                    return new ByteArrayInputStream(bytes, (int) start, (int) (end - start + 1));
                }
            });
            Path target = root.resolve("installer-" + threads);
            downloads.downloadLarge(INSTALLER, true, target, hash, bytes.length, threads, () -> false, (n, total) -> {});
            assertEquals(threads + 1, calls.get());
            assertArrayEquals(bytes, Files.readAllBytes(target));
        }
    }

    @Test void bundledManifestIsImmediateAndOnlyLiveDataGetsFreshTimestamp() throws Exception {
        var calls = new AtomicInteger();
        var catalog = new MinecraftCatalog(new GameDownloads(uri -> {
            calls.incrementAndGet();
            return text("{\"versions\":[{\"id\":\"test\",\"url\":\"https://piston-meta.mojang.com/test\"}]}");
        }));
        assertFalse(catalog.versions(root, true, false, () -> false).isEmpty());
        assertEquals(0, calls.get());
        assertEquals("test", catalog.refreshIfStale(root, true).get(0).getAsJsonObject().get("id").getAsString());
        assertNull(catalog.refreshIfStale(root, true));
        assertEquals(1, calls.get());
    }
}
