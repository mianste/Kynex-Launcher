package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftInstallerTest {
    @Test
    void mirrorsReportWhatFailedWithoutMislabelingTheOfficialSource() throws Exception {
        var downloads = new GameDownloads(address -> {
            if (address.getHost().equals("bmclapi2.bangbang93.com")) {
                throw new javax.net.ssl.SSLHandshakeException("fixture connection failed");
            }
            return new java.io.ByteArrayInputStream("""
                {"latest":{"release":"1.21.1"},"versions":[{"id":"1.21.1"}]}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
        var rows = downloads.benchmark();
        var mirror = rows.get(0).getAsJsonObject();
        assertFalse(mirror.get("ok").getAsBoolean());
        assertEquals("HTTPS 握手失败", mirror.get("reason").getAsString());
        assertTrue(rows.get(1).getAsJsonObject().get("ok").getAsBoolean());
    }

    static final String ID = "1.7.10";

    @Test
    void verifiesAndReusesGameFilesWithoutOverwritingAnExistingInstance(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var catalog = new MinecraftCatalog(remote.downloads);
        assertEquals(ID, catalog.versions(root, true, true, () -> false).get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(1, remote.requests.get("bmclapi2.bangbang93.com/mc/game/version_manifest_v2.json"));
        var installer = new MinecraftInstaller(remote.downloads);
        var first = installer.install(root, request(), true, new MinecraftInstaller.Progress() {});
        Path initial = Path.of(first.get("path").getAsString());
        Path save = Files.createDirectories(initial.resolve("saves/生存")).resolve("level.dat");
        Files.writeString(save, "original save");
        var second = installer.install(root, request(), true, new MinecraftInstaller.Progress() {});

        assertEquals("测试游戏 (2)", second.get("name").getAsString());
        assertNotEquals(first.get("id"), second.get("id"));
        assertEquals("original save", Files.readString(save));
        assertEquals("client payload", Files.readString(initial.resolve("client.jar")));
        assertEquals("dependency payload", Files.readString(root.resolve("libraries/test/lib/1/lib-1.jar")));
        assertEquals("translated asset", Files.readString(root.resolve("assets/virtual/legacy/sample/旧版.txt")));
        assertEquals(1, remote.requests.get("piston-data.mojang.com/client.jar"));
        assertEquals(1, remote.requests.get("piston-meta.mojang.com/version.json"));
        try (var objects = Files.list(root.resolve("assets/objects"))) {
            assertEquals(1, objects.count());
        }
        assertEquals(ID, catalog.versions(root, false, true, () -> false).get(0).getAsJsonObject().get("id").getAsString());
    }

    @Test
    void reusesOnlyVerifiedLocalClientsWhenCacheIsMissing(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var installer = new MinecraftInstaller(remote.downloads);
        var expected = remote.resources.get("/client.jar");
        var progress = new MinecraftInstaller.Progress() {};
        var first = installer.install(root, request(), false, progress);
        Path cache = root.resolve("cache/game-clients/" + sha(expected) + "/client.jar");
        Files.delete(cache);
        var second = installer.install(root, request(), false, progress);
        assertEquals(1, remote.requests.get("piston-data.mojang.com/client.jar"));
        for (var entry : new JsonObject[]{first, second}) {
            Path local = Path.of(entry.get("path").getAsString()).resolve("client.jar");
            assertArrayEquals(expected, Files.readAllBytes(local));
            Files.write(local, new byte[expected.length]);
        }
        installer.install(root, request(), false, progress);
        assertEquals(2, remote.requests.get("piston-data.mojang.com/client.jar"));
        assertArrayEquals(expected, Files.readAllBytes(cache));
    }

    @Test
    void installsLoaderProfilesOverTheOriginalClientAndReusesTheCatalogue(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var catalog = new LoaderCatalog(remote.downloads);
        var projects = components(remote);
        var installer = new MinecraftInstaller(remote.downloads, projects, root);
        for (String loader : new String[]{"fabric", "quilt"}) {
            assertEquals("0.16.10", catalog.versions(root, ID, loader, false, false).get(0).getAsString());
            assertTrue(catalog.versions(root, "1.2.5", loader, false, false).isEmpty());
            var request = request();
            request.addProperty("loader", loader);
            request.addProperty("loaderVersion", "0.16.10");
            String project = loader.equals("fabric") ? "P7dR8mSH" : "qvIfYCYJ";
            var installed = installer.install(root, request, false, new MinecraftInstaller.Progress() {
                @Override public void publish(Path staging, Path destination) throws IOException {
                    assertTrue(Files.isRegularFile(staging.resolve("mods/" + project + ".jar")));
                    assertTrue(Files.isRegularFile(staging.resolve("mods/dependency.jar")));
                    assertTrue(JsonFiles.read(staging.resolve("installed-projects.json")).getAsJsonObject().has(project));
                    MinecraftInstaller.Progress.super.publish(staging, destination);
                }
            });
            var instance = Path.of(installed.get("path").getAsString());
            Path jar = instance.resolve("mods/" + project + ".jar");
            Files.move(jar, jar.resolveSibling("renamed.jar.disabled"));
            var repair = projects.ensureLoaderComponents(root, root, instance, installed, new MinecraftInstaller.Progress() {}, () -> {});
            assertFalse(repair.get("installed").getAsBoolean());
            assertFalse(Files.exists(jar));
            Files.delete(jar.resolveSibling("renamed.jar.disabled"));
            assertTrue(projects.ensureLoaderComponents(root, root, instance, installed, new MinecraftInstaller.Progress() {},
                () -> {}).get("installed").getAsBoolean());
            assertTrue(Files.exists(jar));
            assertEquals(loader, installed.get("loader").getAsString());
            assertEquals("loader.Main", JsonFiles.read(instance.resolve("version.json")).getAsJsonObject().get("mainClass").getAsString());
            assertEquals("client payload", Files.readString(instance.resolve("client.jar")));
            assertEquals("loader dependency", Files.readString(root.resolve("libraries/test/loader/1/loader-1.jar")));
        }
        assertEquals(1, remote.requests.get("meta.fabricmc.net/v2/versions/game"));
        assertEquals(1, remote.requests.get("meta.quiltmc.org/v3/versions/game"));
    }

    @Test
    void emptyComponentListAllowsLoaderOnlyButErrorsAndBadHashesNeverPublish(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var request = request();
        request.addProperty("loader", "fabric");
        request.addProperty("loaderVersion", "0.16.10");
        var progress = new MinecraftInstaller.Progress() {};
        var projects = components(remote);
        remote.resources.put("/P7dR8mSH.jar", bytes("corrupt"));
        var installer = new MinecraftInstaller(remote.downloads, projects, root);
        assertThrows(IOException.class, () -> installer.install(root, request, false, progress));
        assertEmpty(root.resolve("cache/installing"));
        assertEmpty(root.resolve("instances"));
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        var network = new CatalogNetwork((uri, timeout, limit, image, key) -> {
            if (attempts.incrementAndGet() == 1) throw new java.net.SocketTimeoutException("slow direct connection");
            assertEquals(CatalogNetwork.SEARCH_RETRY_TIMEOUT, timeout);
            return bytes("[]");
        });
        var unsupported = new MinecraftInstaller(remote.downloads, new ProjectInstaller(remote.downloads, network), root);
        var result = unsupported.install(root, request, false, progress);
        assertEquals(2, attempts.get());
        assertTrue(result.get("componentNotice").getAsString().contains("Fabric API"));
        assertEmpty(Path.of(result.get("path").getAsString()).resolve("mods"));
        var pack = installer.install(root, request, false, progress, (path, info) -> info.addProperty("modpack", true));
        var packPath = Path.of(pack.get("path").getAsString());
        projects.ensureLoaderComponents(root, root, packPath, pack, progress, () -> {});
        assertEmpty(packPath.resolve("mods"));
    }

    @Test
    void cancellingDuringComponentTransferLeavesNoPartialInstance(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var installer = new MinecraftInstaller(remote.downloads, components(remote), root);
        var request = request();
        request.addProperty("loader", "fabric");
        request.addProperty("loaderVersion", "0.16.10");
        var progress = new MinecraftInstaller.Progress() {
            private boolean cancelled;
            @Override public boolean stopped() { return cancelled; }
            @Override public void update(String stage, int done, int total) {
                if (stage.startsWith("校验完成：dependency.jar")) cancelled = true;
            }
        };
        assertEquals("下载已取消", assertThrows(IOException.class, () ->
            installer.install(root, request, false, progress)).getMessage());
        assertEmpty(root.resolve("instances"));
        assertEmpty(root.resolve("cache/installing"));
    }

    @Test
    void sharedComponentsRollBackWithTheInstanceAndPreserveUserFiles(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var installer = new MinecraftInstaller(remote.downloads, components(remote), root);
        var request = request();
        request.addProperty("loader", "fabric");
        request.addProperty("loaderVersion", "0.16.10");
        request.add("settings", WorkshopPlans.json("isolation", "shared"));
        Path mods = Files.createDirectories(root.resolve("shared/mods"));
        Files.writeString(mods.resolve("other.jar"), "untouched");
        var error = assertThrows(IOException.class, () -> installer.install(root, request, false, new MinecraftInstaller.Progress() {
            @Override public void publish(Path staging, Path destination) throws IOException {
                assertTrue(Files.exists(mods.resolve("P7dR8mSH.jar")));
                throw new IOException("publication failed");
            }
        }));
        assertEquals("publication failed", error.getMessage());
        assertEmpty(root.resolve("instances"));
        assertEmpty(root.resolve("cache/installing"));
        try (var entries = Files.list(mods)) { assertEquals(1, entries.count()); }
        assertEquals("untouched", Files.readString(mods.resolve("other.jar")));
    }

    private static ProjectInstaller components(Fixture remote) throws Exception {
        var releases = new java.util.HashMap<String, String>();
        for (String project : new String[]{"P7dR8mSH", "qvIfYCYJ", "dependency"}) {
            var data = new java.io.ByteArrayOutputStream();
            boolean quilt = project.equals("qvIfYCYJ");
            try (var jar = new ZipOutputStream(data)) {
                jar.putNextEntry(new ZipEntry(quilt ? "quilt.mod.json" : "fabric.mod.json"));
                jar.write(bytes(quilt ? "{\"quilt_loader\":{\"id\":\"quilted_fabric_api\"}}"
                    : project.equals("dependency") ? "{\"id\":\"other\"}" : "{\"id\":\"fabric-api\"}"));
            }
            remote.resources.put("/" + project + ".jar", data.toByteArray());
            String deps = project.equals("dependency") ? "[]" : "[{\"project_id\":\"dependency\",\"dependency_type\":\"required\"}]";
            releases.put("/v2/project/" + project + "/version", """
                [{"id":"%1$s-v","project_id":"%1$s","game_versions":["%2$s"],"loaders":%3$s,"dependencies":%4$s,
                "files":[{"filename":"%1$s.jar","url":"https://cdn.modrinth.com/%1$s.jar","hashes":{"sha1":"%5$s"}}]}]
                """.formatted(project, ID, project.equals("dependency") ? "[\"fabric\",\"quilt\"]"
                    : quilt ? "[\"quilt\"]" : "[\"fabric\"]", deps, sha(data.toByteArray())));
        }
        return new ProjectInstaller(remote.downloads, new CatalogNetwork((uri, timeout, limit, image, key) -> {
            if (uri.getPath().equals("/v2/project/dependency")) return bytes("{\"project_type\":\"mod\"}");
            assertTrue(uri.getQuery().contains(ID));
            assertTrue(uri.getQuery().contains(uri.getPath().contains("P7dR8mSH") ? "fabric"
                : uri.getPath().contains("qvIfYCYJ") ? "quilt" : "loaders"));
            assertTrue(releases.containsKey(uri.getPath()), uri.toString());
            return bytes(releases.get(uri.getPath()));
        }));
    }

    @Test
    void retriesInterruptedDownloadsAndAcceptsAnEmptyFileWithAValidChecksum(@TempDir Path root) throws Exception {
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        var downloads = new GameDownloads(ignored -> {
            if (attempts.incrementAndGet() == 1) throw new java.net.SocketException("connection reset");
            return new ByteArrayInputStream(new byte[0]);
        });
        Path file = root.resolve("test.jar");
        downloads.file("https://libraries.minecraft.net/test.jar", false, file, sha(new byte[0]), 1, () -> false);
        assertEquals(0, Files.size(file));
        assertEquals(2, attempts.get());

        attempts.set(0);
        var metadata = new GameDownloads(ignored -> {
            if (attempts.incrementAndGet() == 1) throw new java.net.SocketTimeoutException("timed out");
            return new ByteArrayInputStream(bytes("[8]"));
        });
        assertEquals(8, metadata.document("https://api.adoptium.net/test", false, "", value -> value.isJsonArray(),
            () -> false).value().getAsJsonArray().get(0).getAsInt());
        assertEquals(2, attempts.get());
    }

    @Test
    void retriesSpuriousHttp400And503OnAssetDownloadsWithoutRetrying404(@TempDir Path root) throws Exception {
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        var downloads = new GameDownloads(ignored -> {
            int call = attempts.incrementAndGet();
            if (call == 1) throw new GameDownloads.HttpError(400);
            if (call == 2) throw new GameDownloads.HttpError(503);
            return new ByteArrayInputStream(bytes("asset payload"));
        });
        Path file = root.resolve("asset.bin");
        downloads.file("https://resources.download.minecraft.net/4e/4ef46fd3165dcd588f4b2d945d4aacca9ad90d42",
            false, file, sha(bytes("asset payload")), 1024, () -> false);
        assertEquals("asset payload", Files.readString(file));
        assertEquals(3, attempts.get());

        var notFoundAttempts = new java.util.concurrent.atomic.AtomicInteger();
        var missing = new GameDownloads(ignored -> {
            notFoundAttempts.incrementAndGet();
            throw new GameDownloads.HttpError(404);
        });
        assertThrows(IOException.class, () -> missing.file(
            "https://resources.download.minecraft.net/4e/missing", false, root.resolve("missing.bin"), "", 1024, () -> false));
        assertEquals(1, notFoundAttempts.get());
    }

    @Test
    void downloadsLargeLoaderInstallerInParallelRangesAndVerifiesSha1(@TempDir Path root) throws Exception {
        byte[] payload = new byte[2 * 1024 * 1024 + 54321];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) ((i * 31 + 7) & 0xFF);
        String expectedSha = sha(payload);
        var rangeCalls = new java.util.concurrent.atomic.AtomicInteger();
        var downloads = new GameDownloads(new GameDownloads.Connection() {
            @Override public InputStream open(URI address) {
                throw new AssertionError("Should use parallel ranges instead of single stream");
            }
            @Override public GameDownloads.RangeInfo probeRange(URI address, int timeoutMillis) {
                return new GameDownloads.RangeInfo(address, payload.length);
            }
            @Override public GameDownloads.RangeStream openRange(URI address, long start, long end, long size, int timeoutMillis) {
                rangeCalls.incrementAndGet();
                int len = (int) (end - start + 1);
                return new GameDownloads.RangeStream(new ByteArrayInputStream(payload, (int) start, len), null);
            }
            @Override public GameDownloads.RangeStream openResolvedRange(GameDownloads.ResolvedEndpoint endpoint, long start, long end, long size, int timeoutMillis) {
                return openRange(endpoint.origin(), start, end, size, timeoutMillis);
            }
        });
        Path dest = root.resolve("neoforge-installer.jar");
        var lastTotal = new java.util.concurrent.atomic.AtomicLong();
        downloads.downloadLarge(
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/26.1.1.15-beta/neoforge-26.1.1.15-beta-installer.jar",
            false, dest, expectedSha, GameDownloads.FILE_LIMIT, 8, () -> false, (done, total) -> lastTotal.set(total));
        assertArrayEquals(payload, Files.readAllBytes(dest));
        assertEquals(8, rangeCalls.get());
        assertEquals(payload.length, lastTotal.get());
    }

    @Test
    void fallsBackToDomesticMirrorWhenOfficialTimesOut(@TempDir Path root) throws Exception {
        var hosts = new java.util.ArrayList<String>();
        var downloads = new GameDownloads(address -> {
            hosts.add(address.getHost());
            if ("maven.neoforged.net".equals(address.getHost())) {
                throw new java.net.SocketTimeoutException("official unreachable without proxy");
            }
            return new ByteArrayInputStream(bytes("mirror payload"));
        });
        Path dest = root.resolve("installer.jar");
        downloads.file(
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/21.8.31/neoforge-21.8.31-installer.jar",
            false, dest, sha(bytes("mirror payload")), 1024, () -> false);
        assertEquals("mirror payload", Files.readString(dest));
        assertTrue(hosts.contains("maven.neoforged.net"));
        assertTrue(hosts.contains("bmclapi2.bangbang93.com"));
    }

    @Test
    void skipsAnUnreachableMirrorForTheNextDownload(@TempDir Path root) throws Exception {
        var mirrorRequests = new java.util.concurrent.atomic.AtomicInteger();
        var downloads = new GameDownloads(address -> {
            if (address.getHost().equals("bmclapi2.bangbang93.com")) {
                mirrorRequests.incrementAndGet();
                throw new java.net.SocketTimeoutException("timed out");
            }
            return new ByteArrayInputStream(bytes("official data"));
        });
        for (String name : new String[]{"one.jar", "two.jar"}) {
            downloads.file("https://libraries.minecraft.net/" + name, true, root.resolve(name),
                sha(bytes("official data")), 1024, () -> false);
        }
        assertEquals(1, mirrorRequests.get());
    }

    @Test
    void leavesNoInstanceAfterACorruptDownloadOrCancellation(@TempDir Path root) throws Exception {
        var remote = new Fixture();
        var installer = new MinecraftInstaller(remote.downloads);
        remote.resources.put("/client.jar", bytes("invalid contents"));
        var error = assertThrows(IOException.class, () ->
            installer.install(root, request(), false, new MinecraftInstaller.Progress() {}));
        assertTrue(error.getMessage().contains("校验失败"));
        assertEmpty(root.resolve("instances"));
        assertEmpty(root.resolve("cache/installing"));
        assertEmpty(root.resolve("cache/game-clients").resolve(sha(bytes("client payload"))));

        var progress = new MinecraftInstaller.Progress() {
            private boolean cancel;
            @Override public boolean stopped() { return cancel; }
            @Override public void update(String stage, int done, int total) { cancel = stage.equals("准备游戏客户端"); }
        };
        assertEquals("下载已取消", assertThrows(IOException.class, () ->
            installer.install(root, request(), false, progress)).getMessage());
        assertEmpty(root.resolve("instances"));
        assertEmpty(root.resolve("cache/installing"));
    }

    @Test
    void extractsRuntimeDirectoriesAndRejectsPathsOutsideOfStaging(@TempDir Path root) throws Exception {
        Path archive = root.resolve("runtime.zip");
        Path staging = Files.createDirectory(root.resolve("staging"));
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("jre/bin/"));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("jre/bin/java.exe"));
            zip.write(bytes("runtime"));
            zip.closeEntry();
        }
        GameRuntimeInstaller.extract(archive, staging, new MinecraftInstaller.Progress() {});
        assertEquals("runtime", Files.readString(staging.resolve("jre/bin/java.exe")));
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("../outside.txt"));
            zip.write(bytes("outside"));
            zip.closeEntry();
        }
        assertThrows(IOException.class, () -> GameRuntimeInstaller.extract(archive, staging, new MinecraftInstaller.Progress() {}));
        assertFalse(Files.exists(root.resolve("outside.txt")));
    }

    private static void assertEmpty(Path path) throws IOException {
        try (var files = Files.list(path)) { assertEquals(0, files.count()); }
    }

    private static JsonObject request() {
        var request = new JsonObject();
        request.addProperty("name", "测试游戏");
        request.addProperty("version", ID);
        request.addProperty("loader", "vanilla");
        return request;
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    private static String sha(byte[] value) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(value));
    }

    static final class Fixture {
        final Map<String, byte[]> resources = new ConcurrentHashMap<>();
        final Map<String, Integer> requests = new ConcurrentHashMap<>();
        final GameDownloads downloads = new GameDownloads(this::open);

        Fixture() throws Exception {
            byte[] assets = bytes("translated asset");
            String hash = sha(assets);
            resources.put("/" + hash.substring(0, 2) + "/" + hash, assets);
            byte[] index = bytes(("""
                {"virtual":true,"objects":{"sample/旧版.txt":{"hash":"%s"},"sample/复制.txt":{"hash":"%s"}}}
                """).formatted(hash, hash));
            byte[] client = bytes("client payload");
            byte[] library = bytes("dependency payload");
            byte[] version = bytes(("""
                {"id":"%s","mainClass":"game.Main","downloads":{"client":{
                    "url":"https://piston-data.mojang.com/client.jar","sha1":"%s","size":%d
                 }},
                 "libraries":[{"name":"test:lib:1","downloads":{"artifact":{
                    "url":"https://libraries.minecraft.net/test/lib/1/lib-1.jar","path":"test/lib/1/lib-1.jar","sha1":"%s"
                 }}}],
                 "assetIndex":{"id":"legacy","url":"https://piston-meta.mojang.com/index.json","sha1":"%s"}}
                """).formatted(ID, sha(client), client.length, sha(library), sha(index)));
            resources.put("/client.jar", client);
            resources.put("/version.json", version);
            resources.put("/index.json", index);
            resources.put("/test/lib/1/lib-1.jar", library);
            resources.put("/test/loader/1/loader-1.jar", bytes("loader dependency"));
            for (String api : new String[]{"/v2", "/v3"}) {
                resources.put(api + "/versions/game", bytes("[{\"version\":\"" + ID + "\"}]"));
                resources.put(api + "/versions/loader", bytes("[{\"version\":\"0.16.10\"}]"));
                resources.put(api + "/versions/loader/" + ID + "/0.16.10/profile/json", bytes("""
                    {"id":"sample-loader","inheritsFrom":"1.7.10","mainClass":"loader.Main",
                     "downloads":{},"libraries":[{"name":"test:loader:1","url":"https://maven.fabricmc.net/"}]}
                    """));
            }
            resources.put("/mc/game/version_manifest_v2.json", bytes(("""
                {"versions":[{"id":"%s","url":"https://piston-meta.mojang.com/version.json","sha1":"%s"}]}
                """).formatted(ID, sha(version))));
        }

        private InputStream open(URI uri) throws IOException {
            String path = uri.getPath();
            requests.merge(uri.getHost() + path, 1, Integer::sum);
            if (uri.getHost().equals("bmclapi2.bangbang93.com") && path.equals("/client.jar")) {
                return new ByteArrayInputStream(bytes("corrupt mirror"));
            }
            if (uri.getHost().equals("bmclapi2.bangbang93.com") && !path.contains("manifest")) throw new IOException("镜像暂时不可用");
            if (uri.getHost().equals("piston-meta.mojang.com") && path.contains("manifest")
                && requests.containsKey("bmclapi2.bangbang93.com" + path)) throw new IOException("离线测试");
            byte[] body = resources.get(path);
            if (body == null) throw new IOException("未登记测试文件：" + path);
            return new ByteArrayInputStream(body);
        }
    }
}
