package com.keke.kynex.core;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ClientDownloadTest {
    private static final String URL = "https://piston-data.mojang.com/v1/objects/test/client.jar";
    private static final String MIRROR_URL = "https://bmclapi2.bangbang93.com/v1/objects/test/client.jar";
    private final byte[] data = new byte[6 * 1024 * 1024 + 17];
    private final AtomicInteger singles = new AtomicInteger();
    private final AtomicInteger ranges = new AtomicInteger();
    private final String hash;
    @TempDir Path folder;

    ClientDownloadTest() throws Exception {
        new Random(17).nextBytes(data);
        hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
    }

    private class Server implements GameDownloads.Connection {
        public InputStream open(URI address) {
            singles.incrementAndGet();
            return new ByteArrayInputStream(data);
        }
        public InputStream range(URI address, long first, long last, long size) throws IOException {
            assertTrue(Set.of(URL, MIRROR_URL).contains(address.toString()), "Unexpected range URL: " + address);
            assertEquals(data.length, size);
            ranges.incrementAndGet();
            return new ByteArrayInputStream(data, (int) first, (int) (last - first + 1));
        }
    }

    @Test void parallelPartsOverlapAndUseVerifiedCache() throws Exception {
        var barrier = new CountDownLatch(16);
        var downloads = new GameDownloads(new Server() {
            @Override public InputStream range(URI address, long first, long last, long size) throws IOException {
                var stream = super.range(address, first, last, size);
                barrier.countDown();
                return new java.io.FilterInputStream(stream) {
                    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                        try {
                            if (!barrier.await(3, TimeUnit.SECONDS)) throw new IOException("没有并发下载");
                        } catch (InterruptedException e) { throw new IOException(e); }
                        return super.read(bytes, offset, length);
                    }
                };
            }
        });
        var progress = new MinecraftInstaller.Progress() {
            int previous;
            boolean speed;
            public void update(String stage, int done, int total, String detail) {
                assertTrue(done >= previous && done <= total);
                assertEquals(data.length, total);
                previous = done;
                speed |= detail.contains("MiB/s");
            }
        };
        Path dest = folder.resolve("client.jar");
        downloads.client(URL, false, dest, hash, data.length, 16, progress);
        downloads.client(URL, false, dest, hash, data.length, 16, progress);
        assertEquals(data.length, progress.previous);
        assertTrue(progress.speed);
        assertEquals(16, ranges.get());
        assertEquals(0, singles.get());
        assertArrayEquals(data, Files.readAllBytes(dest));
    }

    @Test void mirrorUsesParallelChunksAndFailsOverPerChunkWithoutRestarting() throws Exception {
        var mirrorRanges = new AtomicInteger();
        var officialRanges = new AtomicInteger();
        long flakyOffset = 2L * 1024 * 1024;
        var downloads = new GameDownloads(new Server() {
            @Override public InputStream range(URI address, long first, long last, long size) throws IOException {
                if (MIRROR_URL.equals(address.toString())) {
                    mirrorRanges.incrementAndGet();
                    if (first <= flakyOffset && last >= flakyOffset) throw new SocketTimeoutException("node timed out");
                } else {
                    officialRanges.incrementAndGet();
                }
                return super.range(address, first, last, size);
            }
        });
        Path dest = folder.resolve("mirror-client.jar");
        downloads.client(URL, true, dest, hash, data.length, 8, new MinecraftInstaller.Progress() {});
        assertArrayEquals(data, Files.readAllBytes(dest));
        assertEquals(0, singles.get());
        assertTrue(mirrorRanges.get() >= 5, "BMCLAPI should serve healthy chunks in parallel");
        assertEquals(1, officialRanges.get(), "Only the persistently failing chunk should fail over to official");
    }

    @Test void unreachableOfficialSwitchesToMirrorWithoutRestartingTheWholeClient() throws Exception {
        var downloads = new GameDownloads(new Server() {
            @Override public InputStream range(URI address, long first, long last, long size) throws IOException {
                if (URL.equals(address.toString())) throw new SocketTimeoutException("offline");
                return super.range(address, first, last, size);
            }
        });
        Path dest = folder.resolve("official-unavailable.jar");
        downloads.client(URL, false, dest, hash, data.length, 4, new MinecraftInstaller.Progress() {});
        assertArrayEquals(data, Files.readAllBytes(dest));
        assertEquals(0, singles.get());
    }

    @Test void unsupportedOrDamagedRangesRetryAsOneFile() throws Exception {
        for (String mode : new String[]{"unsupported", "short", "corrupt"}) {
            Path dest = folder.resolve(mode);
            var downloads = new GameDownloads(new Server() {
                @Override public InputStream range(URI address, long first, long last, long size) throws IOException {
                    if (first != 0) return super.range(address, first, last, size);
                    if (mode.equals("unsupported")) throw new GameDownloads.HttpError(200);
                    return new ByteArrayInputStream(new byte[mode.equals("short") ? 1 : (int) last + 1]);
                }
            });
            downloads.client(URL, false, dest, hash, data.length, 2, new MinecraftInstaller.Progress() {});
            assertArrayEquals(data, Files.readAllBytes(dest));
        }
        assertEquals(3, singles.get());
        try (var files = Files.list(folder)) { assertEquals(3, files.count()); }
    }

    @Test void cancellationLeavesNoPartsAndSkipsFallback() {
        var downloads = new GameDownloads(new Server());
        var progress = new MinecraftInstaller.Progress() {
            public boolean stopped() { return ranges.get() > 0; }
        };
        var failure = assertThrows(IOException.class, () -> downloads.client(URL, false,
            folder.resolve("client.jar"), hash, data.length, 4, progress));
        assertEquals("下载已取消", failure.getMessage());
        assertEquals(0, singles.get());
        assertArrayEquals(new String[0], folder.toFile().list());
    }

    @Test void oneThreadAndBudgetedTasksUseSingleStreams() throws Exception {
        var downloads = new GameDownloads(new Server());
        var progress = new MinecraftInstaller.Progress() {};
        downloads.client(URL, true, folder.resolve("mirror-one"), hash, data.length, 1, progress);
        downloads.client(URL, false, folder.resolve("one"), hash, data.length, 1, progress);
        try (var budget = GameDownloads.limitTransfers(0, data.length)) {
            downloads.client(URL, true, folder.resolve("budget"), hash, data.length, 6, progress);
            assertEquals(data.length, budget.consumed());
        }
        assertEquals(0, ranges.get());
        assertEquals(3, singles.get());
    }

    @Test void redirectValidationAllowsPublicEdgeNodesAndBlocksUnsafeTargets() throws Exception {
        assertDoesNotThrow(() -> GameDownloads.validateRedirect(
            URI.create("https://93.184.216.34:443/download/abc?name=client.jar&s=1&e=2")));
        assertDoesNotThrow(() -> GameDownloads.validateRedirect(
            URI.create("https://198.18.0.10:8443/download/abc")));
        for (String blocked : new String[]{
            "http://93.184.216.34/download/abc",
            "https://127.0.0.1/download/abc",
            "https://localhost:8443/download/abc",
            "https://node.localhost/download/abc",
            "https://10.0.0.1/download/abc",
            "https://172.16.0.1/download/abc",
            "https://192.168.1.1/download/abc",
            "https://169.254.169.254/latest/meta-data",
            "https://100.64.0.1/download/abc",
            "https://[::1]/download/abc",
            "https://[fc00::1]/download/abc",
            "https://user:pass@93.184.216.34/download/abc",
            "https://93.184.216.34/download/abc#frag"
        }) {
            assertThrows(IOException.class, () -> GameDownloads.validateRedirect(URI.create(blocked)),
                "Should reject redirect target: " + blocked);
        }
    }
}
