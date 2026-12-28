package com.keke.kynex.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.keke.kynex.core.GameDownloads.check;
import static com.keke.kynex.core.JsonFiles.required;
import static com.keke.kynex.core.JsonFiles.text;
import static com.keke.kynex.core.LaunchManifest.array;
import static com.keke.kynex.core.LaunchManifest.is;
import static com.keke.kynex.core.LaunchManifest.object;

final class ProjectInstaller {
    private static final String MODRINTH = "https://api.modrinth.com/v2";
    private static final Set<String> INSTALLABLE = Set.of("mods", "resourcepacks", "shaderpacks", "datapacks");
    private static final Map<String, String> MR_TYPES = Map.of("mod", "mods", "resourcepack", "resourcepacks",
        "shader", "shaderpacks", "datapack", "datapacks");
    private static final Map<String, String> CF_TYPES = Map.of("6", "mods", "12", "resourcepacks", "6552", "shaderpacks", "6945", "datapacks");
    private static final Map<String, String> CF_LOADERS = Map.of("forge", "1", "fabric", "4", "quilt", "5", "neoforge", "6");
    private final GameDownloads downloads;
    private final CatalogNetwork network;
    private final ResourceCatalog catalog;
    record Wanted(String project, String version, String kind) {}
    private record Release(String project, String version, String kind, String name, String icon, String filename, String url,
                           String hash, long size, List<Wanted> required) {}
    private record Target(Path directory, Path lock, Path workRoot) {}
    @FunctionalInterface
    private interface Targets { Target forKind(String kind) throws IOException; }
    private record Change(Path from, Path to) {}
    private record Environment(String game, String loader) {}
    // Modrinth returns canonical project IDs even when the URL uses a slug.
    private record Component(String project, String label, Set<String> modIds) {}
    private static final Map<String, Component> COMPONENTS = Map.of(
        "fabric", new Component("P7dR8mSH", "Fabric API", Set.of("fabric-api", "fabric")),
        "quilt", new Component("qvIfYCYJ", "QFAPI / QSL", Set.of("qsl", "quilted_fabric_api")));
    private record Dependency(String project, String version, String kind, String name, boolean pinned,
                              boolean installed, boolean unavailable, String unavailableReason, String pageUrl) {}

    ProjectInstaller(GameDownloads downloads, CatalogNetwork network, ResourceCatalog catalog) {
        this.downloads = downloads;
        this.network = network;
        this.catalog = catalog;
    }

    ProjectInstaller(GameDownloads downloads, CatalogNetwork network) {
        this(downloads, network, new ResourceCatalog(network));
    }

    JsonObject ensureLoaderComponents(Path root, Path dataRoot, Path instance, JsonObject config,
                                      MinecraftInstaller.Progress progress, MinecraftInstaller.Publication finish)
        throws IOException, InterruptedException {
        String loader = text(config, "loader", "vanilla");
        Component component = COMPONENTS.get(loader);
        var result = new JsonObject();
        result.addProperty("installed", false);
        if (component == null || is(config.get("modpack"), true) || config.has("agentTaskId")) {
            result.addProperty("required", false);
            finish.write();
            return result;
        }
        check(progress::stopped);
        String game = required(config, "version");
        result.addProperty("label", component.label());
        Path running = InstalledGameLauncher.gameDirectory(root, dataRoot, instance, config);
        if (!running.equals(instance)) Files.createDirectories(GameDirectories.folder(running.toString()));
        Path mods = GameFiles.target(running, "mods");
        if (LocalResources.hasMod(mods, component.modIds())) {
            result.addProperty("present", true);
            finish.write();
            return result;
        }
        progress.update("检查 " + component.label(), 0, 1, "Minecraft " + game);
        var request = new JsonObject();
        request.addProperty("project", component.project());
        request.addProperty("kind", "mods");
        request.addProperty("name", component.label());
        List<Release> releases;
        try {
            releases = plan(new Environment(game, loader), request, progress);
        } catch (EmptyVersions unavailable) {
            // Snapshots and some Quilt versions have a loader but no matching API.
            if (!component.project().equals(unavailable.project)) throw unavailable;
            result.addProperty("required", false);
            result.addProperty("notice", "Minecraft " + game + " 暂无匹配的 " + component.label() + "，已跳过。");
            finish.write();
            return result;
        } catch (IOException unavailable) {
            check(progress::stopped);
            throw new IOException("无法获取 " + component.label() + " 的兼容版本：" + unavailable.getMessage(), unavailable);
        }
        result.addProperty("required", true);
        progress.update("安装 " + component.label(), 0, releases.size());
        // Keep temporary files outside the instance being renamed. Shared mods
        // stay on their own volume and roll back if publishing the instance fails.
        var target = new Target(Files.createDirectories(mods), GameFiles.target(instance, "installed-projects.json"),
            running.equals(instance) ? instance.getParent() : mods);
        var installed = installReleases(request, progress, null, releases, kind -> {
            if (!kind.equals("mods")) throw new IOException("加载器前置包含非模组资源");
            return target;
        }, finish);
        result.addProperty("installed", is(installed.get("modsChanged"), true));
        result.addProperty("present", true);
        return result;
    }

    JsonObject curseDependencies(Path root, Path dataRoot, JsonObject request) throws IOException, InterruptedException {
        var query = request.deepCopy();
        query.addProperty("source", "curseforge");
        if (!query.has("kind")) query.addProperty("kind", "mods");
        var rows = new JsonArray();
        for (var raw : array(requirements(root, dataRoot, query).get("dependencies"))) {
            var row = object(raw);
            String id = field(row, "project_id");
            String artwork = "";
            try {
                var logo = object(object(object(catalog.curseforge("/mods/" + identifier(id, true), Map.of(), request)).get("data")).get("logo"));
                artwork = text(logo, "thumbnailUrl", text(logo, "url", ""));
            } catch (IOException ignored) { /* Metadata may be missing for an otherwise known dependency. */ }
            rows.add(WorkshopPlans.json("project_id", Long.parseLong(id), "name", text(row, "name", "未命名前置"),
                "icon_url", artwork, "installed", is(row.get("installed"), true)));
        }
        return WorkshopPlans.json("dependencies", rows);
    }

    private static class UnavailableReleaseException extends IOException {
        final String project;
        final String kind;
        final String name;
        final String pageUrl;
        final String reason;

        UnavailableReleaseException(String project, String kind, String name, String pageUrl, String reason) {
            super(reason);
            this.project = project;
            this.kind = kind;
            this.name = name;
            this.pageUrl = pageUrl == null ? "" : pageUrl;
            this.reason = reason;
        }
    }

    private static final class WebOnlyReleaseException extends UnavailableReleaseException {
        WebOnlyReleaseException(String project, String kind, String name, String pageUrl, String reason) {
            super(project, kind, name, pageUrl, reason);
        }
    }

    private static final class EmptyVersions extends UnavailableReleaseException {
        EmptyVersions(String project, String kind, String name, String pageUrl, String reason) {
            super(project, kind, name, pageUrl, reason);
        }
    }

    JsonObject requirements(Path root, Path dataRoot, JsonObject request) throws IOException, InterruptedException {
        String kind = required(request, "kind");
        var notes = new JsonArray();
        var dependencies = new JsonArray();
        boolean webOnly = false;
        if (kind.equals("modpacks")) notes.add("整合包按自身清单安装游戏、加载器与资源。");
        else if (kind.equals("worlds")) notes.add("地图会作为新存档导入，已有存档会保留。");
        else {
            boolean cf = "curseforge".equals(text(request, "source", ""));
            Environment env = environment(root, request);
            Release selected;
            try {
                selected = resolve(request, wanted(request, cf), env, true);
            } catch (WebOnlyReleaseException restricted) {
                selected = null;
                webOnly = true;
                notes.add("作者未向启动器开放此文件的第三方下载，请前往原下载页手动获取。");
            }
            if (selected != null) {
                boolean hasUnavailable = false;
                for (Dependency state : directDependencies(root, dataRoot, request, selected, env, cf)) {
                    var row = new JsonObject();
                    row.addProperty("project_id", state.project());
                    if (state.pinned() && !state.version().isEmpty()) row.addProperty("versionId", state.version());
                    if (!state.kind().isEmpty()) row.addProperty("kind", state.kind());
                    row.addProperty("name", state.name());
                    row.addProperty("source", cf ? "curseforge" : "modrinth");
                    row.addProperty("installed", state.installed());
                    if (state.unavailable()) {
                        hasUnavailable = true;
                        row.addProperty("unavailable", true);
                        if (!state.unavailableReason().isEmpty()) row.addProperty("unavailableReason", state.unavailableReason());
                        if (!state.pageUrl().isEmpty()) row.addProperty("pageUrl", state.pageUrl());
                    }
                    dependencies.add(row);
                }
                if (kind.equals("shaderpacks")) notes.add("请在游戏的视频设置中启用光影。需要与实例兼容的 Iris、Oculus 或 OptiFine。");
                if (hasUnavailable && visualPack(kind)) {
                    notes.add("部分声明的前置暂无适配当前实例的版本；" + (kind.equals("shaderpacks") ? "光影" : "材质包")
                        + "仍可直接安装，缺少对应前置时相关内容可能不生效。");
                }
                if (dependencies.isEmpty() && List.of("resourcepacks", "datapacks").contains(kind)) notes.add("此版本未声明必需前置。");
            }
        }
        var result = new JsonObject();
        result.add("notes", notes);
        result.add("dependencies", dependencies);
        if (webOnly) result.addProperty("webOnly", true);
        return result;
    }

    JsonObject install(Path root, Path dataRoot, JsonObject request, MinecraftInstaller.Progress progress)
        throws IOException, InterruptedException {
        return install(root, dataRoot, request, progress, null);
    }

    JsonObject install(Path root, Path dataRoot, JsonObject request, MinecraftInstaller.Progress progress,
                       JsonObject modUpdateRecords) throws IOException, InterruptedException {
        boolean cf = "curseforge".equals(text(request, "source", ""));
        List<Release> releases;
        if (is(request.get("manualDependencies"), true)) {
            check(progress::stopped);
            Environment env = environment(root, request);
            releases = List.of(resolve(request, wanted(request, cf), env, true));
        } else {
            releases = plan(environment(root, request), request, progress);
        }
        return installReleases(request, progress, modUpdateRecords, releases,
            kind -> target(root, dataRoot, request, kind, true), () -> {});
    }

    private JsonObject installReleases(JsonObject request, MinecraftInstaller.Progress progress, JsonObject modUpdateRecords,
                                       List<Release> releases, Targets targets, MinecraftInstaller.Publication finish)
        throws IOException, InterruptedException {
        boolean cf = "curseforge".equals(text(request, "source", ""));
        var work = new LinkedHashMap<Path, Path>();
        var records = new LinkedHashMap<Path, JsonObject>();
        var original = new HashMap<Path, byte[]>();
        var changes = new ArrayList<Change>();
        var destinations = new HashSet<Path>();
        Path modUpdateLock = modUpdateRecords == null ? null
            : targets.forKind("mods").lock();
        int count = 0;
        int processed = 0;
        boolean mods = false;
        try {
            for (Release item : releases.reversed()) {
                check(progress::stopped);
                var target = targets.forKind(item.kind());
                boolean updatingMod = modUpdateRecords != null && item == releases.getFirst();
                if (!updatingMod && (installed(target, item, cf, progress::stopped)
                        || matchingMod(target.directory(), item, progress::stopped))) {
                    progress.update("已安装，跳过：" + item.filename(), ++processed * 1000, releases.size() * 1000);
                    continue;
                }
                Path staged = work.get(target.directory());
                if (staged == null) {
                    staged = Files.createTempDirectory(target.workRoot(), ".kxl-project-");
                    work.put(target.directory(), staged);
                }
                JsonObject record = records.get(target.lock());
                if (record == null) {
                    record = readLock(target.lock());
                    records.put(target.lock(), record);
                    if (Files.isRegularFile(target.lock())) original.put(target.lock(), Files.readAllBytes(target.lock()));
                    if (target.lock().equals(modUpdateLock)) {
                        for (var entry : modUpdateRecords.entrySet()) record.add(entry.getKey(), entry.getValue());
                    }
                }
                String key = key(item, cf);
                var previous = object(record.get(key));
                Path prior = null;
                String oldFile = text(previous, "file", "");
                String filename = updatingMod && oldFile.endsWith(".disabled") ? item.filename() + ".disabled" : item.filename();
                Path output = GameFiles.target(target.directory(), filename);
                if (!destinations.add(output)) throw new IOException("多个资源使用同一个文件名：" + filename);
                if (!oldFile.isEmpty()) {
                    LaunchManifest.safeName(oldFile);
                    prior = GameFiles.target(target.directory(), oldFile);
                }
                if (!matches(output, item.hash(), progress::stopped)) {
                    if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
                        if (!output.equals(prior) || !matches(output, text(previous, "sha1", ""), progress::stopped)) {
                            throw new IOException("资源文件夹已有不同的同名文件：" + item.filename());
                        }
                        changes.add(new Change(output, staged.resolve("previous-" + count)));
                    }
                    Path temporary = staged.resolve("download-" + count);
                    downloads.file(item.url(), false, temporary, item.hash(), GameDownloads.FILE_LIMIT, progress::stopped,
                        new ResourceTransferProgress(progress, item.filename(), item.size(), processed, releases.size()));
                    changes.add(new Change(temporary, output));
                }
                if (prior != null && !prior.equals(output) && matches(prior, text(previous, "sha1", ""), progress::stopped)) {
                    if (is(request.get("replacePrior"), true)) {
                        changes.add(new Change(prior, staged.resolve("replaced-" + count)));
                    } else {
                        Path disabled = prior.resolveSibling(prior.getFileName() + ".disabled");
                        if (Files.exists(disabled, LinkOption.NOFOLLOW_LINKS)) {
                            disabled = prior.resolveSibling(prior.getFileName() + "." + java.util.UUID.randomUUID() + ".disabled");
                        }
                        changes.add(new Change(prior, disabled));
                    }
                }
                var updated = new JsonObject();
                if (cf) updated.addProperty("version", Long.parseLong(item.version()));
                else updated.addProperty("version", item.version());
                updated.addProperty("file", filename);
                updated.addProperty("sha1", item.hash());
                if (!item.icon().isEmpty()) updated.addProperty("icon_url", item.icon());
                record.add(key, updated);
                count++;
                progress.update("校验完成：" + item.filename(), ++processed * 1000, releases.size() * 1000);
                mods |= item.kind().equals("mods");
            }
            progress.commit(() -> publish(changes, records, original, finish));
            var result = new JsonObject();
            result.addProperty("files", count);
            result.addProperty("modsChanged", mods);
            return result;
        } finally {
            for (Path staged : work.values()) GameFiles.deletePermanently(staged);
        }
    }

    private static void publish(List<Change> changes, Map<Path, JsonObject> records, Map<Path, byte[]> original,
                                MinecraftInstaller.Publication finish) throws IOException {
        var moved = new ArrayList<Change>();
        var written = new ArrayList<Path>();
        try {
            for (Change change : changes) {
                Files.move(change.from(), change.to());
                moved.add(change);
            }
            for (var record : records.entrySet()) {
                JsonFiles.write(record.getKey(), record.getValue());
                written.add(record.getKey());
            }
            finish.write();
        } catch (IOException failure) {
            for (Path path : written.reversed()) {
                try {
                    if (original.containsKey(path)) JsonFiles.atomicWrite(path, original.get(path));
                    else Files.deleteIfExists(path);
                } catch (IOException undo) { failure.addSuppressed(undo); }
            }
            for (Change change : moved.reversed()) {
                try { Files.move(change.to(), change.from(), StandardCopyOption.ATOMIC_MOVE); }
                catch (IOException undo) { failure.addSuppressed(undo); }
            }
            throw failure;
        }
    }

    private static Environment environment(Path root, JsonObject request) throws IOException {
        String kind = required(request, "kind");
        if (!INSTALLABLE.contains(kind)) throw new IOException("所选资源类型不适用于此安装流程");
        String source = text(request, "source", "modrinth");
        if (!Set.of("modrinth", "curseforge").contains(source)) throw new IOException("资源来源无效");
        JsonObject config = LocalGameFiles.configuration(LocalGameFiles.instance(root, request));
        String game = required(config, "version");
        String loader = text(config, "loader", "vanilla");
        if (kind.equals("mods") && loader.equals("vanilla")) throw new IOException("原版实例不能安装模组，请先安装加载器");
        return new Environment(game, loader);
    }

    private static Wanted wanted(JsonObject request, boolean cf) throws IOException {
        return new Wanted(ResourceVersions.project(request, cf), text(request, "versionId", ""), required(request, "kind"));
    }

    private Release resolve(JsonObject request, Wanted wanted, Environment env, boolean selected) throws IOException, InterruptedException {
        return "curseforge".equals(text(request, "source", ""))
            ? curseforge(request, wanted, env.game(), env.loader(), selected)
            : modrinth(request, wanted, env.game(), env.loader(), selected);
    }

    private List<Dependency> directDependencies(Path root, Path dataRoot, JsonObject request,
                                                Release selected, Environment env, boolean cf) throws IOException, InterruptedException {
        var wanted = selected.required().stream().distinct().toList();
        if (wanted.isEmpty()) return List.of();
        if (wanted.size() > 128) throw new IOException("必需前置资源过多，请改用整合包安装");
        var pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(wanted.size(), 6), Thread.ofVirtual().factory());
        try {
            var pending = new ArrayList<java.util.concurrent.Future<Dependency>>();
            for (Wanted item : wanted) pending.add(pool.submit(() -> {
                if (!item.project().isEmpty() && item.project().equals(selected.project())) {
                    throw new IOException("资源声明了自身为必需前置");
                }
                try {
                    Release dependency = resolve(request, item, env, false);
                    if (dependency.project().equals(selected.project())) throw new IOException("资源声明了自身为必需前置");
                    boolean present = dependencyInstalled(root, dataRoot, request, dependency, item, env, cf);
                    return new Dependency(dependency.project(), dependency.version(), dependency.kind(), dependency.name(),
                        !item.version().isEmpty(), present, false, "", "");
                } catch (UnavailableReleaseException unavailable) {
                    if (unavailable.project.equals(selected.project())) throw new IOException("资源声明了自身为必需前置");
                    boolean present = item.version().isEmpty()
                        && projectInstalled(root, dataRoot, request, unavailable.project, unavailable.kind, cf);
                    return new Dependency(unavailable.project, item.version(), unavailable.kind, unavailable.name,
                        !item.version().isEmpty(), present, !present, present ? "" : unavailable.reason, unavailable.pageUrl);
                }
            }));
            var result = new ArrayList<Dependency>();
            for (var future : pending) {
                try { result.add(future.get()); }
                catch (java.util.concurrent.ExecutionException failed) {
                    if (failed.getCause() instanceof IOException error) throw error;
                    if (failed.getCause() instanceof InterruptedException error) throw error;
                    throw new IOException("无法检查必需前置", failed.getCause());
                }
            }
            return result;
        } finally { pool.shutdownNow(); }
    }

    private boolean projectInstalled(Path root, Path dataRoot, JsonObject request, String project, String kind, boolean cf)
        throws IOException {
        if (project.isEmpty() || !INSTALLABLE.contains(kind)) return false;
        if (kind.equals("datapacks") && text(request, "world", "").isBlank()) {
            if ("datapacks".equals(text(request, "kind", ""))) return false;
            for (var world : LocalGameFiles.worlds(root, dataRoot, request)) {
                var scoped = request.deepCopy();
                scoped.addProperty("world", required(world.getAsJsonObject(), "name"));
                if (projectInstalled(root, dataRoot, scoped, project, kind, cf)) return true;
            }
            return false;
        }
        Target location = target(root, dataRoot, request, kind, false);
        if (!Files.isDirectory(location.directory(), LinkOption.NOFOLLOW_LINKS)) return false;
        var record = object(readLock(location.lock()).get(key(project, cf)));
        String file = text(record, "file", "");
        if (file.isEmpty() || kind.equals("mods") && !ResourceVersions.extension(file, "mods")) return false;
        LaunchManifest.safeName(file);
        return matches(GameFiles.target(location.directory(), file), text(record, "sha1", ""), () -> false);
    }

    private boolean dependencyInstalled(Path root, Path dataRoot, JsonObject request, Release release, Wanted wanted,
                                        Environment env, boolean cf) throws IOException, InterruptedException {
        if (release.kind().equals("datapacks") && text(request, "world", "").isBlank()) {
            if ("datapacks".equals(text(request, "kind", ""))) return false;
            for (var world : LocalGameFiles.worlds(root, dataRoot, request)) {
                var scoped = request.deepCopy();
                scoped.addProperty("world", required(world.getAsJsonObject(), "name"));
                if (dependencyInstalled(root, dataRoot, scoped, release, wanted, env, cf)) return true;
            }
            return false;
        }
        Target location = target(root, dataRoot, request, release.kind(), false);
        if (!Files.isDirectory(location.directory(), LinkOption.NOFOLLOW_LINKS)) return false;
        if (matches(GameFiles.target(location.directory(), release.filename()), release.hash(), () -> false)) return true;
        if (matchingMod(location.directory(), release, () -> false)) return true;
        if (!wanted.version().isEmpty()) return false;
        var record = object(readLock(location.lock()).get(key(release, cf)));
        String version = field(record, "version");
        if (version.isBlank() || version.equals(release.version())) return false;
        String file = text(record, "file", "");
        if (!file.isEmpty()) LaunchManifest.safeName(file);
        if (file.isEmpty() || release.kind().equals("mods") && !ResourceVersions.extension(file, "mods")
                || !matches(GameFiles.target(location.directory(), file), text(record, "sha1", ""), () -> false)) return false;
        try {
            Release installed = resolve(request, new Wanted(release.project(), version, release.kind()), env, true);
            return matches(GameFiles.target(location.directory(), file), installed.hash(), () -> false);
        } catch (IOException unavailable) { return false; }
    }

    private List<Release> plan(Environment env, JsonObject request, MinecraftInstaller.Progress progress) throws IOException, InterruptedException {
        boolean cf = "curseforge".equals(text(request, "source", ""));
        Wanted rootWanted = wanted(request, cf);
        boolean visual = visualPack(rootWanted.kind());
        var pending = new ArrayDeque<Wanted>();
        pending.add(rootWanted);
        var selected = new LinkedHashMap<String, Release>();
        while (!pending.isEmpty()) {
            check(progress::stopped);
            progress.update("解析资源与必需前置（已解析 " + selected.size() + " 项）", 0, 1);
            Wanted wanted = pending.removeFirst();
            boolean isRoot = selected.isEmpty();
            if (selected.size() >= 128) throw new IOException("必需前置资源过多，请改用整合包安装");
            Release existing = selected.get(wanted.project());
            if (existing != null && wanted.version().isEmpty()) continue;
            Release resolved;
            try {
                resolved = resolve(request, wanted, env, isRoot);
            } catch (UnavailableReleaseException unavailable) {
                if (!isRoot && visual) continue;
                throw unavailable;
            }
            Release previous = selected.putIfAbsent(resolved.project(), resolved);
            if (previous != null) {
                if (!previous.version().equals(resolved.version())) throw new IOException("必需前置要求了互不兼容的版本");
                continue;
            }
            if (!is(request.get("skipDependencies"), true)) pending.addAll(resolved.required());
        }
        return List.copyOf(selected.values());
    }

    private Release modrinth(JsonObject request, Wanted wanted, String game, String loader, boolean selected) throws IOException, InterruptedException {
        String project = wanted.project();
        String kind = wanted.kind();
        JsonObject release = wanted.version().isEmpty() ? null : network.version("modrinth", wanted.version());
        if (release == null && !wanted.version().isEmpty())
            release = object(network.interactiveModrinth(MODRINTH + "/version/" + identifier(wanted.version(), false), false));
        if (release != null) {
            String actual = required(release, "project_id");
            if (!wanted.version().equals(required(release, "id")) || !project.isEmpty() && !project.equals(actual))
                throw new IOException("所选版本不属于此项目");
            project = actual;
        }
        String projectUrl = MODRINTH + "/project/" + identifier(project, false);
        var info = selected && !kind.isEmpty() ? new JsonObject() : network.version("modrinth-project", project);
        if (info == null) {
            info = object(network.interactiveModrinth(projectUrl, false));
            network.rememberVersion("modrinth-project", project, info);
        }
        String name = text(info, "title", selected ? text(request, "name", project) : project);
        String projectType = text(info, "project_type", "");
        String slug = text(info, "slug", "");
        String pageUrl = !projectType.isEmpty() && !slug.isEmpty() ? "https://modrinth.com/" + projectType + "/" + slug : "";
        if (kind.isEmpty()) kind = MR_TYPES.getOrDefault(projectType, "");
        if (release != null && includes(array(release.get("loaders")), "datapack")
            && wanted.kind().isEmpty() && ResourceVersions.modrinthFile(release, "datapacks") != null) kind = "datapacks";
        if (!INSTALLABLE.contains(kind)) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, "前置项目的资源类型不受支持");
        }
        if (kind.equals("mods") && !CF_LOADERS.containsKey(loader)) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, incompatibleLoaderReason(loader));
        }
        if (release == null) {
            var query = new LinkedHashMap<String, String>();
            query.put("include_changelog", "false");
            if (strict(kind)) query.put("game_versions", JsonFiles.JSON.toJson(List.of(game)));
            if (kind.equals("mods") || kind.equals("datapacks")) query.put("loaders", JsonFiles.JSON.toJson(List.of(kind.equals("mods") ? loader : "datapack")));
            String type = kind;
            String endpoint = CatalogNetwork.url(projectUrl + "/version", query);
            JsonElement response;
            try {
                response = network.interactiveModrinth(endpoint, false);
            } catch (java.net.SocketTimeoutException | java.net.SocketException temporary) {
                Component component = COMPONENTS.get(loader);
                if (component == null || !component.project().equals(project) || Thread.currentThread().isInterrupted()) throw temporary;
                response = network.interactiveModrinth(endpoint, true);
            }
            if (!(response instanceof JsonArray versions)) throw new IOException("Modrinth 返回的版本列表无效");
            if (versions.isEmpty()) {
                throw new EmptyVersions(project, kind, name, pageUrl, noCompatibleVersionReason(kind, game, loader));
            }
            release = latestOrNull(versions, "date_published", item -> ResourceVersions.modrinthFile(item, type) != null);
            if (release == null) {
                throw new UnavailableReleaseException(project, kind, name, pageUrl, noCompatibleVersionReason(kind, game, loader));
            }
        }
        if (strict(kind) && !includes(array(release.get("game_versions")), game)
            || kind.equals("mods") && !includes(array(release.get("loaders")), loader)) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, noCompatibleVersionReason(kind, game, loader));
        }
        var file = ResourceVersions.modrinthFile(release, kind);
        if (file == null || !project.equals(required(release, "project_id"))) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, "项目没有相符的可下载文件");
        }
        var dependencies = requiredDependencies(release, false);
        if (dependencies.stream().anyMatch(dependency -> dependency.project().isEmpty() && dependency.version().isEmpty()))
            throw new IOException("必需前置没有可下载的项目或版本 ID");
        network.rememberVersion("modrinth", required(release, "id"), release);
        return checked(project, required(release, "id"), kind, name,
            text(info, "icon_url", selected ? text(request, "iconUrl", "") : ""), pageUrl,
            required(file, "filename"), required(file, "url"), required(object(file.get("hashes")), "sha1"),
            ResourceCatalog.number(file, "size", 0), dependencies);
    }

    private Release curseforge(JsonObject request, Wanted wanted, String game, String loader, boolean selected) throws IOException, InterruptedException {
        String project = identifier(wanted.project(), true);
        var info = selected && !wanted.kind().isEmpty() ? new JsonObject() : network.version("curseforge-project", project);
        if (info == null) {
            info = object(object(catalog.curseforge("/mods/" + project, Map.of(), request)).get("data"));
            network.rememberVersion("curseforge-project", project, info);
        }
        String name = text(info, "name", selected ? text(request, "name", project) : project);
        String pageUrl = ResourceCatalog.https(text(object(info.get("links")), "websiteUrl", ""));
        if (pageUrl == null) pageUrl = "";
        String kind = wanted.kind().isEmpty() ? CF_TYPES.getOrDefault(field(info, "classId"), "") : wanted.kind();
        if (!INSTALLABLE.contains(kind)) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, "前置项目的资源类型不受支持");
        }
        String loaderCode = CF_LOADERS.getOrDefault(loader, "");
        if (kind.equals("mods") && loaderCode.isEmpty()) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, incompatibleLoaderReason(loader));
        }
        JsonObject file;
        if (!wanted.version().isEmpty()) {
            String release = identifier(wanted.version(), true);
            file = network.version("curseforge", release);
            if (file == null) file = object(object(catalog.curseforge("/mods/" + project + "/files/" + release, Map.of(), request)).get("data"));
        } else {
            var query = new LinkedHashMap<>(Map.of("pageSize", "50", "index", "0"));
            if (strict(kind)) query.put("gameVersion", game);
            if (kind.equals("mods") && !loaderCode.isEmpty()) query.put("modLoaderType", loaderCode);
            var rows = array(object(catalog.curseforge("/mods/" + project + "/files", query, request)).get("data"));
            file = latestOrNull(rows, "fileDate", entry -> cfCompatible(entry, kind, game, loader, loaderCode)
                && cfVerifiableDownload(entry));
            if (file == null) {
                JsonObject fallback = latestOrNull(rows, "fileDate", entry -> cfCompatible(entry, kind, game, loader, loaderCode));
                if (fallback != null) {
                    throw new WebOnlyReleaseException(project, kind, name, pageUrl, "作者未开放第三方下载");
                }
                throw new UnavailableReleaseException(project, kind, name, pageUrl, noCompatibleVersionReason(kind, game, loader));
            }
        }
        if (!field(file, "modId").equals(project) || !wanted.version().isEmpty() && !wanted.version().equals(field(file, "id"))) {
            throw new IOException("所选 CurseForge 文件不属于此项目");
        }
        if (!cfCompatible(file, kind, game, loader, loaderCode)) {
            throw new UnavailableReleaseException(project, kind, name, pageUrl, noCompatibleVersionReason(kind, game, loader));
        }
        String hash = sha1Hash(file);
        var dependencies = requiredDependencies(file, true);
        network.rememberVersion("curseforge", field(file, "id"), file);
        return checked(project, field(file, "id"), kind, name,
            text(object(info.get("logo")), "url", selected ? text(request, "iconUrl", "") : ""), pageUrl,
            required(file, "fileName"), text(file, "downloadUrl", ""), hash, ResourceCatalog.number(file, "fileLength", 0), dependencies);
    }

    static List<Wanted> requiredDependencies(JsonObject listing, boolean curseforge) {
        var dependencies = new java.util.LinkedHashSet<Wanted>();
        for (var node : array(listing.get("dependencies"))) {
            var dependency = object(node);
            if (curseforge) {
                if (ResourceCatalog.number(dependency, "relationType", 0) == 3)
                    dependencies.add(new Wanted(field(dependency, "modId"), "", ""));
            } else if ("required".equals(text(dependency, "dependency_type", ""))) {
                dependencies.add(new Wanted(text(dependency, "project_id", ""), text(dependency, "version_id", ""), ""));
            }
        }
        return List.copyOf(dependencies);
    }

    private static boolean cfCompatible(JsonObject item, String kind, String game, String loader, String loaderCode) {
        if (is(item.get("isAvailable"), false) || is(item.get("isServerPack"), true)
            || !ResourceVersions.extension(text(item, "fileName", ""), kind)) return false;
        var tags = array(item.get("gameVersions"));
        if (strict(kind) && !includes(tags, game)) return false;
        if (!kind.equals("mods")) return true;
        if (loaderCode.isEmpty()) return false;
        return tags.asList().stream()
            .anyMatch(tag -> tag.isJsonPrimitive() && loader.equals(tag.getAsString().toLowerCase(Locale.ROOT)));
    }

    private static boolean cfVerifiableDownload(JsonObject item) {
        return ResourceCatalog.https(text(item, "downloadUrl", "")) != null && sha1Hash(item).matches("[a-fA-F0-9]{40}");
    }

    private static String sha1Hash(JsonObject file) {
        for (var node : array(file.get("hashes"))) {
            var candidate = object(node);
            if (ResourceCatalog.number(candidate, "algo", 0) == 1) return text(candidate, "value", "");
        }
        return "";
    }

    private static Release checked(String project, String version, String kind, String name, String icon, String pageUrl, String filename,
                                   String url, String hash, long size, List<Wanted> required) throws IOException {
        LaunchManifest.safeName(filename);
        if (ResourceCatalog.https(url) == null) {
            throw new WebOnlyReleaseException(project, kind, name, pageUrl, "作者未开放此文件的第三方下载：" + name);
        }
        if (!hash.matches("[a-fA-F0-9]{40}") || version.isEmpty()) {
            throw new WebOnlyReleaseException(project, kind, name, pageUrl, "资源来源未提供可验证的下载文件：" + name);
        }
        return new Release(project, version, kind, name, icon, filename, url, hash, size, required);
    }

    private static JsonObject latestOrNull(JsonArray rows, String date, java.util.function.Predicate<JsonObject> filter) {
        return rows.asList().stream().map(LaunchManifest::object).filter(filter)
            .max(Comparator.comparing(item -> text(item, date, ""))).orElse(null);
    }

    private static String incompatibleLoaderReason(String loader) {
        return "vanilla".equals(loader) ? "当前为原版实例，无法安装模组前置" : "当前实例未安装模组加载器";
    }

    private static String noCompatibleVersionReason(String kind, String game, String loader) {
        if (kind.equals("mods")) return "暂无适配 Minecraft " + game + "（" + loaderDisplayName(loader) + "）的版本";
        if (kind.equals("datapacks")) return "暂无适配 Minecraft " + game + " 的版本";
        return "暂无适配当前实例的可下载版本";
    }

    private static String loaderDisplayName(String loader) {
        return switch (loader) {
            case "fabric" -> "Fabric";
            case "forge" -> "Forge";
            case "neoforge" -> "NeoForge";
            case "quilt" -> "Quilt";
            case "optifine" -> "OptiFine";
            case "vanilla" -> "原版";
            default -> loader;
        };
    }

    private static boolean visualPack(String kind) { return kind.equals("resourcepacks") || kind.equals("shaderpacks"); }

    private static boolean includes(JsonArray array, String value) {
        return array.asList().stream().anyMatch(item -> item.isJsonPrimitive() && value.equals(item.getAsString()));
    }

    private static String field(JsonObject row, String name) {
        JsonElement value = row.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static String identifier(String id, boolean numeric) throws IOException {
        if (!(numeric ? id.matches("[0-9]{1,18}") : id.matches("[A-Za-z0-9_-]{1,120}"))) throw new IOException("资源标识无效");
        return id;
    }

    private static boolean strict(String kind) { return kind.equals("mods") || kind.equals("datapacks"); }
    private static String key(Release release, boolean cf) { return key(release.project(), cf); }
    private static String key(String project, boolean cf) { return cf ? "cf-" + project : project; }

    private static Target target(Path root, Path dataRoot, JsonObject request, String kind, boolean create) throws IOException {
        var scoped = request.deepCopy();
        scoped.addProperty("kind", kind);
        if (kind.equals("datapacks") && text(scoped, "world", "").isBlank()) throw new IOException("请先选择要安装数据包的存档");
        Path directory = LocalGameFiles.resourceDirectory(root, dataRoot, scoped);
        if (create) directory = Files.createDirectories(directory).toRealPath();
        Path lock = kind.equals("datapacks") ? GameFiles.target(directory.getParent(), "kxl-datapacks.json")
            : GameFiles.target(LocalGameFiles.instance(root, scoped), "installed-projects.json");
        return new Target(directory, lock, directory);
    }

    private static JsonObject readLock(Path lock) throws IOException {
        if (!Files.isRegularFile(lock)) return new JsonObject();
        try { return JsonFiles.read(lock).getAsJsonObject(); }
        catch (JsonParseException | IllegalStateException invalid) { throw new IOException("资源安装记录格式无效", invalid); }
    }

    // CurseForge and Modrinth can publish the same JAR under different names.
    // Size is a cheap filter only. Verify the actual enabled file, even for renamed imports.
    private static boolean matchingMod(Path directory, Release release, java.util.function.BooleanSupplier stopped)
        throws IOException {
        if (!release.kind().equals("mods") || release.size() <= 0) return false;
        try (var files = Files.newDirectoryStream(directory)) {
            for (Path file : files) {
                check(stopped);
                String name = file.getFileName().toString();
                if (name.startsWith(".") || !ResourceVersions.extension(name, "mods")
                        || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    if (Files.size(file) == release.size() && matches(file, release.hash(), stopped)) return true;
                } catch (java.nio.file.NoSuchFileException removed) {
                    // The user may have disabled a mod while the picker was open.
                }
            }
        }
        return false;
    }

    private static boolean installed(Target target, Release release, boolean cf, java.util.function.BooleanSupplier stopped)
        throws IOException {
        JsonObject previous = object(readLock(target.lock()).get(key(release, cf)));
        String name = text(previous, "file", "");
        if (!release.version().equals(field(previous, "version")) || name.isEmpty() || !Files.isDirectory(target.directory())) return false;
        if (release.kind().equals("mods") && !ResourceVersions.extension(name, "mods")) return false;
        LaunchManifest.safeName(name);
        return matches(GameFiles.target(target.directory(), name), release.hash(), stopped);
    }

    private static boolean matches(Path file, String hash, java.util.function.BooleanSupplier stopped) throws IOException {
        return hash.matches("[a-fA-F0-9]{40}") && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
            && GameDownloads.matches(file, hash, stopped);
    }
}
