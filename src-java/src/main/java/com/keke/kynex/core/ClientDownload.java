package com.keke.kynex.core;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Multi-source, dynamic-chunk client downloader modeled after high-throughput launcher patterns:
 * resolves one OpenBMCLAPI edge node cleanly (avoiding BMCLAPI 429 bursts), fans out Range chunks
 * directly, races the official source if the mirror takes too long to connect, evicts
 * stalled/slow nodes, hedges slow tail chunks, and fails over per chunk without discarding progress.
 */
final class ClientDownload {
    private static final int MIB = 1024 * 1024;
    private static final int MAX_WORKERS = 64;
    private static final int MAX_CHUNK_ATTEMPTS = 5;
    private static final int MIRROR_TIMEOUT_MS = 6500;
    private static final int OFFICIAL_TIMEOUT_MS = 12000;
    private static final long MIRROR_HEADSTART_MS = 350L;
    private static final long MIRROR_REFRESH_INTERVAL_NANOS = 2_000_000_000L;
    private static final long IDLE_STALL_NANOS = 4_000_000_000L;
    private static final long SLOW_MIRROR_CHECK_NANOS = 2_500_000_000L;
    private static final int SLOW_MIRROR_MIN_BYTES = 384 * 1024;
    private static final long HEDGE_DELAY_NANOS = 1_000_000_000L;
    private static final Set<String> RANGE_HOSTS = Set.of(
        "bmclapi2.bangbang93.com", "piston-data.mojang.com", "launcher.mojang.com");

    private final int size;
    private final int workerLimit;
    private final MinecraftInstaller.Progress task;
    private long started, lastReport, transferred;
    private String source;

    ClientDownload(int size, int threads, MinecraftInstaller.Progress task) {
        this.size = size;
        this.workerLimit = Math.clamp(threads, 1, MAX_WORKERS);
        this.task = task;
    }

    private static boolean supportsRangeHost(URI address) {
        String host = address == null ? null : address.getHost();
        return host != null && RANGE_HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    boolean canSplit(List<URI> candidates, String hash) {
        return workerLimit >= 2 && size >= 2 * MIB && size <= GameDownloads.FILE_LIMIT
            && hash.matches("[0-9a-fA-F]{40}")
            && candidates.stream().anyMatch(ClientDownload::supportsRangeHost);
    }

    void start(boolean mirror) {
        source = mirror ? "BMCLAPI" : "官方源";
        started = System.nanoTime();
        transferred = lastReport = 0;
    }

    void retry() {
        task.update("重新连接游戏客户端", 0, Math.max(1, size), "切换到单连接下载");
    }

    boolean stalling(long bytes) {
        // A slow trickle never hits a socket timeout. Only change source near
        // the beginning of a large file, while very little work would be lost.
        return size >= 4 * MIB && bytes < MIB && System.nanoTime() - started >= 4_000_000_000L;
    }

    void received(long bytes) {
        long now = System.nanoTime();
        if (bytes != 0 && bytes != size && now - lastReport < 125_000_000L) return;
        lastReport = now;
        double seconds = Math.max(0.001, (now - started) / 1e9);
        String total = size > 0 ? String.format(Locale.ROOT, " / %.1f", (double) size / MIB) : "";
        String detail = bytes == 0 ? "正在连接" + source : String.format(Locale.ROOT,
            "%.1f%s MiB · %.1f MiB/s · %s", (double) bytes / MIB, total, bytes / seconds / MIB, source);
        task.update("下载游戏客户端", size > 0 ? (int) Math.min(bytes, size) : 0, Math.max(1, size), detail);
    }

    private synchronized void advance(int count, String currentSource) {
        if (currentSource != null) source = currentSource;
        transferred = Math.min(size, transferred + count);
        received(transferred);
    }

    void parallel(GameDownloads.Connection network, List<URI> allCandidates, Path destination, String hash,
                  Runnable onMirrorUnavailable) throws IOException {
        List<URI> candidates = allCandidates.stream().filter(ClientDownload::supportsRangeHost).toList();
        if (candidates.isEmpty()) throw new IOException("下载源不支持分段");

        List<Chunk> chunks = buildChunks();
        int workers = Math.min(workerLimit, chunks.size());
        boolean mirrorFirst = GameDownloads.isMirror(candidates.getFirst());
        boolean hasMirror = candidates.stream().anyMatch(GameDownloads::isMirror);
        boolean hasFallback = candidates.size() > 1;

        start(mirrorFirst);
        source = (mirrorFirst ? "BMCLAPI" : "官方源") + " · 上限 " + workers + " 路";
        received(0);
        GameDownloads.check(task::stopped);

        Path temp = Files.createTempFile(destination.getParent(), ".kxl-client-", ".part");
        var queue = new ConcurrentLinkedDeque<>(chunks);
        var activeAttempts = ConcurrentHashMap.<ActiveAttempt>newKeySet();
        var completedChunks = new AtomicInteger();
        var mirrorState = new MirrorState(hasMirror, hasFallback, onMirrorUnavailable);
        var usedMirror = new AtomicBoolean(false);
        var usedOfficial = new AtomicBoolean(false);
        var fatalError = new AtomicReference<IOException>();

        try {
            try (var output = FileChannel.open(temp, StandardOpenOption.WRITE);
                 var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var futures = new ArrayList<Future<?>>(workers);
                for (int w = 0; w < workers; w++) {
                    int workerId = w;
                    futures.add(pool.submit(() -> runWorker(
                        workerId, network, candidates, hasMirror, hasFallback, workers,
                        chunks, queue, activeAttempts, output,
                        completedChunks, mirrorState, usedMirror, usedOfficial, fatalError)));
                }
                try {
                    while (completedChunks.get() < chunks.size() && fatalError.get() == null) {
                        GameDownloads.check(task::stopped);
                        monitorAttempts(activeAttempts);
                        boolean allDone = true;
                        for (var future : futures) {
                            if (!future.isDone()) {
                                allDone = false;
                                break;
                            }
                        }
                        if (allDone) break;
                        Thread.sleep(100);
                    }
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    throw new IOException("下载已取消", cancelled);
                } finally {
                    for (var attempt : activeAttempts) attempt.abort();
                    pool.shutdownNow();
                }
            }
            GameDownloads.check(task::stopped);
            if (fatalError.get() != null) throw fatalError.get();
            if (completedChunks.get() != chunks.size()) throw new IOException("客户端分段下载不完整");

            task.update("校验游戏客户端", size, size, "正在核对文件大小和 SHA-1");
            if (Files.size(temp) != size || !GameDownloads.matches(temp, hash, task::stopped)) {
                throw new IOException("游戏客户端校验失败");
            }
            GameDownloads.check(task::stopped);
            Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void runWorker(int workerId, GameDownloads.Connection network, List<URI> candidates,
                           boolean hasMirror, boolean hasFallback, int workers,
                           List<Chunk> chunks, ConcurrentLinkedDeque<Chunk> queue,
                           Set<ActiveAttempt> activeAttempts, FileChannel output,
                           AtomicInteger completedChunks, MirrorState mirrorState,
                           AtomicBoolean usedMirror, AtomicBoolean usedOfficial,
                           AtomicReference<IOException> fatalError) {
        // Give the single-flight BMCLAPI probe a brief head start so we do not hammer
        // bmclapi2.bangbang93.com with burst requests (which triggers HTTP 429).
        boolean mirrorFirst = GameDownloads.isMirror(candidates.getFirst());
        URI mirrorUrl = mirrorFirst ? candidates.getFirst() : candidates.getLast();
        URI officialUrl = mirrorFirst ? candidates.getLast() : candidates.getFirst();
        boolean bootstrapWorker = mirrorFirst && workerId == 0;
        if (mirrorFirst && !bootstrapWorker) {
            try {
                mirrorState.probeDone.await(hasFallback ? MIRROR_HEADSTART_MS : MIRROR_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                return;
            }
        }

        while (fatalError.get() == null && completedChunks.get() < chunks.size() && !task.stopped()
                && !Thread.currentThread().isInterrupted()) {
            boolean preferOfficial = hasMirror && hasFallback
                && (mirrorState.disabled.get() || (!bootstrapWorker && !mirrorState.ready.get()));
            // When racing both sources simultaneously, let mirror workers pull from the front
            // and official workers pull from the back so both sources combine bandwidth.
            if (hasMirror && hasFallback && mirrorState.ready.get() && !mirrorState.disabled.get()
                    && mirrorState.racingOfficial.get() && (workerId & 1) == 1) {
                preferOfficial = true;
            }

            boolean hedged = false;
            Chunk chunk = preferOfficial ? queue.pollLast() : queue.pollFirst();
            if (chunk == null) {
                chunk = pickHedgeChunk(chunks);
                if (chunk == null) {
                    try { Thread.sleep(50); }
                    catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }
                hedged = true;
            }
            if (chunk.done.get()) {
                if (hedged) chunk.inFlight.decrementAndGet();
                continue;
            }
            if (!hedged) {
                chunk.inFlight.incrementAndGet();
                chunk.markActive();
            }

            int attemptNo = hedged ? chunk.attempts.get() : chunk.attempts.getAndIncrement();
            boolean useMirror = mirrorFirst
                ? chooseMirror(hasMirror, hasFallback, bootstrapWorker, preferOfficial, mirrorState, attemptNo, hedged)
                : hasMirror && !mirrorState.disabled.get() && (attemptNo > 0 || hedged || mirrorState.ready.get());
            if (!useMirror && hasMirror && hasFallback && !mirrorState.ready.get() && !mirrorState.disabled.get()) {
                mirrorState.racingOfficial.set(true);
            }

            URI origin = useMirror ? mirrorUrl : officialUrl;
            int timeoutMs = useMirror ? MIRROR_TIMEOUT_MS : OFFICIAL_TIMEOUT_MS;
            var attempt = new ActiveAttempt(chunk, origin, useMirror, hedged);
            activeAttempts.add(attempt);

            GameDownloads.ResolvedEndpoint sharedEndpoint = useMirror ? mirrorState.freshEndpoint() : null;
            boolean claimedRefresh = false;
            if (useMirror && sharedEndpoint == null && !bootstrapWorker && mirrorState.resolvedAtLeastOnce.get()) {
                // Only one worker refreshes the BMCLAPI redirect at a time to avoid 429s.
                claimedRefresh = mirrorState.tryClaimRefresh();
                if (!claimedRefresh && hasFallback) {
                    useMirror = false;
                    origin = officialUrl;
                    timeoutMs = OFFICIAL_TIMEOUT_MS;
                    attempt.mirror = false;
                }
            }

            try {
                try (var range = (useMirror && sharedEndpoint != null)
                        ? network.openResolvedRange(sharedEndpoint, chunk.start, chunk.end - 1, size, timeoutMs)
                        : network.openRange(origin, chunk.start, chunk.end - 1, size, timeoutMs)) {
                    attempt.attach(range.body());
                    if (useMirror) {
                        if (range.endpoint() != null) {
                            mirrorState.publishEndpoint(range.endpoint());
                        }
                        mirrorState.markReady();
                    }
                    byte[] payload = readChunk(range.body(), chunk, attempt, activeAttempts, usedMirror, usedOfficial);

                    if (useMirror) {
                        mirrorState.recordSuccess();
                    }
                    if (chunk.done.compareAndSet(false, true)) {
                        writeChunk(output, chunk.start, payload);
                        completedChunks.incrementAndGet();
                        abortPeers(activeAttempts, chunk, attempt);
                    }
                }
            } catch (IOException error) {
                if (useMirror && sharedEndpoint != null) {
                    mirrorState.evictEndpoint(sharedEndpoint);
                }
                if (bootstrapWorker) {
                    mirrorState.probeDone.countDown();
                }
                if (task.stopped() || Thread.currentThread().isInterrupted()) return;
                if (chunk.done.get()) continue;

                boolean rangeUnsupported = error instanceof GameDownloads.HttpError http && http.status == 200;
                if (useMirror && hasFallback) {
                    mirrorState.recordFailure(error);
                } else if (rangeUnsupported) {
                    fatalError.compareAndSet(null, error);
                    return;
                }

                if (!hedged) {
                    if (chunk.attempts.get() >= MAX_CHUNK_ATTEMPTS) {
                        fatalError.compareAndSet(null, error);
                        return;
                    }
                    if (useMirror) queue.offerFirst(chunk);
                    else queue.offerLast(chunk);
                }
            } finally {
                if (claimedRefresh) mirrorState.releaseRefresh();
                if (bootstrapWorker) mirrorState.probeDone.countDown();
                activeAttempts.remove(attempt);
                attempt.closeQuietly();
                chunk.inFlight.decrementAndGet();
            }
        }
    }

    private static boolean chooseMirror(boolean hasMirror, boolean hasFallback, boolean bootstrapWorker,
                                        boolean preferOfficial, MirrorState mirrorState,
                                        int attemptNo, boolean hedged) {
        if (!hasMirror) return false;
        if (!hasFallback) return true;
        if (mirrorState.disabled.get()) return false;
        if (bootstrapWorker && !mirrorState.ready.get()) return true;
        if (attemptNo >= 2) return false;
        if (hedged) {
            // Hedge against the alternate source whenever possible.
            return !preferOfficial && mirrorState.ready.get() && mirrorState.freshEndpoint() != null;
        }
        return !preferOfficial && mirrorState.ready.get();
    }

    private byte[] readChunk(InputStream input, Chunk chunk, ActiveAttempt attempt, Set<ActiveAttempt> activeAttempts,
                             AtomicBoolean usedMirror, AtomicBoolean usedOfficial) throws IOException {
        int expected = chunk.length();
        byte[] data = new byte[expected];
        int offset = 0;
        while (offset < expected) {
            GameDownloads.check(task::stopped);
            if (attempt.aborted || chunk.done.get()) throw new IOException("客户端分段已重新分配");
            int toRead = Math.min(64 * 1024, expected - offset);
            int count = input.read(data, offset, toRead);
            if (count < 0) throw new IOException("客户端分段不完整");
            if (count == 0) continue;
            offset += count;
            attempt.bytesRead = offset;
            attempt.lastDataNanos = System.nanoTime();

            if (attempt.mirror) usedMirror.set(true);
            else usedOfficial.set(true);

            int delta = chunk.recordProgress(offset);
            if (delta > 0) {
                advance(delta, labelSource(usedMirror.get(), usedOfficial.get(), activeAttempts.size()));
            }
        }
        if (input.read() != -1) throw new IOException("客户端分段过长");
        return data;
    }

    private static void writeChunk(FileChannel output, int start, byte[] payload) throws IOException {
        var buffer = ByteBuffer.wrap(payload);
        long pos = start;
        while (buffer.hasRemaining()) {
            pos += output.write(buffer, pos);
        }
    }

    private String labelSource(boolean mirror, boolean official, int active) {
        String label = mirror && official ? "BMCLAPI + 官方源" : mirror ? "BMCLAPI" : "官方源";
        return label + " · " + active + " / " + workerLimit + " 路";
    }

    private static Chunk pickHedgeChunk(List<Chunk> chunks) {
        long now = System.nanoTime();
        Chunk slowest = null;
        long oldestStart = Long.MAX_VALUE;
        for (Chunk chunk : chunks) {
            if (chunk.done.get() || chunk.inFlight.get() != 1) continue;
            long startedAt = chunk.firstActiveNanos;
            if (startedAt == 0 || now - startedAt < HEDGE_DELAY_NANOS) continue;
            if (startedAt < oldestStart) {
                oldestStart = startedAt;
                slowest = chunk;
            }
        }
        if (slowest != null && slowest.inFlight.compareAndSet(1, 2)) {
            return slowest;
        }
        return null;
    }

    private static void monitorAttempts(Set<ActiveAttempt> activeAttempts) {
        long now = System.nanoTime();
        for (var attempt : activeAttempts) {
            if (attempt.aborted || attempt.chunk.done.get()) continue;
            long opened = attempt.streamOpenedNanos;
            if (opened == 0) continue;
            long idle = now - attempt.lastDataNanos;
            if (idle >= IDLE_STALL_NANOS) {
                attempt.abort();
                continue;
            }
            long elapsed = now - opened;
            if (attempt.mirror && !attempt.hedged && elapsed >= SLOW_MIRROR_CHECK_NANOS
                    && attempt.bytesRead < SLOW_MIRROR_MIN_BYTES
                    && attempt.chunk.attempts.get() < MAX_CHUNK_ATTEMPTS - 1) {
                attempt.abort();
            }
        }
    }

    private static void abortPeers(Set<ActiveAttempt> activeAttempts, Chunk chunk, ActiveAttempt winner) {
        for (var attempt : activeAttempts) {
            if (attempt != winner && attempt.chunk == chunk) attempt.abort();
        }
    }

    private List<Chunk> buildChunks() {
        int count = GameDownloads.segmentCount(size, workerLimit);
        var chunks = new ArrayList<Chunk>(count);
        for (int i = 0; i < count; i++) {
            int start = (int) ((long) size * i / count);
            int end = (int) ((long) size * (i + 1) / count);
            chunks.add(new Chunk(i, start, end));
        }
        return chunks;
    }

    private static final class MirrorState {
        final CountDownLatch probeDone = new CountDownLatch(1);
        final AtomicBoolean ready = new AtomicBoolean(false);
        final AtomicBoolean disabled = new AtomicBoolean(false);
        final AtomicBoolean racingOfficial = new AtomicBoolean(false);
        final AtomicBoolean resolvedAtLeastOnce = new AtomicBoolean(false);
        private final AtomicReference<GameDownloads.ResolvedEndpoint> endpoint = new AtomicReference<>();
        private final AtomicBoolean refreshing = new AtomicBoolean(false);
        private final AtomicLong lastRefreshNanos = new AtomicLong(0);
        private final AtomicInteger successes = new AtomicInteger();
        private final AtomicInteger consecutiveFailures = new AtomicInteger();
        private final boolean hasFallback;
        private final Runnable onMirrorUnavailable;

        MirrorState(boolean hasMirror, boolean hasFallback, Runnable onMirrorUnavailable) {
            this.hasFallback = hasFallback;
            this.onMirrorUnavailable = onMirrorUnavailable;
            if (!hasMirror) probeDone.countDown();
        }

        GameDownloads.ResolvedEndpoint freshEndpoint() {
            var current = endpoint.get();
            return current != null && current.fresh() ? current : null;
        }

        void publishEndpoint(GameDownloads.ResolvedEndpoint resolved) {
            endpoint.set(resolved);
            resolvedAtLeastOnce.set(true);
            lastRefreshNanos.set(System.nanoTime());
        }

        void evictEndpoint(GameDownloads.ResolvedEndpoint bad) {
            endpoint.compareAndSet(bad, null);
        }

        boolean tryClaimRefresh() {
            long now = System.nanoTime();
            if (now - lastRefreshNanos.get() < MIRROR_REFRESH_INTERVAL_NANOS) return false;
            if (!refreshing.compareAndSet(false, true)) return false;
            lastRefreshNanos.set(now);
            return true;
        }

        void releaseRefresh() {
            refreshing.set(false);
        }

        void markReady() {
            ready.set(true);
            probeDone.countDown();
        }

        void recordSuccess() {
            successes.incrementAndGet();
            consecutiveFailures.set(0);
        }

        void recordFailure(IOException error) {
            if (!hasFallback) return;
            int streak = consecutiveFailures.incrementAndGet();
            boolean hardHttp = error instanceof GameDownloads.HttpError http
                && (http.status == 200 || http.status == 403 || http.status == 404 || http.status == 429 || http.status >= 500);
            boolean rateLimited = error instanceof GameDownloads.HttpError http && http.status == 429;
            if (hardHttp || (!ready.get() && streak >= 2) || streak >= 6) {
                if (disabled.compareAndSet(false, true) && !hardHttp && !rateLimited && onMirrorUnavailable != null) {
                    onMirrorUnavailable.run();
                }
                probeDone.countDown();
            }
        }
    }

    private static final class Chunk {
        final int index;
        final int start;
        final int end;
        final AtomicBoolean done = new AtomicBoolean();
        final AtomicInteger attempts = new AtomicInteger();
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger maxReported = new AtomicInteger();
        volatile long firstActiveNanos;

        Chunk(int index, int start, int end) {
            this.index = index;
            this.start = start;
            this.end = end;
        }

        int length() { return end - start; }

        void markActive() {
            if (firstActiveNanos == 0) firstActiveNanos = System.nanoTime();
        }

        int recordProgress(int readBytes) {
            int clamped = Math.min(length(), readBytes);
            while (true) {
                int previous = maxReported.get();
                if (clamped <= previous) return 0;
                if (maxReported.compareAndSet(previous, clamped)) return clamped - previous;
            }
        }
    }

    private static final class ActiveAttempt {
        final Chunk chunk;
        final URI origin;
        volatile boolean mirror;
        final boolean hedged;
        final long startedNanos = System.nanoTime();
        volatile long streamOpenedNanos;
        volatile long lastDataNanos = System.nanoTime();
        volatile int bytesRead;
        volatile InputStream stream;
        volatile boolean aborted;

        ActiveAttempt(Chunk chunk, URI origin, boolean mirror, boolean hedged) {
            this.chunk = chunk;
            this.origin = origin;
            this.mirror = mirror;
            this.hedged = hedged;
        }

        void attach(InputStream body) {
            long now = System.nanoTime();
            stream = body;
            streamOpenedNanos = now;
            lastDataNanos = now;
            if (aborted) closeQuietly();
        }

        void abort() {
            aborted = true;
            closeQuietly();
        }

        void closeQuietly() {
            InputStream active = stream;
            if (active != null) {
                try { active.close(); } catch (IOException ignored) {}
            }
        }
    }
}
