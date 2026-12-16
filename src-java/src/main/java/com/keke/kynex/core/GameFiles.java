package com.keke.kynex.core;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;

final class GameFiles {
    private static final Set<String> RESERVED = Set.of("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$");
    private static final int PARALLEL_DELETE_THRESHOLD = 32;
    private static final int PARALLEL_DELETE_WORKERS = 8;
    private GameFiles() {}

    static Path target(Path root, String name) throws IOException {
        if (name.isEmpty() || name.indexOf(':') >= 0 || name.indexOf('\\') >= 0) {
            throw new IOException("游戏资源路径无效");
        }
        Path relative = Path.of(name);
        if (relative.isAbsolute() || relative.getRoot() != null) throw new IOException("游戏资源路径无效");
        Path current = root.toRealPath();
        for (int i = 0; i < relative.getNameCount(); i++) {
            String part = relative.getName(i).toString();
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.endsWith(".") || part.endsWith(" ")) {
                throw new IOException("游戏资源路径无效");
            }
            String prefix = part.split("\\.", 2)[0].stripTrailing().toUpperCase(Locale.ROOT);
            if (RESERVED.contains(prefix) || prefix.matches("(COM|LPT)[1-9¹²³]")
                || part.codePoints().anyMatch(ch -> Character.isISOControl(ch) || "<>|\"?*".indexOf(ch) >= 0)) {
                throw new IOException("游戏资源路径含有保留名称或字符");
            }
            Path next = current.resolve(part);
            boolean parent = i + 1 < relative.getNameCount();
            if (parent && !Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createDirectory(next);
                } catch (FileAlreadyExistsException concurrent) {
                    // Another transfer may have created the same parent.
                }
            }
            if (Files.exists(next, LinkOption.NOFOLLOW_LINKS)
                && (Files.isSymbolicLink(next) || !next.toRealPath().equals(next))) {
                throw new IOException("游戏资源位置指向其他目录");
            }
            current = next;
        }
        return current;
    }

    static void removeStaging(Path staging) throws IOException {
        try (var paths = Files.walk(staging)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    static void deletePermanently(Path target) throws IOException {
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return;
        Path realRoot = target.toRealPath();
        if (Files.isSymbolicLink(target) || !target.equals(realRoot)) {
            throw new IOException("删除目标指向其他位置，已取消删除");
        }
        var files = new ArrayList<Path>();
        var dirs = new ArrayList<Path>();
        Files.walkFileTree(realRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (!dir.equals(realRoot) && (attrs.isSymbolicLink()
                        || (attrs.isOther() && !dir.toRealPath().startsWith(realRoot)))) {
                    deleteEntry(dir);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                files.add(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) throw exc;
                dirs.add(dir);
                return FileVisitResult.CONTINUE;
            }
        });

        deleteFiles(files);
        for (Path dir : dirs) {
            deleteEntry(dir);
        }
    }

    private static void deleteFiles(List<Path> files) throws IOException {
        if (files.size() < PARALLEL_DELETE_THRESHOLD) {
            for (Path file : files) deleteEntry(file);
            return;
        }
        var failure = new AtomicReference<IOException>();
        var permits = new Semaphore(PARALLEL_DELETE_WORKERS);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Path file : files) {
                if (failure.get() != null) break;
                permits.acquireUninterruptibly();
                executor.execute(() -> {
                    try {
                        if (failure.get() == null) deleteEntry(file);
                    } catch (IOException error) {
                        failure.compareAndSet(null, error);
                    } finally {
                        permits.release();
                    }
                });
            }
        }
        if (failure.get() != null) throw failure.get();
    }

    private static void deleteEntry(Path path) throws IOException {
        try {
            Files.deleteIfExists(path);
        } catch (IOException denied) {
            DosFileAttributeView dos = Files.getFileAttributeView(path, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (dos != null) {
                try {
                    dos.setReadOnly(false);
                } catch (IOException ignored) {
                    // Preserve the original delete failure below if clearing read-only fails.
                }
            }
            Files.deleteIfExists(path);
        }
    }
}
