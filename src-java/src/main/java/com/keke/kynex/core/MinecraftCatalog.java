package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import static com.keke.kynex.core.JsonFiles.required;
import static com.keke.kynex.core.JsonFiles.text;
import static com.keke.kynex.core.LaunchManifest.object;

final class MinecraftCatalog {
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static volatile JsonObject bundledManifest;
    private final GameDownloads downloads;

    MinecraftCatalog(GameDownloads downloads) { this.downloads = downloads; }

    JsonArray versions(Path root, boolean mirror, boolean refresh, BooleanSupplier stopped) throws IOException {
        Path cached = GameFiles.target(root, "cache/version-manifest.json");
        JsonElement saved = readCached(cached);
        if (!refresh) {
            if (valid(saved)) return saved.getAsJsonObject().getAsJsonArray("versions");
            JsonObject bundled = bundled();
            if (bundled != null) return bundled.getAsJsonArray("versions").deepCopy();
        }
        try {
            var response = downloads.document(MANIFEST, mirror, "", MinecraftCatalog::valid, stopped);
            try { JsonFiles.atomicWrite(cached, response.bytes()); }
            catch (IOException ignored) { /* A read-only cache need not hide valid live data. */ }
            return response.value().getAsJsonObject().getAsJsonArray("versions");
        } catch (IOException failure) {
            GameDownloads.check(stopped);
            if (valid(saved)) return saved.getAsJsonObject().getAsJsonArray("versions");
            throw failure;
        }
    }

    JsonArray refreshIfStale(Path root, boolean mirror) throws IOException {
        Path cache = GameFiles.target(root, "cache/version-manifest.json");
        if (Files.isRegularFile(cache) && Files.getLastModifiedTime(cache).toInstant()
            .plus(java.time.Duration.ofHours(1)).isAfter(java.time.Instant.now())) return null;
        return versions(root, mirror, true, () -> false);
    }

    JsonObject version(Path root, String id, boolean mirror, BooleanSupplier stopped) throws IOException {
        LaunchManifest.safeName(id);
        JsonObject entry = find(versions(root, mirror, false, stopped), id);
        if (entry != null) {
            try { return metadata(root, id, entry, mirror, stopped); }
            catch (IOException failure) {
                GameDownloads.check(stopped);
                // A cached or bundled list may point at a superseded package with a different SHA-1.
                JsonObject updated = find(versions(root, mirror, true, stopped), id);
                if (updated == null || updated.equals(entry)) throw failure;
                entry = updated;
            }
        } else {
            entry = find(versions(root, mirror, true, stopped), id);
        }
        if (entry == null) throw new IOException("版本清单中找不到此版本，请刷新后重试");
        return metadata(root, id, entry, mirror, stopped);
    }

    private JsonObject metadata(Path root, String id, JsonObject entry, boolean mirror, BooleanSupplier stopped)
            throws IOException {
        String sha = text(entry, "sha1", "");
        Path cached = GameFiles.target(root, "cache/version-metadata/" + id + ".json");
        Path previous = root.resolve("versions").resolve(id).resolve(id + ".json");
        if (!sha.isEmpty()) {
            for (Path path : new Path[]{cached, previous}) {
                if (!Files.isRegularFile(path) || Files.size(path) > GameDownloads.DOCUMENT_LIMIT
                    || !GameDownloads.matches(path, sha, stopped)) continue;
                JsonElement version = readCached(path);
                if (versionValid(version, id)) return version.getAsJsonObject();
            }
        }
        var response = downloads.document(required(entry, "url"), mirror, sha,
            value -> versionValid(value, id), stopped);
        JsonFiles.atomicWrite(cached, response.bytes());
        return response.value().getAsJsonObject();
    }

    private static JsonObject bundled() {
        JsonObject value = bundledManifest;
        if (value != null) return value;
        try (var stream = MinecraftCatalog.class.getResourceAsStream("/version-manifest.json")) {
            if (stream != null) {
                JsonElement parsed = JsonFiles.JSON.fromJson(
                    new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), JsonElement.class);
                if (valid(parsed)) {
                    value = parsed.getAsJsonObject();
                    bundledManifest = value;
                    return value;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to the live Mojang manifest.
        }
        return null;
    }

    private static JsonObject find(JsonArray versions, String id) {
        for (var row : versions) {
            var entry = object(row);
            if (id.equals(text(entry, "id", ""))) return entry;
        }
        return null;
    }

    private static boolean valid(JsonElement value) {
        return object(value).get("versions") instanceof JsonArray versions && !versions.isEmpty()
            && versions.asList().stream().allMatch(row -> text(object(row), "id", null) != null
                && text(object(row), "url", null) != null);
    }

    private static boolean versionValid(JsonElement value, String id) {
        JsonObject version = object(value);
        return id.equals(text(version, "id", "")) && version.get("libraries") instanceof JsonArray
            && text(version, "mainClass", null) != null;
    }

    private static JsonElement readCached(Path path) {
        try {
            if (Files.size(path) <= GameDownloads.DOCUMENT_LIMIT) return JsonFiles.read(path);
        } catch (IOException | JsonParseException ignored) {
            // A different source can replenish an unreadable cache.
        }
        return null;
    }
}
