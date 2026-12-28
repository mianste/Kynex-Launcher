package com.keke.kynex.core;

import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

final class ResourceMigrationTest {
    @Test
    void matchesEnabledModsAcrossProvidersWithoutRelyingOnTheFilename(@TempDir Path temp) throws Exception {
        Path root = temp.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Path mods = Files.createDirectory(instance.resolve("mods"));
        JsonFiles.write(instance.resolve("kxl.json"), json("""
            {"id":"test","version":"26.4.1","loader":"fabric"}
            """));
        String original = "fabric-api-0.170.1+26.4.1.jar";
        Path local = Files.writeString(mods.resolve(original), "1");
        JsonFiles.write(instance.resolve("installed-projects.json"), json("""
            {"P7dR8mSH":{"file":"fabric-api-0.170.1+26.4.1.jar","version":"modrinth",
             "sha1":"356a192b7913b04c54574d18c28d46e6395428ab"}}
            """));
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            if (url.getPath().endsWith("/mods/306612")) return bytes("""
                {"data":{"id":306612,"classId":6,"name":"Fabric API"}}
                """);
            if (url.getPath().endsWith("/mods/306612/files")) return bytes("""
                {"data":[{"id":111,"modId":306612,"fileName":"fabric-api-0.170.1-26.4.1.jar","fileLength":1,
                  "gameVersions":["26.4.1","Fabric"],"downloadUrl":"https://edge.forgecdn.net/api.jar",
                  "hashes":[{"algo":1,"value":"356a192b7913b04c54574d18c28d46e6395428ab"}]}]}
                """);
            throw new IOException("unexpected request: " + url);
        });
        network.rememberVersion("curseforge", "10160522", json("""
            {"id":10160522,"modId":60089,"fileName":"mouse.jar","gameVersions":["26.4.1","Fabric"],
             "downloadUrl":"https://edge.forgecdn.net/mouse.jar","dependencies":[{"modId":306612,"relationType":3}],
             "hashes":[{"algo":1,"value":"da39a3ee5e6b4b0d3255bfef95601890afd80709"}]}
            """));
        var installer = new ProjectInstaller(new GameDownloads(url -> {
            assertEquals("/mouse.jar", url.getPath());
            return new ByteArrayInputStream(new byte[0]);
        }), network);
        var request = json("""
            {"id":"test","kind":"mods","project":"60089","versionId":"10160522","source":"curseforge"}
            """);
        assertTrue(hasDependency(installer, root, request));
        assertEquals(1, installer.install(root, root, request, new MinecraftInstaller.Progress() {}).get("files").getAsInt());
        assertFalse(Files.exists(mods.resolve("fabric-api-0.170.1-26.4.1.jar")));
        Files.delete(instance.resolve("installed-projects.json"));
        local = Files.move(local, mods.resolve("renamed.jar"));
        assertTrue(hasDependency(installer, root, request));
        local = Files.move(local, mods.resolve("renamed.jar.disabled"));
        assertFalse(hasDependency(installer, root, request));
        Files.writeString(mods.resolve(original), "2");
        assertFalse(hasDependency(installer, root, request));
    }

    private static boolean hasDependency(ProjectInstaller installer, Path root, JsonObject request) throws Exception {
        return installer.requirements(root, root, request).getAsJsonArray("dependencies").get(0)
            .getAsJsonObject().get("installed").getAsBoolean();
    }

    @Test
    void fabricResourceStatusRequiresTheActualReloadInThisInstancesLatestLog(@TempDir Path temp) throws Exception {
        Path root = temp.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        var request = json("{\"id\":\"test\",\"version\":\"26.4.1\",\"loader\":\"fabric\"}");
        JsonFiles.write(instance.resolve("kxl.json"), request);
        Path logs = Files.createDirectory(instance.resolve("logs"));
        String log = "[12:07:29] [main/INFO]: Loading Minecraft 26.4.1 with Fabric Loader 0.20.1\r\n"
            + "\t- fabric-api 0.170.1+26.4.1\r\n[12:07:42] [Render thread/INFO]: Reloading ResourceManager: vanilla, fabric-api-base";
        Files.writeString(logs.resolve("latest.log"), log + ", fabric-api");
        assertTrue(LocalGameFiles.fabricResources(root, request).isEmpty());
        Path launch = Files.writeString(logs.resolve("kxl-launch-1.log"), log);
        assertTrue(LocalGameFiles.fabricResources(root, request).isEmpty());
        Files.writeString(launch, log + ", fabric-api, fabric-renderer-api-v1");
        var status = LocalGameFiles.fabricResources(root, request);
        assertEquals("0.170.1+26.4.1", status.get("apiVersion").getAsString());
        assertEquals("0.20.1", status.get("loaderVersion").getAsString());
        Files.setLastModifiedTime(launch, java.nio.file.attribute.FileTime.fromMillis(1));
        Files.writeString(logs.resolve("kxl-launch-2.log"), log.replace("26.4.1", "26.4") + ", fabric-api");
        assertTrue(LocalGameFiles.fabricResources(root, request).isEmpty());
    }

    @Test
    void pixelmapSearchAndDetailsRecoverFromJavaHandshakeFailure(@TempDir Path root) throws Exception {
        var fallbackCalls = new AtomicInteger();
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            throw new SSLHandshakeException("test handshake failure");
        }, (url, timeout, limit, image, key) -> {
            assertEquals("goto.pixelmap.cc", url.getHost());
            assertTrue(key.isEmpty());
            fallbackCalls.incrementAndGet();
            if (url.getPath().endsWith("/search")) {
                assertTrue(url.getQuery().contains("version=26.4.1"));
                return bytes("""
                    {"total":1,"items":[{"slug":"example","title":"示例地图","download_allowed":true}]}
                    """);
            }
            assertTrue(url.getPath().endsWith("/query/example"));
            return bytes("{\"title\":\"示例地图\"}");
        });
        var query = new JsonObject();
        query.addProperty("game", "26.4.1");
        query.addProperty("interactive", true);
        var catalog = new ResourceCatalog(network);
        var results = catalog.mapSearch(root.toRealPath(), query);
        assertEquals("示例地图", results.getAsJsonArray("hits").get(0).getAsJsonObject().get("title").getAsString());
        assertEquals("示例地图", new ResourceVersions(network, catalog).pixelmapDetail(root.toRealPath(), query, "example")
            .get("title").getAsString());
        assertEquals(2, fallbackCalls.get());
    }

    @Test
    void reportsTheProviderFailureWhileKeepingTheLastSuccessfulPage(@TempDir Path root) throws Exception {
        var networkCalls = new AtomicInteger();
        var catalog = new ResourceCatalog(new CatalogNetwork((url, timeout, limit, image, key) -> {
            if (networkCalls.incrementAndGet() == 1) {
                assertEquals(CatalogNetwork.SEARCH_TIMEOUT, timeout);
                return bytes("""
                    {"total_hits":1,"hits":[{"project_id":"stable","title":"Cached project","downloads":20}]}
                    """);
            }
            assertEquals(CatalogNetwork.SEARCH_RETRY_TIMEOUT, timeout);
            throw new GameDownloads.HttpError(429);
        }));
        var request = json("""
            {"kind":"mod","source":"modrinth","interactive":true}
            """);
        var first = catalog.search(root, request);
        request.addProperty("force", true);
        var stale = catalog.search(root, request);
        assertEquals(first.get("hits"), stale.get("hits"));
        assertTrue(stale.get("cached").getAsBoolean());
        assertTrue(stale.get("warning").getAsString().contains("HTTP 429"));
        assertFalse(catalog.search(root, json("""
            {"kind":"mod","source":"modrinth","interactive":true}
            """)).has("warning"));
    }

    @Test
    void keepsResourcePagesAndTheirArtworkInTheExistingDiskCache(@TempDir Path root) throws Exception {
        var networkCalls = new AtomicInteger();
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            networkCalls.incrementAndGet();
            if (image) return new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10, 0};
            assertEquals("api.modrinth.com", url.getHost());
            assertTrue(url.getQuery().contains("offset=30"));
            return bytes("""
                {"total_hits":60,"hits":[{"project_id":"abc123","title":"A map tool","downloads":14,
                "icon_url":"https://cdn.modrinth.com/icon.png","featured_gallery":"https://cdn.modrinth.com/gallery.png",
                "gallery":["https://cdn.modrinth.com/gallery.png","http://untrusted.invalid/not.png"]}]}
                """);
        });
        var catalog = new ResourceCatalog(network);
        var request = json(""" 
            {"kind":"mod","page":1,"source":"modrinth","game":"1.20.1","loader":"forge"}
            """);
        var first = catalog.search(root, request);
        var hit = first.getAsJsonArray("hits").get(0).getAsJsonObject();
        assertEquals(1, hit.getAsJsonArray("gallery").size());
        assertEquals(60, first.get("total").getAsInt());
        assertTrue(catalog.search(root, request).get("cached").getAsBoolean());
        var artwork = new ArtworkCache(root);
        var icon = new JsonObject();
        icon.add("url", hit.get("icon_url"));
        String data = artwork.fetch(icon, network).get("data").getAsString();
        assertTrue(data.startsWith("data:image/png;base64,"));
        icon.addProperty("cacheOnly", true);
        assertEquals(data, artwork.fetch(icon, network).get("data").getAsString());
        assertEquals(2, networkCalls.get());
        icon.addProperty("cacheOnly", false);
        icon.addProperty("url", "https://127.0.0.1/private.png");
        assertThrows(IOException.class, () -> artwork.fetch(icon, network));
        assertEquals(2, networkCalls.get());
    }

    @Test
    void downloadsOnlyTheSelectedProjectAndPreservesThePreviousFileAfterAChecksumFailure(@TempDir Path root) throws Exception {
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> bytes("""
            {"project_id":"expected","files":[{"filename":"required.jar","primary":true,"url":"https://cdn.modrinth.com/file.jar",
              "hashes":{"sha1":"356a192b7913b04c54574d18c28d46e6395428ab"}}]}
            """));
        var catalog = new ResourceCatalog(network);
        var versions = new ResourceVersions(network, catalog);
        var networkCalls = new AtomicInteger();
        var download = new ResourceFileDownload(new GameDownloads(url -> {
            networkCalls.incrementAndGet();
            return new ByteArrayInputStream(bytes(networkCalls.get() == 1 ? "corrupt" : "1"));
        }), network, catalog, versions);
        Path destination = Files.writeString(root.resolve("existing.jar"), "old file");
        var request = json("""
            {"kind":"mods","project":"other","source":"modrinth","versionId":"release"}
            """);
        request.addProperty("path", destination.toString());
        assertThrows(IOException.class, () -> download.save(root, request, new MinecraftInstaller.Progress() {}));
        assertEquals(0, networkCalls.get());
        request.addProperty("project", "expected");
        assertThrows(IOException.class, () -> download.save(root, request, new MinecraftInstaller.Progress() {}));
        assertEquals("old file", Files.readString(destination));
        assertEquals("required.jar", download.save(root, request, new MinecraftInstaller.Progress() {}).get("filename").getAsString());
        assertEquals("1", Files.readString(destination));
    }

    @Test
    void stagesBothTheModAndItsRequiredDependencyBeforeChangingTheInstance(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Files.writeString(instance.resolve("kxl.json"), """
            {"id":"test","version":"1.20.1","loader":"fabric","settings":{"isolation":"all"}}
            """);
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            String path = url.getPath();
            if (path.equals("/v2/project/projectA")) return bytes("{\"title\":\"Main\",\"project_type\":\"mod\"}");
            if (path.equals("/v2/project/projectB")) return bytes("{\"title\":\"Required\",\"project_type\":\"mod\"}");
            if (path.equals("/v2/version/releaseA")) return bytes(release("projectA", "releaseA", "a", """
                [{"project_id":"projectB","version_id":"releaseB","dependency_type":"required"}]
                """));
            if (path.equals("/v2/version/releaseB")) return bytes(release("projectB", "releaseB", "b", "[]"));
            throw new IOException("Unexpected fixture request");
        });
        var corrupted = new java.util.concurrent.atomic.AtomicBoolean(true);
        var installer = new ProjectInstaller(new GameDownloads(url -> new ByteArrayInputStream(bytes(
            corrupted.get() && url.getPath().endsWith("/a.jar") ? "corrupt" : "1"))), network, new ResourceCatalog(network));
        var request = json("{\"id\":\"test\",\"source\":\"modrinth\",\"kind\":\"mods\",\"project\":\"projectA\",\"versionId\":\"releaseA\"}");
        assertEquals(1, installer.requirements(root, root, request).getAsJsonArray("dependencies").size());
        assertThrows(IOException.class, () -> installer.install(root, root, request, new MinecraftInstaller.Progress() {}));
        assertFalse(Files.exists(instance.resolve("mods/b.jar")));
        assertFalse(Files.exists(instance.resolve("installed-projects.json")));
        corrupted.set(false);
        assertEquals(2, installer.install(root, root, request, new MinecraftInstaller.Progress() {}).get("files").getAsInt());
        var skipped = new java.util.ArrayList<Integer>();
        assertEquals(0, installer.install(root, root, request, new MinecraftInstaller.Progress() {
            @Override public void update(String stage, int done, int total) {
                if (stage.startsWith("已安装，跳过")) skipped.add(done);
            }
        }).get("files").getAsInt());
        assertEquals(java.util.List.of(1000, 2000), skipped);
        assertEquals("1", Files.readString(instance.resolve("mods/b.jar")));
    }

    private static String release(String project, String release, String file, String dependencies) {
        return """
            {"id":"%s","project_id":"%s","loaders":["fabric"],"game_versions":["1.20.1"],"dependencies":%s,
             "files":[{"filename":"%s.jar","url":"https://cdn.modrinth.com/%s.jar","hashes":{"sha1":"356a192b7913b04c54574d18c28d46e6395428ab"}}]}
            """.formatted(release, project, dependencies, file, file);
    }

    @Test
    void installsSelectedModBeforeItsPinnedDependency(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Files.writeString(instance.resolve("kxl.json"),
            "{\"id\":\"test\",\"version\":\"1.20.1\",\"loader\":\"fabric\",\"settings\":{\"isolation\":\"all\"}}");
        var calls = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var downloads = new java.util.ArrayList<String>();
        var batchQuery = new java.util.concurrent.atomic.AtomicReference<String>();
        String main = release("iris", "irisVersion", "iris", """
            [{"project_id":"sodium","version_id":"pinned","dependency_type":"required"},
             {"project_id":"optional","dependency_type":"optional"}]
            """);
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            calls.add(url.getPath());
            return switch (url.getPath()) {
                case "/v2/project/iris/version" -> bytes("[" + main + "," + release("iris", "noDeps", "irisNew", "[]") + "]");
                case "/v2/version/pinned" -> bytes(release("sodium", "pinned", "sodium", "[]"));
                case "/v2/projects" -> {
                    batchQuery.set(url.getQuery());
                    yield bytes("[{\"id\":\"sodium\",\"title\":\"Sodium\",\"project_type\":\"mod\"}]");
                }
                default -> throw new AssertionError(url);
            };
        });
        var catalog = new ResourceCatalog(network);
        var versions = new ResourceVersions(network, catalog);
        var installer = new ProjectInstaller(new GameDownloads(url -> {
            downloads.add(url.getPath());
            return new ByteArrayInputStream(bytes("1"));
        }), network, catalog);
        var list = versions.list(root, json("""
            {"id":"test","kind":"mods","project":"iris","paged":true,"withDependencies":true}
            """)).getAsJsonObject().getAsJsonArray("versions");
        assertEquals(2, list.size());
        assertEquals(java.util.List.of("/v2/project/iris/version", "/v2/projects"), calls, list::toString);
        assertEquals("ids=[\"sodium\"]", batchQuery.get());
        var initialDependency = list.get(0).getAsJsonObject().getAsJsonArray("requiredDependencies").get(0).getAsJsonObject();
        assertEquals("Sodium", initialDependency.get("name").getAsString());
        assertFalse(initialDependency.has("installed"));
        assertTrue(list.get(1).getAsJsonObject().getAsJsonArray("requiredDependencies").isEmpty());
        var request = json("""
            {"id":"test","source":"modrinth","kind":"mods","project":"iris","versionId":"irisVersion","manualDependencies":true}
            """);
        assertEquals(1, installer.install(root, root, request, new MinecraftInstaller.Progress() {}).get("files").getAsInt());
        assertEquals(java.util.List.of("/iris.jar"), downloads);
        assertEquals(2, calls.size());
        assertTrue(Files.isRegularFile(instance.resolve("mods/iris.jar")));
        assertFalse(Files.exists(instance.resolve("mods/sodium.jar")));
        var dependency = installer.requirements(root, root, request).getAsJsonArray("dependencies").get(0).getAsJsonObject();
        assertFalse(dependency.get("installed").getAsBoolean());
        assertEquals("pinned", dependency.get("versionId").getAsString());
        assertEquals(3, calls.size());
        var pinned = versions.list(root,
            json("{\"id\":\"test\",\"project\":\"sodium\",\"exactVersion\":\"pinned\",\"paged\":true}"));
        assertEquals("pinned", pinned.getAsJsonObject().getAsJsonArray("versions").get(0).getAsJsonObject().get("id").getAsString());
        var explicit = request.deepCopy();
        explicit.addProperty("project", "sodium");
        explicit.addProperty("versionId", "pinned");
        installer.install(root, root, explicit, new MinecraftInstaller.Progress() {});
        assertTrue(installer.requirements(root, root, request).getAsJsonArray("dependencies").get(0)
            .getAsJsonObject().get("installed").getAsBoolean());
        installer.install(root, root, request, new MinecraftInstaller.Progress() {});
        assertEquals(java.util.List.of("/iris.jar", "/sodium.jar"), downloads);
        assertEquals(3, calls.size());
    }

    @Test
    void importsASevenZipWorldWithChinesePaths(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Files.writeString(instance.resolve("kxl.json"), "{\"id\":\"test\",\"settings\":{\"isolation\":\"all\"}}");
        Path archive = root.resolve("fixture.7z");
        try (var output = new org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(archive.toFile())) {
            for (String filename : java.util.List.of("赛希镇/region/r.0.0.mca", "赛希镇/level.dat")) {
                var entry = new org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry();
                entry.setName(filename);
                output.putArchiveEntry(entry);
                output.write(bytes(filename));
                output.closeArchiveEntry();
            }
        }
        var request = json("{\"id\":\"test\",\"source\":\"file\",\"name\":\"赛希镇\"}");
        request.addProperty("path", archive.toString());
        new WorldInstaller(null, null).install(root, root, request, new MinecraftInstaller.Progress() {});
        assertEquals("赛希镇/level.dat", Files.readString(instance.resolve("saves/赛希镇/level.dat")));
        assertTrue(Files.isRegularFile(instance.resolve("saves/赛希镇/region/r.0.0.mca")));
    }

    @Test
    void importsNestedZipWorldsWithoutReplacingAnExistingWorld(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Path existing = Files.createDirectories(instance.resolve("saves/地图")).resolve("level.dat");
        Files.writeString(existing, "existing");
        Files.writeString(instance.resolve("kxl.json"), "{\"id\":\"test\",\"settings\":{\"isolation\":\"all\"}}");
        Path archive = root.resolve("fixture.zip");
        var request = json("{\"id\":\"test\",\"source\":\"file\",\"name\":\"地图\"}");
        request.addProperty("path", archive.toString());
        var installer = new WorldInstaller(null, null);
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("outer/World/level.dat"));
            zip.write(bytes("new world"));
            zip.closeEntry();
        }
        var installed = installer.install(root, root, request, new MinecraftInstaller.Progress() {});
        assertEquals("地图 (2)", installed.getAsJsonArray("worlds").get(0).getAsString());
        assertEquals("existing", Files.readString(existing));
        assertEquals("new world", Files.readString(instance.resolve("saves/地图 (2)/level.dat")));
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("../outside/level.dat"));
            zip.write(bytes("not a safe entry"));
            zip.closeEntry();
        }
        assertThrows(IOException.class, () -> installer.install(root, root, request, new MinecraftInstaller.Progress() {}));
        assertFalse(Files.exists(root.resolve("outside")));
        assertFalse(Files.exists(instance.resolve("saves/地图 (3)")));
    }

    @Test
    void keepsTheOfficialOptiFineForgeCompatibilityAndExcludesOtherGameVersions() {
        var list = OptiFineInstall.parse("""
            <tr><td class='colMirror'><a href="adloadx?f=OptiFine_1.20.1_HD_U_I6.jar">Mirror</a></td>
            <td class='colForge'>Forge 47.2.18</td></tr>
            <tr><td class='colMirror'><a href="adloadx?f=preview_OptiFine_1.20.1_HD_U_I7_pre1.jar">Mirror</a></td>
            <td class='colForge'>Forge N/A</td></tr>
            <tr><td class='colMirror'><a href="adloadx?f=OptiFine_1.20_HD_U_I1.jar">Mirror</a></td></tr>
            """, "1.20.1");
        assertEquals(2, list.size());
        assertEquals("47.2.18", list.get(0).getAsJsonObject().get("forge").getAsString());
        assertEquals("HD_U_I7_pre1", list.get(1).getAsJsonObject().get("value").getAsString());
    }

    @Test
    void excludesCurseForgeResourcePacksWithoutDirectDownloadLinks(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Files.writeString(instance.resolve("kxl.json"),
            "{\"id\":\"test\",\"version\":\"1.20.1\",\"loader\":\"fabric\",\"settings\":{\"isolation\":\"all\"}}");
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            String path = url.getPath();
            if (path.endsWith("/mods/search")) {
                return bytes("""
                    {"data":[
                      {"id":226375,"name":"Xray Ultimate","slug":"xray-ultimate","summary":"closed","downloadCount":1000,
                       "allowModDistribution":false,"latestFiles":[{"id":555001,"downloadUrl":null}]},
                      {"id":226376,"name":"No Link Pack","slug":"no-link","summary":"missing url","downloadCount":900,
                       "allowModDistribution":true,"latestFiles":[{"id":555002,"downloadUrl":null}]},
                      {"id":226377,"name":"Open Pack","slug":"open-pack","summary":"ok","downloadCount":800,
                       "allowModDistribution":true,"latestFiles":[{"id":555003,"downloadUrl":"https://edge.forgecdn.net/open.zip"}]}
                    ],"pagination":{"totalCount":3}}
                    """);
            }
            if (path.endsWith("/mods/226375/files")) {
                return bytes("""
                    {"data":[
                      {"id":555001,"modId":226375,"displayName":"Xray_Ultimate_1.21_v5.2.2.zip",
                       "fileName":"Xray_Ultimate_1.21_v5.2.2.zip","fileDate":"2025-01-11T00:00:00Z","releaseType":1,
                       "downloadUrl":null,"hashes":[{"algo":1,"value":"356a192b7913b04c54574d18c28d46e6395428ab"}],
                       "gameVersions":["1.20.1","1.21"],"dependencies":[]},
                      {"id":555009,"modId":226375,"displayName":"Xray_Open.zip",
                       "fileName":"Xray_Open.zip","fileDate":"2025-01-10T00:00:00Z","releaseType":1,
                       "downloadUrl":"https://edge.forgecdn.net/files/555/9/Xray_Open.zip",
                       "hashes":[{"algo":1,"value":"356a192b7913b04c54574d18c28d46e6395428ab"}],
                       "gameVersions":["1.20.1"],"dependencies":[]}
                    ],"pagination":{"totalCount":2}}
                    """);
            }
            if (path.endsWith("/mods/226375/files/555001")) {
                return bytes("""
                    {"data":{"id":555001,"modId":226375,"displayName":"Xray_Ultimate_1.21_v5.2.2.zip",
                    "fileName":"Xray_Ultimate_1.21_v5.2.2.zip","fileDate":"2025-01-11T00:00:00Z","releaseType":1,
                    "downloadUrl":null,"hashes":[{"algo":1,"value":"356a192b7913b04c54574d18c28d46e6395428ab"}],
                    "gameVersions":["1.20.1","1.21"],"dependencies":[]}}
                    """);
            }
            throw new IOException("Unexpected fixture request: " + url);
        });
        var catalog = new ResourceCatalog(network);
        var search = catalog.search(root, json("""
            {"kind":"resourcepack","source":"curseforge","page":0}
            """)).getAsJsonArray("hits");
        assertEquals(1, search.size());
        assertEquals(226377, search.get(0).getAsJsonObject().get("project_id").getAsInt());

        var versions = new ResourceVersions(network, catalog);
        var list = versions.list(root, json("""
            {"id":"test","source":"curseforge","kind":"resourcepacks","project":"226375","paged":true}
            """)).getAsJsonObject().getAsJsonArray("versions");
        assertEquals(1, list.size());
        assertEquals("555009", list.get(0).getAsJsonObject().get("id").getAsString());

        var installer = new ProjectInstaller(new GameDownloads(url -> new ByteArrayInputStream(new byte[0])), network, catalog);
        var req = installer.requirements(root, root, json("""
            {"id":"test","source":"curseforge","kind":"resourcepacks","project":"226375","versionId":"555001"}
            """));
        assertTrue(req.get("webOnly").getAsBoolean());
        assertTrue(req.getAsJsonArray("dependencies").isEmpty());
        assertFalse(req.getAsJsonArray("notes").isEmpty());
    }

    @Test
    void reportsIncompatibleResourcePackDependencyWithoutBlockingInstallation(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Files.writeString(instance.resolve("kxl.json"),
            "{\"id\":\"test\",\"version\":\"26.3\",\"loader\":\"forge\",\"settings\":{\"isolation\":\"all\"}}");
        var dependencyRequests = new AtomicInteger();
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            String path = url.getPath();
            if (path.endsWith("/mods/860903/files/8430312")) {
                return bytes("""
                    {"data":{"id":8430312,"modId":860903,"displayName":"waystones_26.2.zip",
                    "fileName":"waystones_26.2.zip","fileDate":"2026-07-14T11:31:45Z","releaseType":1,
                    "downloadUrl":"https://edge.forgecdn.net/files/8430/312/waystones_26.2.zip",
                    "hashes":[{"algo":1,"value":"356a192b7913b04c54574d18c28d46e6395428ab"}],
                    "gameVersions":["26.2","26.3"],"dependencies":[{"modId":245755,"relationType":3}]}}
                    """);
            }
            if (path.endsWith("/mods/245755")) {
                return bytes("""
                    {"data":{"id":245755,"classId":6,"name":"Waystones",
                    "links":{"websiteUrl":"https://www.curseforge.com/minecraft/mc-mods/waystones"}}}
                    """);
            }
            if (path.endsWith("/mods/245755/files")) {
                if (dependencyRequests.incrementAndGet() > 1) throw new IOException("前置服务暂时不可用");
                return bytes("{\"data\":[],\"pagination\":{\"totalCount\":0}}");
            }
            throw new IOException("Unexpected fixture request: " + url);
        });
        var catalog = new ResourceCatalog(network);
        var installer = new ProjectInstaller(new GameDownloads(url -> new ByteArrayInputStream(bytes("1"))), network, catalog);
        var request = json("""
            {"id":"test","source":"curseforge","kind":"resourcepacks","project":"860903","versionId":"8430312","manualDependencies":true}
            """);
        var req = installer.requirements(root, root, request);
        var dep = req.getAsJsonArray("dependencies").get(0).getAsJsonObject();
        assertEquals("Waystones", dep.get("name").getAsString());
        assertEquals("mods", dep.get("kind").getAsString());
        assertFalse(dep.get("installed").getAsBoolean());
        assertTrue(dep.get("unavailable").getAsBoolean());
        assertTrue(dep.get("unavailableReason").getAsString().contains("Forge"));
        assertFalse(req.getAsJsonArray("notes").isEmpty());

        var installed = installer.install(root, root, request, new MinecraftInstaller.Progress() {});
        assertEquals(1, dependencyRequests.get());
        assertEquals(1, installed.get("files").getAsInt());
        assertTrue(Files.isRegularFile(instance.resolve("resourcepacks/waystones_26.2.zip")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".disabled"})
    void replacesOldModJarDuringUpdateWithoutLeavingABackup(String suffix, @TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Path mods = Files.createDirectories(instance.resolve("mods"));
        Files.writeString(instance.resolve("kxl.json"),
            "{\"id\":\"test\",\"version\":\"1.21.1\",\"loader\":\"fabric\",\"settings\":{\"isolation\":\"all\"}}");
        Path oldJar = Files.writeString(mods.resolve("demo-1.0.jar" + suffix), "old-mod");
        assertTrue(oldJar.toFile().setReadOnly());
        String oldSha = ResourceHashes.read(oldJar).sha1();
        String newSha = "356a192b7913b04c54574d18c28d46e6395428ab"; // sha1("1")
        var network = new CatalogNetwork((url, timeout, limit, image, key) -> {
            String path = url.getPath();
            if (path.endsWith("/version_files")) {
                return bytes("{\"" + oldSha + "\":{\"id\":\"v1\",\"project_id\":\"demo\",\"version_number\":\"1.0\","
                    + "\"date_published\":\"2026-01-01T00:00:00Z\",\"game_versions\":[\"1.21.1\"],\"loaders\":[\"fabric\"],"
                    + "\"files\":[{\"filename\":\"demo-1.0.jar\",\"primary\":true,\"url\":\"https://cdn.modrinth.com/demo-1.0.jar\","
                    + "\"hashes\":{\"sha1\":\"" + oldSha + "\"}}]}}");
            }
            if (path.endsWith("/version_files/update")) {
                return bytes("{\"" + oldSha + "\":{\"id\":\"v2\",\"project_id\":\"demo\",\"version_number\":\"2.0\","
                    + "\"date_published\":\"2026-06-01T00:00:00Z\",\"game_versions\":[\"1.21.1\"],\"loaders\":[\"fabric\"],"
                    + "\"files\":[{\"filename\":\"demo-2.0.jar\",\"primary\":true,\"url\":\"https://cdn.modrinth.com/demo-2.0.jar\","
                    + "\"hashes\":{\"sha1\":\"" + newSha + "\"}}]}}");
            }
            if (path.equals("/v2/version/v2")) {
                return bytes("{\"id\":\"v2\",\"project_id\":\"demo\",\"version_number\":\"2.0\",\"dependencies\":[],"
                    + "\"date_published\":\"2026-06-01T00:00:00Z\",\"game_versions\":[\"1.21.1\"],\"loaders\":[\"fabric\"],"
                    + "\"files\":[{\"filename\":\"demo-2.0.jar\",\"primary\":true,\"url\":\"https://cdn.modrinth.com/demo-2.0.jar\","
                    + "\"hashes\":{\"sha1\":\"" + newSha + "\"}}]}");
            }
            if (path.equals("/v2/project/demo")) {
                return bytes("{\"id\":\"demo\",\"title\":\"Demo\",\"project_type\":\"mod\"}");
            }
            if (path.endsWith("/fingerprints/432")) {
                return bytes("{\"data\":{\"exactMatches\":[]}}");
            }
            throw new IOException("Unexpected fixture request: " + url);
        });
        var catalog = new ResourceCatalog(network);
        var installer = new ProjectInstaller(new GameDownloads(url -> new ByteArrayInputStream(bytes("1"))), network, catalog);
        var updates = new ModUpdates(network, catalog, installer);
        var result = updates.apply(root, root, json("{\"id\":\"test\"}"), new MinecraftInstaller.Progress() {});
        assertEquals(1, result.get("updated").getAsInt());
        assertTrue(Files.isRegularFile(mods.resolve("demo-2.0.jar" + suffix)));
        if (!suffix.isEmpty()) assertFalse(Files.exists(mods.resolve("demo-2.0.jar")));
        assertFalse(Files.exists(mods.resolve("demo-1.0.jar")));
        assertFalse(Files.exists(mods.resolve("demo-1.0.jar.disabled")));
        assertFalse(Files.exists(instance.resolve("mod-backups")));
        try (var files = Files.list(mods)) {
            assertEquals(1, files.count());
        }
        assertFalse(result.has("backup"));
    }

    @Test
    void deletesInstanceDirectoryPermanentlyIncludingReadOnlyFiles(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path dir = Files.createDirectories(root.resolve("instances/remove-me/nested"));
        Path readonly = Files.writeString(dir.resolve("locked.txt"), "hello");
        readonly.toFile().setReadOnly();
        GameFiles.deletePermanently(root.resolve("instances/remove-me"));
        assertFalse(Files.exists(root.resolve("instances/remove-me")));
    }

    @Test
    void permanentlyDeletesSelectedResourceFileAndDirectory(@TempDir Path temporary) throws Exception {
        Path root = temporary.toRealPath();
        Path instance = Files.createDirectories(root.resolve("instances/test"));
        Files.writeString(instance.resolve("kxl.json"),
            "{\"id\":\"test\",\"version\":\"1.20.1\",\"loader\":\"forge\",\"settings\":{\"isolation\":\"all\"}}");
        Path folder = Files.createDirectories(instance.resolve("resourcepacks/folder-pack"));
        Files.writeString(folder.resolve("pack.mcmeta"), "{}");
        Path zip = Files.writeString(folder.resolveSibling("delete.zip"), "test pack");
        Path keep = Files.writeString(folder.resolveSibling("keep.zip"), "another pack");
        var result = new LocalResources().remove(root, root, json("""
            {"id":"test","kind":"resourcepacks","names":["delete.zip","folder-pack"]}
            """));
        assertEquals(2, result.getAsJsonArray("deleted").size());
        assertTrue(result.getAsJsonArray("failed").isEmpty());
        assertFalse(Files.exists(zip));
        assertFalse(Files.exists(folder));
        assertTrue(Files.isRegularFile(keep));
    }

    private static JsonObject json(String text) { return JsonFiles.JSON.fromJson(text, JsonObject.class); }
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
}
