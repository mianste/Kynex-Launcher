package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class OptiFineIndexTest {
    private static final String BMCL_VERSION_LIST = """
        [
          {"mcversion":"1.20.1","type":"HD_U","patch":"I6","filename":"OptiFine_1.20.1_HD_U_I6.jar","forge":"Forge 47.2.18"},
          {"mcversion":"1.21.4","type":"HD_U","patch":"J3","filename":"OptiFine_1.21.4_HD_U_J3.jar","forge":"Forge N/A"},
          {"type":"HD_U","patch":"G8","filename":"OptiFine_1.16.5_HD_U_G8.jar","forge":"36.2.39"}
        ]
        """;

    private static final String OFFICIAL_HTML = """
        <table class="downloadTable">
          <tr><td class='colMirror'><a href="adloadx?f=OptiFine_1.20.1_HD_U_I6.jar">Mirror</a></td>
          <td class='colForge'>Forge 47.2.18</td></tr>
          <tr><td class='colMirror'><a href="adloadx?f=preview_OptiFine_1.21.4_HD_U_J4_pre1.jar">Mirror</a></td>
          <td class='colForge'>Forge N/A</td></tr>
        </table>
        """;

    @Test
    void parsesBmclapiVersionListForAllGameVersions() {
        JsonArray list = JsonFiles.JSON.fromJson(BMCL_VERSION_LIST, JsonArray.class);
        JsonObject index = OptiFineInstall.parseVersionList(list);
        assertEquals(3, index.size());
        assertEquals("HD_U_I6", index.getAsJsonArray("1.20.1").get(0).getAsJsonObject().get("value").getAsString());
        assertEquals("47.2.18", index.getAsJsonArray("1.20.1").get(0).getAsJsonObject().get("forge").getAsString());
        assertFalse(index.getAsJsonArray("1.21.4").get(0).getAsJsonObject().has("forge"));
        assertEquals("36.2.39", index.getAsJsonArray("1.16.5").get(0).getAsJsonObject().get("forge").getAsString());
    }

    @Test
    void startupWarmPrefersMirrorAndServesBothSupportedAndUnsupportedVersionsWithoutExtraNetworkCalls(@TempDir Path root) throws Exception {
        List<String> requested = new CopyOnWriteArrayList<>();
        var downloads = new GameDownloads(uri -> {
            requested.add(uri.toString());
            if (uri.toString().endsWith("/optifine/versionlist")) {
                return new ByteArrayInputStream(BMCL_VERSION_LIST.getBytes(StandardCharsets.UTF_8));
            }
            throw new IOException("unexpected request: " + uri);
        });
        var optiFine = new OptiFineInstall(downloads);
        optiFine.warm(root, true);

        assertEquals(1, requested.size());
        assertTrue(requested.get(0).contains("bmclapi2.bangbang93.com/optifine/versionlist"));
        assertTrue(Files.isRegularFile(root.resolve("cache/optifine/index.json")));

        JsonArray known = optiFine.versions(root, "1.20.1", true, false);
        JsonArray unsupported = optiFine.versions(root, "1.21.5", true, false);
        assertEquals(1, known.size());
        assertEquals("HD_U_I6", known.get(0).getAsJsonObject().get("value").getAsString());
        assertEquals(0, unsupported.size());
        assertEquals(1, requested.size());

        // A fresh instance reuses the disk index without hitting the network again.
        var reloaded = new OptiFineInstall(new GameDownloads(uri -> {
            throw new IOException("disk cache should avoid network");
        }));
        assertEquals(1, reloaded.versions(root, "1.21.4", true, false).size());
        assertEquals(0, reloaded.versions(root, "1.21.5", true, false).size());
    }

    @Test
    void fallsBackToOfficialDownloadsWhenMirrorFails(@TempDir Path root) throws Exception {
        List<String> requested = new CopyOnWriteArrayList<>();
        var downloads = new GameDownloads(uri -> {
            requested.add(uri.toString());
            if (uri.getHost().contains("bmclapi2")) throw new IOException("mirror down");
            return new ByteArrayInputStream(OFFICIAL_HTML.getBytes(StandardCharsets.UTF_8));
        });
        var optiFine = new OptiFineInstall(downloads);
        JsonArray list = optiFine.versions(root, "1.21.4", true, false);
        assertEquals(1, list.size());
        assertEquals("HD_U_J4_pre1", list.get(0).getAsJsonObject().get("value").getAsString());
        assertEquals(2, requested.size());
    }

    @Test
    void desktopStorageReflectsChangesImmediatelyAndFlushesOnClose(@TempDir Path root) throws Exception {
        try (var storage = new DesktopStorage(root, null, 250)) {
            storage.change("set", "theme", "dark");
            assertTrue(storage.read().contains("\"theme\":\"dark\""));
        }
        Path file = root.resolve("web-preferences.json");
        assertTrue(Files.isRegularFile(file));
        JsonObject saved = JsonFiles.read(file).getAsJsonObject();
        assertEquals("dark", saved.get("theme").getAsString());
    }
}
