package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.keke.kynex.core.JsonFiles.required;
import static com.keke.kynex.core.JsonFiles.text;

/** Multi-threaded HTTP/HTTPS file downloader for the Settings Toolbox. */
final class ToolboxDownloader implements AutoCloseable {
    static final int MIN_THREADS = 1;
    static final int MAX_THREADS = 64;
    static final int DEFAULT_THREADS = 16;
    private static final int MAX_REDIRECTS = 10;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final long MAX_CHUNK_BYTES = 4L * 1024 * 1024;
    private static final long PROGRESS_INTERVAL_MS = 200;
    private static final int MAX_HISTORY = 30;
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) KynexLauncher/2.2";
    private static final Pattern CONTENT_RANGE_TOTAL = Pattern.compile("bytes\\s+\\d+-\\d+/(\\d+)");
    private static final Pattern FILENAME_STAR = Pattern.compile("(?i)filename\\*\\s*=\\s*(?:UTF-8''|utf-8'')([^;\\r\\n]+)");
    private static final Pattern FILENAME_QUOTED = Pattern.compile("(?i)filename\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern FILENAME_PLAIN = Pattern.compile("(?i)filename\\s*=\\s*([^;\\r\\n]+)");
    private static final Set<String> WINDOWS_RESERVED = Set.of(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private final ExecutorService runner = Executors.newVirtualThreadPerTaskExecutor();
    private final ConcurrentHashMap<String, Task> tasks = new ConcurrentHashMap<>();
    private final List<String> order = Collections.synchronizedList(new ArrayList<>());

    record ProbeResult(URI resolvedUrl, long totalBytes, boolean supportsRange, String suggestedFilename) {}
    private record Chunk(long start, long end) {}
    private record SpeedSample(long timeNanos, long bytes) {}

    static Path defaultDownloadDirectory() {
        String home = System.getProperty("user.home", ".");
        Path downloads = Path.of(home, "Downloads");
        if (Files.isDirectory(downloads)) return downloads;
        return Path.of(home);
    }

    JsonObject defaults() {
        var result = new JsonObject();
        result.addProperty("directory", defaultDownloadDirectory().toString());
        result.addProperty("defaultThreads", DEFAULT_THREADS);
        result.addProperty("maxThreads", MAX_THREADS);
        result.add("tasks", list());
        return result;
    }

    JsonArray list() {
        var array = new JsonArray();
        List<String> ids;
        synchronized (order) {
            ids = new ArrayList<>(order);
        }
        for (int i = ids.size() - 1; i >= 0; i--) {
            Task task = tasks.get(ids.get(i));
            if (task != null) array.add(task.snapshot());
        }
        return array;
    }

    JsonObject start(JsonObject request, Consumer<JsonObject> publish) throws IOException {
        String rawUrl = required(request, "url").trim();
        URI uri = parseUrl(rawUrl);
        String directoryText = text(request, "directory", "").trim();
        Path directory = directoryText.isEmpty() ? defaultDownloadDirectory() : Path.of(directoryText);
        if (!directory.isAbsolute()) throw new IOException("请选择完整的保存目录路径");
        Files.createDirectories(directory);
        Path resolvedDir = directory.toRealPath();
        if (!Files.isDirectory(resolvedDir)) throw new IOException("保存位置不是有效文件夹");

        int requestedThreads = request.has("threads") && request.get("threads").isJsonPrimitive()
            ? request.get("threads").getAsInt() : DEFAULT_THREADS;
        int threads = Math.clamp(requestedThreads, MIN_THREADS, MAX_THREADS);
        String customFilename = text(request, "filename", "").trim();
        String initialName = customFilename.isEmpty() ? guessFilenameFromUri(uri) : sanitizeFilename(customFilename);

        Task task = new Task(
            UUID.randomUUID().toString(),
            uri.toString(),
            resolvedDir,
            customFilename.isEmpty() ? "" : initialName,
            initialName,
            threads,
            publish
        );
        tasks.put(task.id, task);
        synchronized (order) {
            order.add(task.id);
            trimHistory();
        }
        JsonObject initial = task.snapshot();
        task.emit(true);
        runner.execute(() -> executeTask(task, uri));
        return initial;
    }

    boolean cancel(String id) {
        if (id == null || id.isBlank()) return false;
        Task task = tasks.get(id);
        if (task == null) return false;
        return task.cancel();
    }

    boolean remove(String id) {
        if (id == null || id.isBlank()) return false;
        Task task = tasks.get(id);
        if (task == null) return false;
        if (task.isActive()) task.cancel();
        tasks.remove(id);
        order.remove(id);
        return true;
    }

    @Override
    public void close() {
        tasks.values().forEach(Task::cancel);
        runner.shutdownNow();
    }

    private void trimHistory() {
        while (order.size() > MAX_HISTORY) {
            String candidate = null;
            for (String id : order) {
                Task t = tasks.get(id);
                if (t == null || !t.isActive()) {
                    candidate = id;
                    break;
                }
            }
            if (candidate == null) break;
            order.remove(candidate);
            tasks.remove(candidate);
        }
    }

    private void executeTask(Task task, URI initialUri) {
        Path partFile = null;
        try {
            task.checkCancelled();
            ProbeResult probe = probe(initialUri, task);
            task.checkCancelled();

            String chosenName = !task.customFilename.isEmpty()
                ? task.customFilename
                : sanitizeFilename(probe.suggestedFilename());
            Path destination = uniqueDestination(task.directory, chosenName);
            task.filename = destination.getFileName().toString();
            task.savePath = destination.toString();
            task.totalBytes = probe.totalBytes();
            boolean useMultiThread = probe.supportsRange()
                && probe.totalBytes() > 1
                && task.configuredThreads > 1;
            task.multiThread = useMultiThread;
            task.status = "downloading";
            task.emit(true);

            partFile = task.directory.resolve("." + task.filename + "." + task.id.substring(0, 8) + ".kxlpart");
            if (useMultiThread) {
                try {
                    downloadMultiThreaded(probe.resolvedUrl(), probe.totalBytes(), partFile, task);
                } catch (RangeUnavailable unsupported) {
                    task.checkCancelled();
                    Files.deleteIfExists(partFile);
                    task.resetForSingleStream();
                    downloadSingleStream(probe.resolvedUrl(), probe.totalBytes(), partFile, task);
                }
            } else {
                downloadSingleStream(probe.resolvedUrl(), probe.totalBytes(), partFile, task);
            }
            task.checkCancelled();

            try {
                Files.move(partFile, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicUnsupported) {
                Files.move(partFile, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            partFile = null;

            task.activeThreads.set(0);
            task.speedBytesPerSec = 0;
            task.etaSeconds = 0;
            task.status = "completed";
            task.finishedAt = System.currentTimeMillis();
            task.emit(true);
        } catch (Exception failure) {
            if (partFile != null) {
                try { Files.deleteIfExists(partFile); } catch (IOException ignored) {}
            }
            task.activeThreads.set(0);
            task.speedBytesPerSec = 0;
            task.etaSeconds = -1;
            task.finishedAt = System.currentTimeMillis();
            if (task.cancelled.get()) {
                task.status = "cancelled";
                task.error = "";
            } else {
                task.status = "error";
                task.error = NetworkFailure.userMessage(failure);
            }
            task.emit(true);
        }
    }

    static ProbeResult probe(URI initialUri, Task task) throws IOException {
        HttpURLConnection conn = openWithRedirects(initialUri, "bytes=0-0", task);
        try {
            int status = conn.getResponseCode();
            URI resolved = conn.getURL().toURI();
            String disposition = conn.getHeaderField("Content-Disposition");
            String suggested = extractFilename(disposition, resolved);
            if (status == HttpURLConnection.HTTP_PARTIAL) {
                String range = conn.getHeaderField("Content-Range");
                long total = parseContentRangeTotal(range);
                boolean valid = total > 0 && ("bytes 0-0/" + total).equalsIgnoreCase(range.trim());
                return new ProbeResult(resolved, valid ? total : -1, valid, suggested);
            }
            if (status == HttpURLConnection.HTTP_OK) {
                long total = conn.getContentLengthLong();
                // A 200 reply ignored our Range request, even when Accept-Ranges advertises bytes.
                return new ProbeResult(resolved, total, false, suggested);
            }
            if (status == 416 || status == 400 || status == 501) {
                conn.disconnect();
                task.untrack(conn);
                HttpURLConnection fallback = openWithRedirects(resolved, null, task);
                try {
                    int code = fallback.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK) throw new IOException("服务器返回 HTTP " + code);
                    URI finalUri = fallback.getURL().toURI();
                    String name = extractFilename(fallback.getHeaderField("Content-Disposition"), finalUri);
                    return new ProbeResult(finalUri, fallback.getContentLengthLong(), false, name);
                } finally {
                    task.untrack(fallback);
                    fallback.disconnect();
                }
            }
            throw new IOException("下载服务器返回 HTTP " + status);
        } catch (java.net.URISyntaxException badUri) {
            throw new IOException("重定向后的下载地址无效", badUri);
        } finally {
            task.untrack(conn);
            conn.disconnect();
        }
    }

    private static final class RangeUnavailable extends IOException {
        RangeUnavailable() { super("服务器未按请求返回分段数据"); }
    }

    private void downloadMultiThreaded(URI url, long totalBytes, Path partFile, Task task) throws IOException {
        int workerCount = (int) Math.min(task.configuredThreads, totalBytes);
        // A fixed minimum chunk size would silently reduce concurrency for small downloads.
        long chunks = Math.max(workerCount, Math.ceilDiv(totalBytes, MAX_CHUNK_BYTES));
        long chunkSize = totalBytes / chunks;
        long extra = totalBytes % chunks;
        var next = new AtomicLong();
        try (FileChannel channel = FileChannel.open(partFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
             ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var completed = new java.util.concurrent.ExecutorCompletionService<Void>(pool);
            for (int i = 0; i < workerCount; i++) {
                completed.submit(() -> {
                    for (long index; (index = next.getAndIncrement()) < chunks;) {
                        task.checkCancelled();
                        long start = index * chunkSize + Math.min(index, extra);
                        long end = start + chunkSize - 1 + (index < extra ? 1 : 0);
                        downloadChunkWithRetry(url, new Chunk(start, end), channel, task);
                    }
                    return null;
                });
            }
            try {
                for (int i = 0; i < workerCount; i++) completed.take().get();
            } catch (ExecutionException failure) {
                task.cancelAllConnections();
                pool.shutdownNow();
                if (failure.getCause() instanceof IOException io) throw io;
                throw new IOException("多线程下载失败：" + failure.getCause().getMessage(), failure.getCause());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                task.cancelAllConnections();
                pool.shutdownNow();
                throw new IOException("下载已取消", interrupted);
            }
            task.checkCancelled();
            if (channel.size() != totalBytes || task.downloadedBytes.get() != totalBytes) {
                throw new IOException("下载文件长度不完整（已写入 " + channel.size() + " / " + totalBytes + " 字节）");
            }
        }
    }

    private void downloadChunkWithRetry(URI url, Chunk chunk, FileChannel channel, Task task) throws IOException {
        IOException lastError = null;
        long cursor = chunk.start();
        for (int attempt = 1; attempt <= 3; attempt++) {
            task.checkCancelled();
            HttpURLConnection conn = null;
            task.beginTransfer();
            try {
                conn = openWithRedirects(url, "bytes=" + cursor + "-" + chunk.end(), task);
                int status = conn.getResponseCode();
                if (status == HttpURLConnection.HTTP_OK || status == 416) throw new RangeUnavailable();
                if (status != HttpURLConnection.HTTP_PARTIAL) throw new IOException("分段下载返回 HTTP " + status);
                String expected = "bytes " + cursor + "-" + chunk.end() + "/" + task.totalBytes;
                String range = conn.getHeaderField("Content-Range");
                if (range == null || !expected.equalsIgnoreCase(range.trim())) throw new RangeUnavailable();
                try (InputStream input = conn.getInputStream()) {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    while (cursor <= chunk.end()) {
                        task.checkCancelled();
                        int maxRead = (int) Math.min(buffer.length, chunk.end() - cursor + 1);
                        int read = input.read(buffer, 0, maxRead);
                        if (read < 0) throw new IOException("分段数据提前结束");
                        ByteBuffer byteBuffer = ByteBuffer.wrap(buffer, 0, read);
                        while (byteBuffer.hasRemaining()) {
                            cursor += channel.write(byteBuffer, cursor);
                        }
                        task.recordBytes(read);
                    }
                }
                return;
            } catch (RangeUnavailable unsupported) {
                throw unsupported;
            } catch (IOException error) {
                lastError = error;
                if (task.cancelled.get() || attempt >= 3) break;
            } finally {
                task.activeThreads.decrementAndGet();
                if (conn != null) {
                    task.untrack(conn);
                    conn.disconnect();
                }
            }
            try {
                Thread.sleep(300L * attempt);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("下载已取消", interrupted);
            }
        }
        throw lastError != null ? lastError : new IOException("分段下载失败");
    }

    private void downloadSingleStream(URI url, long expectedBytes, Path partFile, Task task) throws IOException {
        task.beginTransfer();
        HttpURLConnection conn = openWithRedirects(url, null, task);
        try {
            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("下载服务器返回 HTTP " + status);
            }
            long length = expectedBytes > 0 ? expectedBytes : conn.getContentLengthLong();
            if (length > 0 && task.totalBytes <= 0) task.totalBytes = length;
            try (InputStream input = conn.getInputStream();
                 var output = Files.newOutputStream(partFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                long received = 0;
                for (int read; (read = input.read(buffer)) >= 0;) {
                    task.checkCancelled();
                    output.write(buffer, 0, read);
                    received += read;
                    task.recordBytes(read);
                }
                if (length > 0 && received != length) {
                    throw new IOException("文件未完整下载");
                }
            }
        } finally {
            task.activeThreads.set(0);
            task.untrack(conn);
            conn.disconnect();
        }
    }

    private static HttpURLConnection openWithRedirects(URI initial, String rangeHeader, Task task) throws IOException {
        URI current = initial;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            task.checkCancelled();
            var conn = (HttpURLConnection) current.toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (rangeHeader != null) conn.setRequestProperty("Range", rangeHeader);
            task.track(conn);
            try {
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = conn.getHeaderField("Location");
                    if (location != null && !location.isBlank()) {
                        URI next = current.resolve(location.trim());
                        parseUrl(next.toString());
                        task.untrack(conn);
                        conn.disconnect();
                        current = next;
                        continue;
                    }
                }
                return conn;
            } catch (IOException | RuntimeException error) {
                task.untrack(conn);
                conn.disconnect();
                throw error;
            }
        }
        throw new IOException("下载链接跳转次数过多");
    }

    static URI parseUrl(String raw) throws IOException {
        if (raw == null || raw.isBlank()) throw new IOException("请先粘贴下载链接");
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                throw new IOException("只能用 http 或 https 开头的下载链接");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new IOException("这条链接不完整，请重新复制再试");
            }
            return uri;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("这条链接格式不对，请检查一下再试", invalid);
        }
    }

    static long parseContentRangeTotal(String header) {
        if (header == null || header.isBlank()) return -1;
        Matcher matcher = CONTENT_RANGE_TOTAL.matcher(header.trim());
        if (!matcher.matches()) return -1;
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException overflow) {
            return -1;
        }
    }

    static String extractFilename(String contentDisposition, URI uri) {
        if (contentDisposition != null && !contentDisposition.isBlank()) {
            Matcher star = FILENAME_STAR.matcher(contentDisposition);
            if (star.find()) {
                String decoded = decodePercent(star.group(1).trim());
                if (!decoded.isBlank()) return sanitizeFilename(decoded);
            }
            Matcher quoted = FILENAME_QUOTED.matcher(contentDisposition);
            if (quoted.find()) {
                String candidate = quoted.group(1).trim();
                if (!candidate.isBlank()) return sanitizeFilename(candidate);
            }
            Matcher plain = FILENAME_PLAIN.matcher(contentDisposition);
            if (plain.find()) {
                String candidate = plain.group(1).trim().replaceAll("^\"|\"$", "");
                if (!candidate.isBlank()) return sanitizeFilename(candidate);
            }
        }
        return guessFilenameFromUri(uri);
    }

    static String guessFilenameFromUri(URI uri) {
        String path = uri.getRawPath();
        if (path != null && !path.isEmpty()) {
            int slash = path.lastIndexOf('/');
            String segment = slash >= 0 ? path.substring(slash + 1) : path;
            if (!segment.isBlank()) {
                String decoded = decodePercent(segment);
                if (!decoded.isBlank()) return sanitizeFilename(decoded);
            }
        }
        return "download.bin";
    }

    static String sanitizeFilename(String raw) {
        if (raw == null) return "download.bin";
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").trim();
        while (name.endsWith(".") || name.endsWith(" ")) name = name.substring(0, name.length() - 1);
        while (name.startsWith(".")) name = name.substring(1);
        if (name.isEmpty()) return "download.bin";
        int dot = name.indexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        if (WINDOWS_RESERVED.contains(base.toUpperCase(Locale.ROOT))) name = "_" + name;
        if (name.length() > 180) {
            int ext = name.lastIndexOf('.');
            if (ext > 0 && name.length() - ext <= 16) {
                name = name.substring(0, 180 - (name.length() - ext)) + name.substring(ext);
            } else {
                name = name.substring(0, 180);
            }
        }
        return name;
    }

    static Path uniqueDestination(Path directory, String filename) {
        Path candidate = directory.resolve(filename);
        if (!Files.exists(candidate)) return candidate;
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String ext = dot > 0 ? filename.substring(dot) : "";
        for (int index = 1; index < 10_000; index++) {
            Path next = directory.resolve(base + " (" + index + ")" + ext);
            if (!Files.exists(next)) return next;
        }
        return directory.resolve(base + "-" + System.currentTimeMillis() + ext);
    }

    private static String decodePercent(String value) {
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalid) {
            return value;
        }
    }

    static final class Task {
        final String id;
        final String url;
        final Path directory;
        final String customFilename;
        final int configuredThreads;
        final long startedAt = System.currentTimeMillis();
        private final Consumer<JsonObject> publish;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicLong downloadedBytes = new AtomicLong();
        private final AtomicInteger activeThreads = new AtomicInteger();
        private final AtomicInteger peakThreads = new AtomicInteger();
        private final Set<HttpURLConnection> activeConnections = ConcurrentHashMap.newKeySet();
        private final Deque<SpeedSample> speedWindow = new ArrayDeque<>();
        private final AtomicLong lastEmitMs = new AtomicLong();

        volatile String filename;
        volatile String savePath = "";
        volatile String status = "probing";
        volatile long totalBytes = -1;
        volatile boolean multiThread;
        volatile long speedBytesPerSec;
        volatile long etaSeconds = -1;
        volatile String error = "";
        volatile long finishedAt;

        Task(String id, String url, Path directory, String customFilename, String initialFilename,
             int configuredThreads, Consumer<JsonObject> publish) {
            this.id = id;
            this.url = url;
            this.directory = directory;
            this.customFilename = customFilename;
            this.filename = initialFilename;
            this.configuredThreads = configuredThreads;
            this.publish = publish;
        }

        boolean isActive() {
            return "probing".equals(status) || "downloading".equals(status);
        }

        void track(HttpURLConnection conn) {
            activeConnections.add(conn);
            if (cancelled.get()) {
                activeConnections.remove(conn);
                conn.disconnect();
            }
        }

        void untrack(HttpURLConnection conn) {
            activeConnections.remove(conn);
        }

        boolean cancel() {
            if (!isActive() && !cancelled.get()) return false;
            boolean changed = cancelled.compareAndSet(false, true);
            cancelAllConnections();
            return changed;
        }

        void cancelAllConnections() {
            for (HttpURLConnection conn : activeConnections) {
                try { conn.disconnect(); } catch (RuntimeException ignored) {}
            }
            activeConnections.clear();
        }

        void checkCancelled() throws IOException {
            if (cancelled.get() || Thread.currentThread().isInterrupted()) {
                throw new IOException("下载已取消");
            }
        }

        void beginTransfer() {
            int active = activeThreads.incrementAndGet();
            int previous = peakThreads.getAndAccumulate(active, Math::max);
            if (active > previous && (active == configuredThreads || active == 1)) emit(true);
        }

        synchronized void resetForSingleStream() {
            multiThread = false;
            downloadedBytes.set(0);
            speedWindow.clear();
            speedBytesPerSec = 0;
            etaSeconds = -1;
            emit(true);
        }

        void recordBytes(int count) {
            long total = downloadedBytes.addAndGet(count);
            long nowMs = System.currentTimeMillis();
            long prev = lastEmitMs.get();
            if (nowMs - prev >= PROGRESS_INTERVAL_MS && lastEmitMs.compareAndSet(prev, nowMs)) {
                updateSpeed(total);
                emit(false);
            }
        }

        private synchronized void updateSpeed(long total) {
            long now = System.nanoTime();
            speedWindow.addLast(new SpeedSample(now, total));
            long cutoff = now - 2_000_000_000L;
            while (speedWindow.size() > 2 && speedWindow.peekFirst().timeNanos() < cutoff) {
                speedWindow.removeFirst();
            }
            SpeedSample oldest = speedWindow.peekFirst();
            long elapsedNanos = oldest == null ? 0 : now - oldest.timeNanos();
            if (elapsedNanos >= 100_000_000L) {
                long delta = Math.max(0, total - oldest.bytes());
                long speed = Math.round(delta * 1_000_000_000.0 / elapsedNanos);
                speedBytesPerSec = speed;
                long expected = totalBytes;
                if (expected > 0 && speed > 0 && expected >= total) {
                    etaSeconds = Math.ceilDiv(expected - total, speed);
                } else {
                    etaSeconds = -1;
                }
            }
        }

        void emit(boolean force) {
            if (publish == null) return;
            if (force) lastEmitMs.set(System.currentTimeMillis());
            publish.accept(snapshot());
        }

        JsonObject snapshot() {
            var json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("url", url);
            json.addProperty("filename", filename);
            json.addProperty("directory", directory.toString());
            json.addProperty("savePath", savePath);
            json.addProperty("status", status);
            json.addProperty("downloadedBytes", downloadedBytes.get());
            json.addProperty("totalBytes", totalBytes);
            json.addProperty("speedBytesPerSec", speedBytesPerSec);
            json.addProperty("activeThreads", activeThreads.get());
            json.addProperty("peakThreads", peakThreads.get());
            json.addProperty("configuredThreads", configuredThreads);
            json.addProperty("multiThread", multiThread);
            json.addProperty("etaSeconds", etaSeconds);
            json.addProperty("error", error);
            json.addProperty("startedAt", startedAt);
            json.addProperty("finishedAt", finishedAt);
            return json;
        }
    }
}
