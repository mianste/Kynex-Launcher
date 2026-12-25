package com.keke.kynex.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.LongConsumer;
import javax.net.ssl.SSLHandshakeException;

final class GameDownloads {
    static final long DOCUMENT_LIMIT = 16 * 1024 * 1024;
    static final long FILE_LIMIT = 512 * 1024 * 1024;
    private static final String MIRROR = "bmclapi2.bangbang93.com";
    private static final String QLU = "mirrors.qlu.edu.cn";
    private static final String CERNET = "mirrors.cernet.edu.cn";
    private static final String TENCENT_MAVEN = "mirrors.cloud.tencent.com";
    private static final String ALIYUN_MAVEN = "maven.aliyun.com";
    private static final String HUAWEI_MAVEN = "repo.huaweicloud.com";
    private static final String VERSION_MANIFEST = "/mc/game/version_manifest_v2.json";
    private static final Set<String> GAME_HOSTS = Set.of(
        "launchermeta.mojang.com", "launcher.mojang.com", "piston-meta.mojang.com", "piston-data.mojang.com",
        "resources.download.minecraft.net", "libraries.minecraft.net", "meta.fabricmc.net", "meta.quiltmc.org",
        "maven.fabricmc.net", "maven.quiltmc.org", "maven.minecraftforge.net", "files.minecraftforge.net",
        "maven.neoforged.net", "repo.maven.apache.org", "repo1.maven.org", "optifine.net",
        "cdn.modrinth.com", "media.forgecdn.net", "edge.forgecdn.net", "mediafilez.forgecdn.net", "oss.pixelmap.cc",
        "thingy.top",
        "authlib-injector.yushi.moe", "www.minecraft.net", "launchercontent.mojang.com",
        MIRROR, TENCENT_MAVEN, ALIYUN_MAVEN, HUAWEI_MAVEN);
    private static final Set<String> RUNTIME_HOSTS = Set.of(
        "api.adoptium.net", "github.com", "raw.githubusercontent.com", "codeload.github.com",
        "release-assets.githubusercontent.com", "objects.githubusercontent.com",
        "mirrors.tuna.tsinghua.edu.cn");
    private static final int MAX_REDIRECTS = 5;
    private static final long ROUTE_COOLDOWN = Duration.ofSeconds(30).toNanos();
    private static final long STICKY_ENDPOINT_TTL = Duration.ofSeconds(90).toNanos();
    private static final long CLIENT_RESET_INTERVAL = Duration.ofSeconds(3).toNanos();
    private static volatile HttpClient HTTP = createHttpClient(HttpClient.Version.HTTP_1_1);
    private static final java.util.concurrent.atomic.AtomicLong LAST_CLIENT_RESET = new java.util.concurrent.atomic.AtomicLong();
    private static final int LARGE_CHUNK_SIZE = 1024 * 1024;
    private static final long LARGE_MIN_SIZE = 2L * 1024 * 1024;
    private static final Set<IdleTimeoutInputStream> ACTIVE_STREAMS = ConcurrentHashMap.newKeySet();
    private static final ScheduledExecutorService READ_WATCHDOG = startWatchdog();
    private static final InheritableThreadLocal<TransferBudget> BUDGET = new InheritableThreadLocal<>();
    private static final InheritableThreadLocal<BooleanSupplier> ACTIVE_STOPPED = new InheritableThreadLocal<>();
    private final Connection connection;
    private final ManifestProbe probe;
    private final FileConnection windowsFiles;
    private final ConcurrentHashMap<String, Long> cooldown = new ConcurrentHashMap<>();

    record ResolvedEndpoint(URI origin, URI target, long expiresAtNanos) {
        boolean fresh() { return System.nanoTime() - expiresAtNanos < 0; }
    }

    record RangeStream(InputStream body, ResolvedEndpoint endpoint) implements AutoCloseable {
        @Override public void close() throws IOException { body.close(); }
    }

    @FunctionalInterface
    interface Connection {
        InputStream open(URI address) throws IOException;
        default InputStream range(URI address, long start, long end, long size) throws IOException {
            throw new IOException("下载源不支持分段");
        }
        default RangeStream openRange(URI address, long start, long end, long size, int timeoutMillis) throws IOException {
            return new RangeStream(range(address, start, end, size), null);
        }
        default RangeStream openResolvedRange(ResolvedEndpoint endpoint, long start, long end, long size, int timeoutMillis)
                throws IOException {
            return openRange(endpoint.origin(), start, end, size, timeoutMillis);
        }
        default InputStream mirrorClient(URI address) throws IOException { return open(address); }
        default RangeInfo probeRange(URI address, int timeoutMillis) throws IOException { return null; }
    }

    record RangeInfo(URI resolved, long size) {}

    @FunctionalInterface
    interface FileConnection { InputStream open(URI address, long limit, BooleanSupplier stopped) throws IOException; }

    @FunctionalInterface
    private interface ManifestProbe { byte[] read(URI address) throws IOException; }

    record Document(JsonElement value, byte[] bytes) {}

    static final class TransferBudget implements AutoCloseable {
        private final TransferBudget previous = BUDGET.get();
        private final java.util.concurrent.atomic.AtomicLong consumed;
        private final long maximum;

        private TransferBudget(long alreadyUsed, long maximum) {
            this.maximum = maximum;
            consumed = new java.util.concurrent.atomic.AtomicLong(alreadyUsed);
            BUDGET.set(this);
        }

        long consumed() { return consumed.get(); }

        private void claim(int size) throws IOException {
            long used;
            do {
                used = consumed.get();
                if (size > maximum - used) throw new IOException("已达到任务的下载预算");
            } while (!consumed.compareAndSet(used, used + size));
        }

        @Override public void close() {
            if (previous == null) BUDGET.remove();
            else BUDGET.set(previous);
        }
    }

    static TransferBudget limitTransfers(long alreadyUsed, long maximum) {
        return new TransferBudget(alreadyUsed, maximum);
    }

    static final class HttpError extends IOException {
        final int status;
        HttpError(int status) {
            super("下载源返回 HTTP " + status);
            this.status = status;
        }
    }

    GameDownloads() { this(new Connection() {
        public InputStream open(URI address) throws IOException { return GameDownloads.open(address); }
        public InputStream range(URI address, long start, long end, long size) throws IOException {
            return request(address, address, false, start, end, size, 5000).body();
        }
        public RangeStream openRange(URI address, long start, long end, long size, int timeoutMillis) throws IOException {
            return request(address, address, false, start, end, size, timeoutMillis);
        }
        public RangeStream openResolvedRange(ResolvedEndpoint endpoint, long start, long end, long size, int timeoutMillis)
                throws IOException {
            if (endpoint != null && endpoint.fresh()) {
                return request(endpoint.origin(), endpoint.target(), true, start, end, size, timeoutMillis);
            }
            return request(endpoint.origin(), endpoint.origin(), false, start, end, size, timeoutMillis);
        }
        public InputStream mirrorClient(URI address) throws IOException {
            return request(address, address, false, 0, 0, 0, 3500).body();
        }
        public RangeInfo probeRange(URI address, int timeoutMillis) throws IOException {
            return GameDownloads.probeHead(address, timeoutMillis);
        }
    }, GameDownloads::probeManifest,
        System.getProperty("os.name", "").startsWith("Windows") ? WindowsHttps::open : null); }

    GameDownloads(Connection connection) { this(connection, address -> readManifest(connection, address), null); }

    GameDownloads(Connection connection, FileConnection windowsFiles) {
        this(connection, address -> readManifest(connection, address), windowsFiles);
    }

    private GameDownloads(Connection connection, ManifestProbe probe, FileConnection windowsFiles) {
        this.connection = connection;
        this.probe = probe;
        this.windowsFiles = windowsFiles;
    }

    JsonArray benchmark() throws InterruptedException {
        var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        try {
            var mirror = pool.submit(() -> measure("bmclapi", "https://" + MIRROR + VERSION_MANIFEST));
            var official = pool.submit(() -> measure("official", "https://piston-meta.mojang.com" + VERSION_MANIFEST));
            var result = new JsonArray();
            result.add(mirror.get());
            result.add(official.get());
            return result;
        } catch (java.util.concurrent.ExecutionException unexpected) { throw new IllegalStateException("无法测速", unexpected); }
        finally { pool.shutdownNow(); }
    }

    private JsonObject measure(String source, String url) {
        long start = System.nanoTime();
        var value = new JsonObject();
        value.addProperty("source", source);
        try {
            byte[] bytes = probe.read(validate(url));
            if (bytes.length > DOCUMENT_LIMIT) throw new IOException("版本清单超过允许大小");
            try {
                var manifest = LaunchManifest.object(JsonFiles.JSON.fromJson(new String(bytes, StandardCharsets.UTF_8), JsonElement.class));
                if (LaunchManifest.array(manifest.get("versions")).isEmpty()) throw new JsonParseException("Missing versions");
            } catch (JsonParseException invalid) {
                throw new IOException("来源没有返回有效的版本清单", invalid);
            }
            if (source.equals("bmclapi")) cooldown.remove("piston-meta.mojang.com|" + MIRROR);
            value.addProperty("ok", true);
            value.addProperty("latency", java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        } catch (IOException unavailable) {
            value.addProperty("ok", false);
            value.add("latency", com.google.gson.JsonNull.INSTANCE);
            value.addProperty("reason", NetworkFailure.describe(unavailable));
        }
        return value;
    }

    private static byte[] readManifest(Connection method, URI address) throws IOException {
        try (var stream = method.open(address)) {
            return stream.readNBytes((int) DOCUMENT_LIMIT + 1);
        }
    }

    private static byte[] probeManifest(URI address) throws IOException {
        try {
            return readManifest(GameDownloads::open, address);
        } catch (SocketException | SocketTimeoutException | javax.net.ssl.SSLException direct) {
            try { return WindowsHttps.read(address, 5000, (int) DOCUMENT_LIMIT); }
            catch (IOException platform) {
                direct.addSuppressed(platform);
                throw direct;
            }
        }
    }

    byte[] metadataBytes(String url, int limit) throws IOException {
        return metadata(url, false, limit, () -> false, bytes -> bytes);
    }

    String textFile(String url, long limit) throws IOException {
        return textFile(url, false, limit, () -> false);
    }

    String textFile(String url, boolean mirror, long limit, BooleanSupplier stopped) throws IOException {
        return textFile(url, mirror, limit, stopped, value -> true);
    }

    String textFile(String url, boolean mirror, long limit, BooleanSupplier stopped, Predicate<String> valid)
            throws IOException {
        return metadata(url, mirror, Math.toIntExact(limit), stopped, bytes -> {
            String value = new String(bytes, StandardCharsets.UTF_8);
            if (!valid.test(value)) throw new IOException("下载源返回的加载器信息无效");
            return value;
        });
    }

    Document document(String url, boolean mirror, String digest, Predicate<JsonElement> valid,
                      BooleanSupplier stopped) throws IOException {
        try {
            return metadata(url, mirror, (int) DOCUMENT_LIMIT, stopped, body -> {
                if (!digest.isEmpty() && !matches(body, digest)) throw new IOException("版本清单校验失败");
                try {
                    JsonElement value = JsonFiles.JSON.fromJson(new String(body, StandardCharsets.UTF_8), JsonElement.class);
                    if (value == null || !valid.test(value)) throw new IOException("下载源没有返回有效的版本清单");
                    return new Document(value, body);
                } catch (JsonParseException | IllegalStateException invalid) {
                    throw new IOException("下载源没有返回有效的版本清单", invalid);
                }
            });
        } catch (IOException error) {
            check(stopped);
            throw new IOException("获取版本信息失败：" + NetworkFailure.describe(error), error);
        }
    }

    @FunctionalInterface
    private interface Read<T, R> { R read(T input) throws IOException; }

    private <T> T metadata(String url, boolean mirror, int max, BooleanSupplier stopped, Read<byte[], T> parse)
            throws IOException {
        var candidates = sources(url, mirror);
        boolean checksum = url.endsWith(".sha1");
        return firstValid(candidates, checksum ? 4500 : 14000, stopped, address -> {
            for (int attempt = 0; ; attempt++) {
                check(stopped);
                try (var stream = connection.open(address)) {
                    byte[] body = stream.readNBytes(max + 1);
                    check(stopped);
                    if (body.length > max) throw new IOException("下载文本超过允许大小");
                    return parse.read(body);
                } catch (IOException failure) {
                    check(stopped);
                    if (checksum || !isTransient(failure) || isDomestic(address)) throw failure;
                    if (attempt == 0 && candidates.size() == 1) continue;
                    if (windowsFiles != null && isNetworkFailure(failure) && max < DOCUMENT_LIMIT)
                        return parse.read(WindowsHttps.read(address, 4000, max));
                    throw failure;
                }
            }
        });
    }

    // Give the selected source a head start. A failed check immediately releases the next source.
    private static <T> T firstValid(List<URI> candidates, int timeout, BooleanSupplier stopped, Read<URI, T> read)
            throws IOException {
        check(stopped);
        var pool = Executors.newVirtualThreadPerTaskExecutor();
        var queue = new java.util.concurrent.ExecutorCompletionService<T>(pool);
        var finished = new java.util.concurrent.atomic.AtomicBoolean();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        long next = System.nanoTime();
        int submitted = 0, pending = 0;
        IOException last = null;
        try {
            while (submitted < candidates.size() || pending > 0) {
                check(stopped);
                long now = System.nanoTime();
                if (now - deadline >= 0) throw new SocketTimeoutException("连接下载源超时");
                if (submitted < candidates.size() && (pending == 0 || now - next >= 0)) {
                    URI address = candidates.get(submitted++);
                    queue.submit(() -> {
                        ACTIVE_STOPPED.set(() -> finished.get() || stopped.getAsBoolean());
                        try { return read.read(address); }
                        finally { ACTIVE_STOPPED.remove(); }
                    });
                    pending++;
                    next = now + TimeUnit.MILLISECONDS.toNanos(350);
                }
                var done = queue.poll(70, TimeUnit.MILLISECONDS);
                if (done == null) continue;
                pending--;
                check(stopped);
                try { return done.get(); }
                catch (java.util.concurrent.ExecutionException failure) {
                    if (failure.getCause() instanceof IOException io) last = io;
                    else if (failure.getCause() instanceof RuntimeException bug) throw bug;
                    else throw new IOException("读取下载源失败", failure.getCause());
                    next = System.nanoTime();
                }
            }
            throw last == null ? new IOException("没有可用的下载源") : last;
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new IOException("下载已取消", cancelled);
        } finally {
            finished.set(true);
            pool.shutdownNow();
        }
    }

    void file(String url, boolean mirror, Path destination, String hash, long limit,
              BooleanSupplier stopped) throws IOException {
        file(url, mirror, destination, hash, limit, stopped, received -> {});
    }

    void file(String url, boolean mirror, Path destination, String hash, long limit,
              BooleanSupplier stopped, LongConsumer received) throws IOException {
        file(url, mirror, destination, hash, limit, stopped, received, null, false);
    }

    void client(String url, boolean mirror, Path destination, String hash, int size, int threads,
                MinecraftInstaller.Progress progress) throws IOException {
        var client = new ClientDownload(size, threads, progress);
        file(url, mirror, destination, hash, FILE_LIMIT, progress::stopped, client::received, client, false);
    }

    private record RangeSource(URI origin, RangeInfo info) {}

    static int segmentCount(long size, int threads) {
        // Keep parts at most 1 MiB, but split smaller files finely enough to fill the selected slots.
        return Math.max(Math.clamp(threads, 1, 64), Math.toIntExact(Math.ceilDiv(size, LARGE_CHUNK_SIZE)));
    }

    @FunctionalInterface
    interface InstallerProgress { void accept(long bytes, long size, int active); }

    void downloadInstaller(String url, boolean mirror, Path destination, int threads,
                           BooleanSupplier stopped, BiConsumer<Long, Long> progress) throws IOException {
        downloadInstaller(url, mirror, destination, threads, stopped, (bytes, size, active) -> progress.accept(bytes, size));
    }

    void downloadInstaller(String url, boolean mirror, Path destination, int threads,
                           BooleanSupplier stopped, InstallerProgress progress) throws IOException {
        downloadLarge(url, mirror, destination, () -> {
            try {
                String value = textFile(url + ".sha1", mirror, 1024, stopped,
                    raw -> raw.strip().split("\\s+", 2)[0].matches("[a-fA-F0-9]{40}"));
                return value.strip().split("\\s+", 2)[0];
            } catch (IOException unavailable) {
                check(stopped);
                // Some mirrored installers have no sidecar. Check the archive before caching it.
                return "";
            }
        }, FILE_LIMIT, threads, stopped, progress);
    }

    void downloadLarge(String url, boolean mirror, Path destination, String hash, long limit, int threads,
                       BooleanSupplier stopped, BiConsumer<Long, Long> progress) throws IOException {
        downloadLarge(url, mirror, destination, () -> hash, limit, threads, stopped,
            (bytes, size, active) -> progress.accept(bytes, size));
    }

    @FunctionalInterface
    private interface Checksum { String read() throws IOException; }

    private void downloadLarge(String url, boolean mirror, Path destination, Checksum checksum, long limit, int threads,
                               BooleanSupplier stopped, InstallerProgress progress) throws IOException {
        check(stopped);
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
            && !Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("下载位置不是普通文件");
        }
        var candidates = sources(url, mirror);
        boolean split = BUDGET.get() == null && threads > 1;
        boolean cached = Files.isRegularFile(destination) && Files.size(destination) <= limit;
        progress.accept(0L, 0L, 0);
        String hash;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var lookup = pool.submit(checksum::read);
            Checksum pending = () -> {
                try { return lookup.get(); }
                catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    throw new IOException("下载已取消", cancelled);
                } catch (java.util.concurrent.ExecutionException failure) {
                    throw new IOException("无法读取安装器校验信息", failure.getCause());
                }
            };
            if (cached && verifiedFile(destination, pending.read(), stopped, true)) return;
            if (split) {
                var source = probeInstaller(candidates, limit, stopped);
                if (source != null) {
                    var previous = ACTIVE_STOPPED.get();
                    ACTIVE_STOPPED.set(stopped);
                    try {
                        downloadParallelRanges(source.origin(), source.info(), destination, pending, threads, stopped, progress);
                        return;
                    } catch (IOException failure) {
                        check(stopped);
                        rememberFailure(validate(url), source.origin(), failure);
                    } finally { restoreStopped(previous); }
                }
            }
            hash = pending.read();
        }
        file(url, mirror, destination, hash, limit, stopped, bytes -> progress.accept(bytes, 0L, 1), null, true);
    }

    private RangeSource probeInstaller(List<URI> candidates, long limit, BooleanSupplier stopped) throws IOException {
        try {
            return firstValid(candidates, 5000, stopped, address -> {
                RangeInfo info = connection.probeRange(address, 4000);
                if (info == null || info.size() < LARGE_MIN_SIZE || info.size() > limit)
                    throw new IOException("下载源不支持分段");
                return new RangeSource(address, info);
            });
        } catch (IOException unavailable) {
            check(stopped);
            return null;
        }
    }

    private static boolean verifiedFile(Path path, String hash, BooleanSupplier stopped, boolean installer)
            throws IOException {
        if (!hash.isEmpty()) return matches(path, hash, stopped);
        if (!installer) return Files.size(path) > 0;
        try (var archive = new java.util.zip.ZipFile(path.toFile())) {
            return archive.getEntry("install_profile.json") != null;
        } catch (java.util.zip.ZipException invalid) { return false; }
    }

    private record Part(int index, long offset, byte[] bytes, int active, IOException error) {}

    private Part fetchPart(ResolvedEndpoint endpoint, long size, int count, int index, BooleanSupplier stopped,
                           java.util.concurrent.atomic.AtomicInteger live)
            throws IOException {
        long start = size * index / count;
        long end = size * (index + 1L) / count;
        int length = Math.toIntExact(end - start);
        check(stopped);
        live.incrementAndGet();
        try (var stream = connection.openResolvedRange(endpoint, start, end - 1, size, 6500)) {
            byte[] bytes = stream.body().readNBytes(length + 1);
            if (bytes.length != length) throw new IOException("安装器分段长度不匹配");
            return new Part(index, start, bytes, live.get(), null);
        } catch (IOException failure) {
            check(stopped);
            return new Part(index, start, null, 0, failure);
        } finally { live.decrementAndGet(); }
    }

    private void downloadParallelRanges(URI origin, RangeInfo info, Path destination, Checksum checksum, int threads,
                                        BooleanSupplier stopped, InstallerProgress progress) throws IOException {
        long size = info.size();
        int count = segmentCount(size, threads);
        int workers = Math.clamp(threads, 1, 64);
        var live = new java.util.concurrent.atomic.AtomicInteger();
        var pending = new java.util.ArrayDeque<Integer>();
        for (int index = 0; index < count; index++) pending.add(index);
        var endpoint = new ResolvedEndpoint(origin, info.resolved(), System.nanoTime() + STICKY_ENDPOINT_TTL);
        Path staged = Files.createTempFile(destination.getParent(), ".kxl-download-", ".part");
        try {
            long received = 0;
            try (var channel = FileChannel.open(staged, StandardOpenOption.WRITE);
                 var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var completed = new java.util.concurrent.ExecutorCompletionService<Part>(pool);
                try {
                    for (int round = 0; !pending.isEmpty(); round++) {
                        int active = 0;
                        var retry = new java.util.ArrayDeque<Integer>();
                        IOException failure = null;
                        while (!pending.isEmpty() || active > 0) {
                            check(stopped);
                            while (!pending.isEmpty() && active < workers) {
                                int index = pending.remove();
                                completed.submit(() -> fetchPart(endpoint, size, count, index, stopped, live));
                                active++;
                            }
                            var future = completed.poll(100, TimeUnit.MILLISECONDS);
                            if (future == null) continue;
                            Part part = future.get();
                            if (part.error() != null) {
                                failure = part.error();
                                if (failure instanceof HttpError http && !isTransient(http)) throw failure;
                                retry.add(part.index());
                            } else {
                                var buffer = ByteBuffer.wrap(part.bytes());
                                while (buffer.hasRemaining()) channel.write(buffer, part.offset() + buffer.position());
                                received += part.bytes().length;
                                progress.accept(received, size, part.active());
                            }
                            active--;
                        }
                        if (failure != null) {
                            if (round >= 3 || received == 0 && isNetworkFailure(failure)) throw failure;
                            // A busy node may accept fewer connections. Keep completed parts and retry only gaps.
                            workers = Math.max(1, Math.min(workers / 2, workers - retry.size()));
                            pauseBeforeRetry(200L << round, stopped);
                        }
                        pending = retry;
                    }
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    throw new IOException("下载已取消", cancelled);
                } catch (java.util.concurrent.ExecutionException error) {
                    if (error.getCause() instanceof IOException io) throw io;
                    throw new IOException("分段下载失败", error.getCause());
                } finally { pool.shutdownNow(); }
            }
            check(stopped);
            if (Files.size(staged) != size || !verifiedFile(staged, checksum.read(), stopped, true))
                throw new IOException("下载文件校验失败");
            check(stopped);
            Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private void file(String url, boolean mirror, Path destination, String hash, long limit,
                      BooleanSupplier stopped, LongConsumer received, ClientDownload client, boolean installer) throws IOException {
        check(stopped);
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
            && !Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("下载位置不是普通文件");
        }
        if (Files.isRegularFile(destination) && Files.size(destination) <= limit
            && verifiedFile(destination, hash, stopped, installer)) {
            return;
        }
        IOException failure = null;
        URI original = validate(url);
        var candidates = new java.util.ArrayList<>(sources(url, mirror, !hash.isEmpty()));
        boolean loader = Set.of("maven.fabricmc.net", "maven.minecraftforge.net", "maven.neoforged.net",
            "maven.quiltmc.org").contains(original.getHost());
        // Keep a slow route as a last resort. A failed asset CDN must not suppress loader downloads.
        long now = System.nanoTime();
        candidates.sort(java.util.Comparator.comparing(uri ->
            cooldown.getOrDefault(route(original, uri), now) - now > 0));
        BooleanSupplier previous = ACTIVE_STOPPED.get();
        ACTIVE_STOPPED.set(stopped);
        try {
            if (client != null && client.canSplit(candidates, hash) && BUDGET.get() == null) {
                try {
                    client.parallel(connection, candidates, destination, hash,
                        () -> cooldown.put(original.getHost() + "|" + MIRROR, System.nanoTime() + ROUTE_COOLDOWN));
                    return;
                } catch (IOException unsupported) {
                    check(stopped);
                    // A proxy or upstream may ignore Range, truncate parts or return stale bytes.
                    // Discard the partial file before retrying a verified single stream.
                    client.retry();
                }
            }
            if ((installer || loader) && candidates.size() > 1 && BUDGET.get() == null) {
                downloadFromFirst(candidates, original, destination, hash, limit, stopped, received, installer);
                return;
            }
            for (int round = 0; round < 3; round++) {
                boolean retry = false;
                for (URI address : candidates) {
                    if (round > 1 && isDomestic(address)) continue;
                    check(stopped);
                    boolean nativeFile = windowsFiles != null
                        && Set.of("cdn.modrinth.com", "media.forgecdn.net", "edge.forgecdn.net", "mediafilez.forgecdn.net").contains(address.getHost());
                    try {
                        boolean useWindows = (nativeFile && round == 0)
                            || (windowsFiles != null && !isDomestic(address) && round == 2);
                        Connection channel = useWindows ? uri -> windowsFiles.open(uri, limit, stopped) : connection;
                        if (client != null) {
                            client.start(isMirror(address));
                            if (isMirror(address)) channel = connection::mirrorClient;
                        }
                        transfer(address, destination, hash, limit, stopped, channel, received,
                            client != null && candidates.size() > 1 && isMirror(address) ? client : null, installer);
                        cooldown.remove(route(original, address));
                        return;
                    } catch (IOException error) {
                        check(stopped);
                        failure = error;
                        rememberFailure(original, address, error);
                        retry |= isTransient(error);
                        if (!mirror && address.equals(original) && error instanceof HttpError http
                            && http.status == 404 && !installer && round == 0) throw error;
                    }
                }
                if (!retry || round == 2) break;
                pauseBeforeRetry(round == 0 ? 150 : 400, stopped);
            }
            check(stopped);
            throw new IOException("无法下载 " + destination.getFileName() + "：" + NetworkFailure.describe(failure), failure);
        } finally {
            restoreStopped(previous);
        }
    }

    private void downloadFromFirst(List<URI> candidates, URI original, Path destination, String hash,
                                   long limit, BooleanSupplier stopped, LongConsumer received, boolean installer)
            throws IOException {
        IOException failure = null;
        int retries = 0;
        while (!candidates.isEmpty()) {
            received.accept(0);
            try (var opened = connectFirst(candidates, original, stopped)) {
                // On a bad hash or interrupted transfer, try the remaining sources, never this copy again.
                candidates.remove(opened.address());
                try {
                    transfer(opened.address(), destination, hash, limit, stopped, ignored -> opened.input(),
                        received, null, installer);
                    cooldown.remove(route(original, opened.address()));
                    return;
                } catch (IOException invalid) {
                    check(stopped);
                    rememberFailure(original, opened.address(), invalid);
                    failure = invalid;
                }
            } catch (IOException unavailable) {
                check(stopped);
                failure = unavailable;
                boolean busy = unavailable instanceof HttpError http && (http.status == 429 || http.status == 503);
                if (retries >= (busy ? 3 : 1) || (!isTransient(unavailable) && !isNetworkFailure(unavailable))) break;
                long delay = busy ? (800L << retries) + java.util.concurrent.ThreadLocalRandom.current().nextInt(400) : 250;
                retries++;
                pauseBeforeRetry(delay, stopped);
            }
        }
        if (windowsFiles != null && candidates.contains(original) && isNetworkFailure(failure)) {
            try {
                transfer(original, destination, hash, limit, stopped, uri -> windowsFiles.open(uri, limit, stopped),
                    received, null, installer);
                return;
            } catch (IOException platform) {
                check(stopped);
                failure.addSuppressed(platform);
            }
        }
        throw new IOException("无法下载 " + destination.getFileName() + "：" + NetworkFailure.describe(failure), failure);
    }

    private record Opened(URI address, InputStream input) implements AutoCloseable {
        @Override public void close() { closeQuietly(input); }
    }

    // Race only the first byte. Exactly one stream may write the staged file or report transfer progress.
    private Opened connectFirst(List<URI> candidates, URI original, BooleanSupplier stopped) throws IOException {
        var winner = new java.util.concurrent.atomic.AtomicReference<Opened>();
        var closed = new Opened(null, null);
        boolean handedOff = false;
        try {
            Opened result = firstValid(candidates, 12000, stopped, uri -> {
                ACTIVE_STOPPED.set(() -> {
                    Opened selected = winner.get();
                    return stopped.getAsBoolean() || (selected != null && !uri.equals(selected.address()));
                });
                InputStream body = null;
                try {
                    body = connection.open(uri);
                    var input = new java.io.PushbackInputStream(body);
                    int first = input.read();
                    if (first < 0) throw new IOException("下载源返回了空文件");
                    input.unread(first);
                    Opened opened = new Opened(uri, input);
                    if (!winner.compareAndSet(null, opened)) throw new IOException("已连接其他下载源");
                    body = null;
                    return opened;
                } catch (IOException failure) {
                    if (winner.get() == null && !stopped.getAsBoolean()) rememberFailure(original, uri, failure);
                    throw failure;
                } finally { closeQuietly(body); }
            });
            handedOff = true;
            return result;
        } finally {
            if (!handedOff) {
                Opened abandoned = winner.getAndSet(closed);
                if (abandoned != null) abandoned.close();
            }
        }
    }

    private void transfer(URI address, Path destination, String hash, long limit, BooleanSupplier stopped,
                          Connection channel, LongConsumer received, ClientDownload mirrorClient, boolean installer) throws IOException {
        Path staged = Files.createTempFile(destination.getParent(), ".kxl-download-", ".part");
        var budget = BUDGET.get();
        try {
            MessageDigest digest = hash.isEmpty() ? null : digest(hash);
            long length = 0;
            received.accept(0);
            try (var input = channel.open(address); var output = Files.newOutputStream(staged)) {
                byte[] buffer = new byte[64 * 1024];
                for (int count; (count = input.read(buffer)) >= 0;) {
                    check(stopped);
                    length += count;
                    if (length > limit) throw new IOException("下载文件超过允许大小");
                    if (budget != null) budget.claim(count);
                    if (digest != null) digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                    received.accept(length);
                    if (mirrorClient != null && mirrorClient.stalling(length))
                        throw new SocketTimeoutException("镜像下载过慢，切换官方源");
                }
            }
            if (digest == null ? length == 0 || (installer && !verifiedFile(staged, hash, stopped, true))
                : !hex(digest.digest()).equalsIgnoreCase(hash)) {
                throw new IOException("下载文件校验失败");
            }
            check(stopped);
            Files.move(staged, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private static String route(URI original, URI candidate) {
        return original.getHost() + "|" + candidate.getHost();
    }

    private void rememberFailure(URI original, URI candidate, IOException failure) {
        if (shouldCoolDown(failure)) cooldown.put(route(original, candidate), System.nanoTime() + ROUTE_COOLDOWN);
    }

    private static boolean shouldCoolDown(Throwable failure) {
        return isNetworkFailure(failure) || (failure instanceof HttpError http
            && (http.status == 429 || http.status >= 500));
    }

    private static void pauseBeforeRetry(long millis, BooleanSupplier stopped) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (System.nanoTime() < deadline) {
            check(stopped);
            try {
                Thread.sleep(Math.min(100, Math.max(10, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))));
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                throw new IOException("下载已取消", cancelled);
            }
        }
    }

    private static HttpClient createHttpClient(HttpClient.Version version) {
        // JavaDesktop configures proxy discovery at startup. Never change it process-wide from a transfer.
        return HttpClient.newBuilder()
            .version(version)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(6))
            .proxy(ProxySelector.getDefault())
            .build();
    }

    /** Rebuilds the HTTP client after network/VPN changes so stale TUN/proxy sockets are dropped. */
    private static void resetHttpClient() {
        long now = System.nanoTime();
        long previous = LAST_CLIENT_RESET.get();
        if (previous != 0 && now - previous < CLIENT_RESET_INTERVAL) return;
        if (LAST_CLIENT_RESET.compareAndSet(previous, now)) {
            HTTP = createHttpClient(HttpClient.Version.HTTP_1_1);
        }
    }

    private static boolean isNetworkFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketException || cause instanceof SocketTimeoutException
                || cause instanceof HttpTimeoutException || cause instanceof UnknownHostException
                || cause instanceof ClosedChannelException || cause instanceof javax.net.ssl.SSLException) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTransient(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpError http) {
                int s = http.status;
                if (s == 400 || s == 408 || s == 421 || s == 429 || s == 500 || s == 502 || s == 503 || s == 504) {
                    return true;
                }
            }
            if (cause instanceof SocketException || cause instanceof SocketTimeoutException
                || cause instanceof HttpTimeoutException || cause instanceof ClosedChannelException
                || cause instanceof SSLHandshakeException && cause.getCause() instanceof java.io.EOFException) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDomestic(URI address) {
        return switch (address.getHost()) {
            case MIRROR, QLU, CERNET, TENCENT_MAVEN, ALIYUN_MAVEN, HUAWEI_MAVEN -> true;
            default -> false;
        };
    }

    static boolean isMirror(URI address) {
        return address != null && MIRROR.equalsIgnoreCase(address.getHost());
    }

    static boolean matches(Path path, String hash, BooleanSupplier stopped) throws IOException {
        var digest = digest(hash);
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            for (int count; (count = input.read(buffer)) >= 0;) {
                check(stopped);
                digest.update(buffer, 0, count);
            }
        }
        return hex(digest.digest()).equalsIgnoreCase(hash);
    }

    private static boolean matches(byte[] data, String hash) throws IOException {
        return hex(digest(hash).digest(data)).equalsIgnoreCase(hash);
    }

    private static MessageDigest digest(String hash) throws IOException {
        if (!hash.matches("(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})")) throw new IOException("资源校验值无效");
        try {
            return MessageDigest.getInstance(hash.length() == 40 ? "SHA-1" : "SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IOException("无法校验游戏资源", unavailable);
        }
    }

    private static String hex(byte[] bytes) { return HexFormat.of().formatHex(bytes); }

    static void check(BooleanSupplier stopped) throws IOException {
        if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new IOException("下载已取消");
    }

    private List<URI> sources(String url, boolean mirror) throws IOException {
        return sources(url, mirror, false);
    }

    private List<URI> sources(String url, boolean mirror, boolean verifiedLibrary) throws IOException {
        URI original = validate(url);
        if (!GAME_HOSTS.contains(original.getHost()) || MIRROR.equals(original.getHost())) {
            return List.of(original);
        }
        String path = original.getRawPath();
        String query = original.getRawQuery() == null ? "" : "?" + original.getRawQuery();
        String bmcl = "https://" + MIRROR;
        String tencent = "https://" + TENCENT_MAVEN + "/nexus/repository/maven-public";
        String aliyun = "https://" + ALIYUN_MAVEN + "/repository/public";
        var list = new java.util.ArrayList<URI>(4);
        switch (original.getHost()) {
            case "resources.download.minecraft.net" -> {
                list.add(URI.create(bmcl + "/assets" + path + query));
                list.add(original);
            }
            case "libraries.minecraft.net" -> {
                list.add(URI.create(bmcl + "/maven" + path + query));
                if (!path.startsWith("/com/mojang/") && !path.startsWith("/net/minecraft/")) {
                    list.add(URI.create(tencent + path + query));
                    list.add(URI.create(aliyun + path + query));
                }
                list.add(original);
            }
            case "repo.maven.apache.org", "repo1.maven.org" -> {
                String normalized = path.replaceFirst("^/maven2", "");
                list.add(URI.create(tencent + normalized + query));
                list.add(URI.create(aliyun + normalized + query));
                list.add(URI.create(bmcl + "/maven" + normalized + query));
                list.add(original);
            }
            case "maven.fabricmc.net", "maven.minecraftforge.net", "maven.neoforged.net", "maven.quiltmc.org" -> {
                String relative = switch (original.getHost()) {
                    case "maven.neoforged.net" -> path.replaceFirst("^/releases/", "/");
                    case "maven.quiltmc.org" -> path.replaceFirst("^/repository/release/", "/");
                    default -> path;
                };
                list.add(URI.create(bmcl + "/maven" + relative + query));
                if (query.isEmpty() && (loaderArtifact(relative) || (verifiedLibrary && safeLibrary(relative)))) {
                    list.add(URI.create("https://" + QLU + "/bmclapi" + relative));
                    if (verifiedLibrary && safeLibrary(relative))
                        list.add(URI.create("https://" + CERNET + "/bmclapi" + relative));
                }
                list.add(original);
            }
            case "meta.fabricmc.net" -> {
                list.add(URI.create(bmcl + "/fabric-meta" + path + query));
                list.add(original);
            }
            case "meta.quiltmc.org" -> {
                list.add(URI.create(bmcl + "/quilt-meta" + path + query));
                list.add(original);
            }
            case "files.minecraftforge.net", "optifine.net",
                "cdn.modrinth.com", "media.forgecdn.net", "edge.forgecdn.net", "mediafilez.forgecdn.net", "oss.pixelmap.cc",
                "authlib-injector.yushi.moe", TENCENT_MAVEN, ALIYUN_MAVEN, HUAWEI_MAVEN ->
                list.add(original);
            case "piston-meta.mojang.com", "piston-data.mojang.com", "launchermeta.mojang.com", "launcher.mojang.com" -> {
                list.add(URI.create(bmcl + path + query));
                list.add(original);
            }
            default -> list.add(original);
        }
        if (!mirror) {
            list.remove(original);
            list.addFirst(original);
        }
        return list;
    }

    private static boolean loaderArtifact(String path) {
        return path.matches("/net/(neoforged|minecraftforge|fabricmc)/[a-zA-Z0-9_+./-]+(?:\\.jar|/maven-metadata\\.xml)")
            && !path.contains("..") && !path.contains("//");
    }

    private static boolean safeLibrary(String path) {
        return path.matches("/[a-zA-Z0-9_+./-]+\\.(?:jar|zip)") && !path.contains("..") && !path.contains("//");
    }

    private static URI validate(String url) throws IOException {
        try {
            URI address = URI.create(url);
            String host = address.getHost();
            if ("https".equals(address.getScheme()) && host != null
                && (GAME_HOSTS.contains(host.toLowerCase(Locale.ROOT)) || RUNTIME_HOSTS.contains(host.toLowerCase(Locale.ROOT))
                    || ((QLU.equals(host) || CERNET.equals(host)) && address.getRawPath().startsWith("/bmclapi/")
                        && (safeLibrary(address.getRawPath()) || loaderArtifact(address.getRawPath().substring("/bmclapi".length())))
                        && address.getRawQuery() == null))
                && address.getRawUserInfo() == null && address.getPort() == -1 && address.getRawFragment() == null) {
                return address;
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("下载地址无效", invalid);
        }
        throw new IOException("下载地址不在受支持的来源中");
    }

    static URI validateRedirect(URI address) throws IOException {
        if (address == null) throw new IOException("下载地址无效");
        String scheme = address.getScheme();
        String host = address.getHost();
        int port = address.getPort();
        if (!"https".equalsIgnoreCase(scheme) || host == null || host.isBlank()
            || address.getRawUserInfo() != null || address.getRawFragment() != null
            || (port != -1 && (port < 1 || port > 65535))) {
            throw new IOException("重定向目标不在受支持的来源中");
        }
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        String lower = bare.toLowerCase(Locale.ROOT);
        if (lower.equals("localhost") || lower.endsWith(".localhost")
            || lower.endsWith(".local") || lower.endsWith(".internal")) {
            throw new IOException("重定向目标不在受支持的来源中");
        }
        boolean literalIp = bare.indexOf(':') >= 0 || bare.matches("[0-9]+(?:\\.[0-9]+){3}");
        if (literalIp || isDirectRoute(address)) {
            InetAddress[] resolved = InetAddress.getAllByName(bare);
            if (resolved.length == 0) throw new UnknownHostException(bare);
            for (InetAddress ip : resolved) {
                if (isPrivateOrLocal(ip)) throw new IOException("重定向目标指向本地或内网地址");
            }
        }
        return address;
    }

    private static boolean isDirectRoute(URI address) {
        ProxySelector selector = ProxySelector.getDefault();
        if (selector == null) return true;
        try {
            List<Proxy> proxies = selector.select(address);
            return proxies == null || proxies.isEmpty()
                || proxies.stream().allMatch(proxy -> proxy == null || proxy.type() == Proxy.Type.DIRECT);
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private static boolean isPrivateOrLocal(InetAddress ip) {
        if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
            || ip.isSiteLocalAddress() || ip.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = ip.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            // 0.0.0.0/8 or 100.64.0.0/10 (CGNAT)
            return b0 == 0 || (b0 == 100 && (b1 & 0xC0) == 64);
        }
        if (bytes.length == 16) {
            // fc00::/7 unique local IPv6
            return (bytes[0] & 0xFE) == 0xFC;
        }
        return false;
    }

    private static InputStream open(URI address) throws IOException {
        return request(address, address, false, 0, 0, 0, 0).body();
    }

    private static void restoreStopped(BooleanSupplier previous) {
        if (previous == null) ACTIVE_STOPPED.remove();
        else ACTIVE_STOPPED.set(previous);
    }

    private static RangeInfo probeHead(URI origin, int timeoutMillis) throws IOException {
        int effectiveTimeout = timeoutMillis > 0 ? timeoutMillis : 12000;
        BooleanSupplier stopped = ACTIVE_STOPPED.get();
        URI address = origin;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (stopped != null) check(stopped);
            if (hop == 0) validate(address.toString());
            else validateRedirect(address);
            var req = HttpRequest.newBuilder(address)
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofMillis(effectiveTimeout))
                .header("User-Agent", "Kynex Launcher")
                .build();
            HttpResponse<Void> res;
            try {
                res = HTTP.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (HttpTimeoutException timedOut) {
                if (stopped != null) check(stopped);
                resetHttpClient();
                var wrapped = new SocketTimeoutException("探测下载源超时");
                wrapped.initCause(timedOut);
                throw wrapped;
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                throw new IOException("下载已取消", cancelled);
            } catch (IOException error) {
                if (stopped != null) check(stopped);
                resetHttpClient();
                if (error.getCause() instanceof UnresolvedAddressException unresolved) {
                    var unknown = new UnknownHostException(address.getHost());
                    unknown.initCause(unresolved);
                    throw unknown;
                }
                throw error;
            }
            int status = res.statusCode();
            if (status == 200) {
                long length = res.headers().firstValueAsLong("Content-Length").orElse(-1L);
                boolean ranges = res.headers().firstValue("Accept-Ranges")
                    .map(v -> v.toLowerCase(Locale.ROOT).contains("bytes")).orElse(false);
                if (ranges && length >= LARGE_MIN_SIZE) return new RangeInfo(address, length);
                return null;
            }
            String target = res.headers().firstValue("Location").orElse(null);
            if (status >= 300 && status <= 399 && target != null) {
                address = address.resolve(target);
                continue;
            }
            return null;
        }
        return null;
    }

    private static RangeStream request(URI origin, URI address, boolean prevalidatedTarget,
                                       long start, long end, long size, int timeout) throws IOException {
        int effectiveTimeout = timeout > 0 ? timeout : 10000;
        BooleanSupplier stopped = ACTIVE_STOPPED.get();
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (stopped != null) check(stopped);
            if (hop == 0 && !prevalidatedTarget) validate(address.toString());
            else validateRedirect(address);

            // ofInputStream returns after headers; the watchdog bounds idle reads separately.
            Duration requestTimeout = Duration.ofMillis(effectiveTimeout);
            var builder = HttpRequest.newBuilder(address)
                .GET()
                .timeout(requestTimeout)
                .header("User-Agent", "Kynex Launcher");
            if (size > 0) {
                builder.header("Range", "bytes=" + start + "-" + end);
                builder.header("Accept-Encoding", "identity");
            }
            HttpResponse<InputStream> response = sendRequest(HTTP, builder.build(), address, stopped);

            InputStream body = response.body();
            try {
                int status = response.statusCode();
                if (size > 0 && status == 206) {
                    String expected = "bytes " + start + "-" + end + "/" + size;
                    String actual = response.headers().firstValue("Content-Range").map(String::trim).orElse("");
                    if (!expected.equalsIgnoreCase(actual))
                        throw new IOException("服务器返回的客户端分段不匹配");
                    ResolvedEndpoint endpoint = !address.equals(origin)
                        ? new ResolvedEndpoint(origin, address, System.nanoTime() + STICKY_ENDPOINT_TTL) : null;
                    return new RangeStream(new IdleTimeoutInputStream(body, effectiveTimeout, stopped), endpoint);
                }
                if (size == 0 && status == 200) {
                    return new RangeStream(new IdleTimeoutInputStream(body, effectiveTimeout, stopped), null);
                }
                String target = response.headers().firstValue("Location").orElse(null);
                if (status >= 300 && status <= 399 && target != null) {
                    closeQuietly(body);
                    address = address.resolve(target);
                    continue;
                }
                throw new HttpError(status);
            } catch (IOException | RuntimeException error) {
                closeQuietly(body);
                throw error;
            }
        }
        throw new IOException("下载源重定向过多");
    }

    private static HttpResponse<InputStream> sendRequest(HttpClient client, HttpRequest request, URI address,
                                                         BooleanSupplier stopped) throws IOException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException timedOut) {
            if (stopped != null) check(stopped);
            resetHttpClient();
            var wrapped = new SocketTimeoutException(timedOut.getMessage() == null ? "连接下载源超时" : timedOut.getMessage());
            wrapped.initCause(timedOut);
            throw wrapped;
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new IOException("下载已取消", cancelled);
        } catch (IOException error) {
            if (stopped != null) check(stopped);
            resetHttpClient();
            if (error.getCause() instanceof UnresolvedAddressException unresolved) {
                var unknown = new UnknownHostException(address.getHost());
                unknown.initCause(unresolved);
                throw unknown;
            }
            throw error;
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) return;
        try { stream.close(); } catch (IOException ignored) {}
    }

    private static ScheduledExecutorService startWatchdog() {
        var scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            var thread = new Thread(runnable, "kynex-download-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(() -> {
            if (ACTIVE_STREAMS.isEmpty()) return;
            long now = System.nanoTime();
            for (var stream : ACTIVE_STREAMS) {
                if (stream.isCancelled()) stream.cancel();
                else if (stream.isExpired(now)) stream.expire();
            }
        }, 150, 150, TimeUnit.MILLISECONDS);
        return scheduler;
    }

    private static final class IdleTimeoutInputStream extends FilterInputStream {
        private final long timeoutNanos;
        private final BooleanSupplier stopped;
        private volatile long lastActivityNanos = System.nanoTime();
        private volatile boolean timedOut;
        private volatile boolean cancelled;

        IdleTimeoutInputStream(InputStream delegate, int timeoutMillis, BooleanSupplier stopped) {
            super(delegate);
            this.timeoutNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1000, timeoutMillis));
            this.stopped = stopped;
            ACTIVE_STREAMS.add(this);
        }

        boolean isCancelled() {
            return stopped != null && stopped.getAsBoolean();
        }

        boolean isExpired(long now) {
            return now - lastActivityNanos > timeoutNanos;
        }

        void cancel() {
            cancelled = true;
            ACTIVE_STREAMS.remove(this);
            closeQuietly(in);
        }

        void expire() {
            timedOut = true;
            ACTIVE_STREAMS.remove(this);
            closeQuietly(in);
        }

        @Override public int read() throws IOException {
            if (cancelled || isCancelled()) throw new IOException("下载已取消");
            try {
                int value = super.read();
                if (value >= 0) lastActivityNanos = System.nanoTime();
                else if (cancelled || isCancelled()) throw new IOException("下载已取消");
                else if (timedOut) throw new SocketTimeoutException("下载读取超时");
                return value;
            } catch (IOException error) {
                if (cancelled || isCancelled()) throw new IOException("下载已取消", error);
                if (timedOut) throw new SocketTimeoutException("下载读取超时");
                throw error;
            }
        }

        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            if (cancelled || isCancelled()) throw new IOException("下载已取消");
            try {
                int count = super.read(bytes, offset, length);
                if (count > 0) lastActivityNanos = System.nanoTime();
                else if (count < 0 && (cancelled || isCancelled())) throw new IOException("下载已取消");
                else if (count < 0 && timedOut) throw new SocketTimeoutException("下载读取超时");
                return count;
            } catch (IOException error) {
                if (cancelled || isCancelled()) throw new IOException("下载已取消", error);
                if (timedOut) throw new SocketTimeoutException("下载读取超时");
                throw error;
            }
        }

        @Override public void close() throws IOException {
            ACTIVE_STREAMS.remove(this);
            super.close();
        }
    }
}
