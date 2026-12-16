package com.keke.kynex.core;

import java.io.IOException;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.net.SocketException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

/** Uses Windows' TLS settings for known public URLs when the Java connection fails. */
final class WindowsHttps {
    private WindowsHttps() {}

    /** Stream public files without buffering the entire archive in memory. */
    static InputStream open(URI url, long limit, BooleanSupplier stopped) throws IOException {
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot == null || !System.getProperty("os.name", "").startsWith("Windows"))
            throw new SocketException("Windows 下载通道不可用");
        Path client = Path.of(systemRoot, "System32", "curl.exe");
        if (!Files.isRegularFile(client)) throw new SocketException("Windows 下载通道不可用");
        // Do not follow redirects here: the Java fallback validates every redirect host.
        Process process;
        try {
            process = new ProcessBuilder(client.toString(), "--disable", "--silent", "--fail", "--proto", "=https",
            "--location", "--max-redirs", "0", "--user-agent", "Kynex Launcher",
            "--connect-timeout", "15", "--max-time", "600", "--speed-limit", "1024", "--speed-time", "25",
            "--max-filesize", Long.toString(limit), "--", url.toASCIIString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException unavailable) {
            var failure = new SocketException("Windows 下载通道不可用");
            failure.initCause(unavailable);
            throw failure;
        }
        var watcher = Thread.ofVirtual().start(() -> {
            try {
                while (process.isAlive()) {
                    if (stopped.getAsBoolean()) { process.destroyForcibly(); return; }
                    Thread.sleep(100);
                }
            } catch (InterruptedException closed) { Thread.currentThread().interrupt(); }
        });
        return new FilterInputStream(process.getInputStream()) {
            private boolean ended;
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
            }
            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                GameDownloads.check(stopped);
                int count = super.read(bytes, offset, length);
                if (count < 0 && !ended) {
                    ended = true;
                    try {
                        int status = process.waitFor();
                        GameDownloads.check(stopped);
                        if (status != 0) throw new SocketException("Windows 下载连接失败（" + status + "），切换下载通道");
                    } catch (InterruptedException cancelled) {
                        Thread.currentThread().interrupt();
                        throw new IOException("下载已取消", cancelled);
                    }
                }
                return count;
            }
            @Override public void close() throws IOException {
                if (process.isAlive()) process.destroyForcibly();
                watcher.interrupt();
                super.close();
            }
        };
    }

    static byte[] read(URI url, int timeoutMillis, int limit) throws IOException {
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot == null || !System.getProperty("os.name", "").startsWith("Windows")) {
            throw new IOException("此系统没有可用的 Windows HTTPS 客户端");
        }
        Path client = Path.of(systemRoot, "System32", "curl.exe");
        if (!Files.isRegularFile(client)) throw new IOException("此系统没有可用的 Windows HTTPS 客户端");
        String timeout = Integer.toString(Math.max(1, timeoutMillis / 1000));
        var process = new ProcessBuilder(client.toString(), "--disable", "--silent", "--fail", "--proto", "=https",
            "--user-agent", "Kynex Launcher/1.7.0",
            "--connect-timeout", timeout, "--max-time", timeout, "--max-filesize", Integer.toString(limit),
            "--", url.toASCIIString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (var input = process.getInputStream()) {
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("资源请求超过大小限制");
            if (process.waitFor() != 0) throw new IOException("Windows HTTPS 请求失败");
            return bytes;
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new IOException("资源请求已取消", cancelled);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
