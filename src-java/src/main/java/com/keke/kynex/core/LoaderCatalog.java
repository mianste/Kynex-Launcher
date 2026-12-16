package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;

import static com.keke.kynex.core.JsonFiles.required;
import static com.keke.kynex.core.JsonFiles.text;
import static com.keke.kynex.core.LaunchManifest.object;

final class LoaderCatalog {
    private static final Duration CACHE_AGE = Duration.ofHours(1);
    private static final java.util.Map<String, JsonArray> BUNDLED = new java.util.concurrent.ConcurrentHashMap<>();
    private final GameDownloads downloads;
    private final ForgeInstall forge;
    private final OptiFineInstall optiFine;

    LoaderCatalog(GameDownloads downloads) {
        this(downloads, new OptiFineInstall(downloads));
    }

    LoaderCatalog(GameDownloads downloads, OptiFineInstall optiFine) {
        this.downloads = downloads;
        this.forge = new ForgeInstall(downloads);
        this.optiFine = optiFine;
    }

    private final java.util.Set<Path> warming = java.util.concurrent.ConcurrentHashMap.newKeySet();

    JsonObject warm(Path root, boolean mirror) throws InterruptedException {
        if (!warming.add(root)) return new JsonObject();
        try { return warmMissing(root, mirror); }
        finally { warming.remove(root); }
    }

    private static boolean stale(Path root, String name) throws IOException {
        Path cache = GameFiles.target(root, "cache/loader-catalogs/" + name);
        return !Files.isRegularFile(cache)
            || Files.getLastModifiedTime(cache).toInstant().plus(CACHE_AGE).isBefore(Instant.now());
    }

    private JsonObject warmMissing(Path root, boolean mirror) throws InterruptedException {
        var work = new java.util.ArrayList<java.util.concurrent.Callable<Object>>();
        for (String loader : java.util.List.of("fabric", "quilt")) {
            for (String type : java.util.List.of("game", "loader")) work.add(() ->
                list(root, loader, type, mirror, stale(root, loader + "-" + type + ".json")));
        }
        work.add(() -> forge.versions(root, "1.20.1", "forge", mirror, stale(root, "forge-maven.xml")));
        work.add(() -> forge.versions(root, "1.21.1", "neoforge", mirror, stale(root, "neoforge-maven.xml")));
        work.add(() -> optiFine.warm(root, mirror));
        var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        int ready = 0;
        try {
            for (var task : pool.invokeAll(work)) {
                try { task.get(); ready++; }
                catch (java.util.concurrent.ExecutionException ignored) { /* A failed source can retry when its tab opens. */ }
            }
        } finally { pool.shutdownNow(); }
        var result = new JsonObject();
        result.addProperty("ready", ready);
        return result;
    }

    JsonArray versions(Path root, String game, String loader, boolean mirror, boolean refresh) throws IOException {
        LaunchManifest.safeName(game);
        var result = new JsonArray();
        if (loader.equals("vanilla")) return result;
        if (loader.equals("forge") || loader.equals("neoforge")) return forge.versions(root, game, loader, mirror, refresh);
        if (loader.equals("optifine")) {
            for (var item : optiFine.versions(root, game, mirror, refresh)) {
                result.add(required(item.getAsJsonObject(), "value"));
            }
            return result;
        }
        boolean builtIn = bundledGame(loader, game);
        JsonArray games = list(root, loader, "game", mirror, refresh, builtIn);
        if (games.asList().stream().noneMatch(row -> game.equals(text(object(row), "version", "")))) return result;
        for (JsonElement release : list(root, loader, "loader", mirror, refresh, builtIn)) {
            result.add(required(release.getAsJsonObject(), "version"));
        }
        return result;
    }

    private static boolean bundledGame(String loader, String game) {
        JsonArray games = bundled(loader, "game");
        if (games == null) return false;
        return games.asList().stream().anyMatch(row -> game.equals(text(object(row), "version", "")));
    }

    JsonObject profile(JsonObject base, String game, String loader, String version, boolean mirror,
                       BooleanSupplier stopped) throws IOException {
        LaunchManifest.safeName(game);
        LaunchManifest.safeName(version);
        String url = api(loader) + "/versions/loader/" + game + "/" + version + "/profile/json";
        var response = downloads.document(url, mirror, "", value -> {
            JsonObject profile = object(value);
            return game.equals(text(profile, "inheritsFrom", "")) && profile.get("libraries") instanceof JsonArray
                && text(profile, "mainClass", null) != null;
        }, stopped);
        var merged = LaunchManifest.merge(base, response.value()).getAsJsonObject();
        merged.add("downloads", base.get("downloads"));
        return merged;
    }

    private JsonArray list(Path root, String loader, String type, boolean mirror, boolean refresh) throws IOException {
        return list(root, loader, type, mirror, refresh, true);
    }

    private JsonArray list(Path root, String loader, String type, boolean mirror, boolean refresh,
                           boolean allowBundled) throws IOException {
        String url = api(loader) + "/versions/" + type;
        Path cache = GameFiles.target(root, "cache/loader-catalogs/" + loader + "-" + type + ".json");
        if (!refresh) {
            try {
                if (Files.size(cache) <= GameDownloads.DOCUMENT_LIMIT && (allowBundled
                    || Files.getLastModifiedTime(cache).toInstant().plus(CACHE_AGE).isAfter(Instant.now()))) {
                    JsonElement previous = JsonFiles.read(cache);
                    if (valid(previous)) return previous.getAsJsonArray();
                }
            } catch (IOException | JsonParseException ignored) {
                // The source can replace an unavailable cache.
            }
            if (allowBundled) {
                JsonArray built = bundled(loader, type);
                if (built != null) return built.deepCopy();
            }
        }
        var response = downloads.document(url, mirror, "", LoaderCatalog::valid, () -> false);
        try {
            JsonFiles.atomicWrite(cache, response.bytes());
        } catch (IOException ignored) {
            // A cache write failure does not invalidate the downloaded catalogue.
        }
        return response.value().getAsJsonArray();
    }

    private static JsonArray bundled(String loader, String type) {
        String key = loader + "-" + type;
        JsonArray value = BUNDLED.get(key);
        if (value != null) return value;
        try (var stream = LoaderCatalog.class.getResourceAsStream("/" + key + ".json")) {
            if (stream != null) {
                JsonElement parsed = JsonFiles.JSON.fromJson(
                    new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), JsonElement.class);
                if (valid(parsed)) {
                    value = parsed.getAsJsonArray();
                    BUNDLED.put(key, value);
                    return value;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // A missing bundled catalogue simply falls back to the network.
        }
        return null;
    }

    private static boolean valid(JsonElement value) {
        return value instanceof JsonArray rows && !rows.isEmpty()
            && rows.asList().stream().allMatch(row -> text(object(row), "version", null) != null);
    }

    private static String api(String loader) {
        return switch (loader) {
            case "fabric" -> "https://meta.fabricmc.net/v2";
            case "quilt" -> "https://meta.quiltmc.org/v3";
            default -> throw new IllegalArgumentException("所选加载器尚未接入 Java 安装流程");
        };
    }
}
