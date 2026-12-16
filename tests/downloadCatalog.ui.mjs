import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { chromium } from "playwright";

const browser = await chromium.launch({
  executablePath: process.env.KXL_BROWSER_PATH ||
    "C:/Program Files/Google/Chrome/Application/chrome.exe",
});
try {
  const page = await browser.newPage({ viewport: { width: 1080, height: 720 } });
  const origin = process.env.KXL_DEV_ORIGIN || "http://localhost:5173";
  const png = readFileSync("src/assets/kxl-icon.png").toString("base64");
  const landscape = "data:image/svg+xml," + encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" width="160" height="90"><rect width="160" height="90" fill="#739e78"/></svg>',
  );
  const build = JSON.parse(readFileSync("config/build-channel.json", "utf8"));
  await page.route("https://cdn.modrinth.com/**", (route) => route.abort());
  await page.route("https://images.weserv.nl/**", (route) => route.abort());
  await page.addInitScript(({ png, landscape, build }) => {
    localStorage.setItem("kynex-onboarding-all-pages-v3", "done");
    localStorage.setItem("kynex-release-seen-" + build.channel, build.version);
    window.isTauri = true;
    window.catalogCalls = [];
    window.shaderCalls = [];
    window.versionCalls = [];
    window.modSearches = [];
    let id = 0;
    window.__TAURI_INTERNALS__ = {
      metadata: { currentWindow: { label: "main" }, currentWebview: { label: "main" } },
      transformCallback: () => ++id,
      unregisterCallback: () => {},
      invoke: async (command, args) => {
        if (command !== "dispatch") return 1;
        const { action, payload } = args;
        if (action === "check_update") return { status: "current" };
        if (action === "manifest") return [{ id: "1.21.1", type: "release", releaseTime: "2024-08-08T00:00:00Z" }];
        if (action === "install") {
          window.gameInstallPayload = payload;
          return {};
        }
        if (action === "list_instances") return [{
          id: "fixture", name: "测试实例", game: "java", version: "1.21.1",
          loader: "fabric", path: "C:/fixture",
          settings: { isolation: "all", memory: 2048, java: "", width: 854, height: 480 },
        }];
        if (action === "schematic_catalog_download") {
          window.schematicDownload = payload;
          await new Promise((resolve) => { window.finishSchematicDownload = resolve; });
          return { name: "work.litematic", directory: "C:/fixture/schematics", alreadyPresent: false };
        }
        if (action === "pixelmap_schematics") {
          window.catalogCalls.push(action);
          await new Promise((resolve) => { window.finishSchematicQuery = resolve; });
          return { hits: Array.from({ length: 21 }, (_, i) => ({
            id: "test_" + i,
            name: "投影作品 " + (i + 1),
            format: "litematic",
            icon: i === 0 ? landscape : undefined,
          })) };
        }
        if (action === "search" && payload.kind === "modpack" && payload.source === "modrinth") {
          const projects = ["COBBLEVERSE", "Sodium Plus"];
          return { hits: projects.map((title, index) => ({
            project_id: title, title, slug: title, project_type: "modpack", source: "modrinth",
            downloads: index + 1, icon_url: "https://cdn.modrinth.com/data/fixture/" + index + ".png",
          })), total: projects.length };
        }
        if (action === "search" && payload.kind === "shader") {
          window.shaderCalls.push(payload);
          if (payload.source === "curseforge" && payload.page === 0 && !payload.force) {
            await new Promise((resolve) => { window.finishSlowSource = resolve; });
          }
          const title = `${payload.source} shader ${payload.page + 1}`;
          return { hits: [{
            project_id: title, title, slug: title, project_type: "shader", source: payload.source,
            downloads: 10, icon_url: landscape,
          }], total: payload.source === "modrinth" ? 31 : 1, pageSize: 30 };
        }
        if (action === "search" && payload.kind === "mod") {
          window.modSearches.push(payload);
          const query = payload.query.toLowerCase();
          const slug = payload.source === "modrinth" ? "terrafirmacraft" : "tfcraft";
          const match = query === slug
            ? { title: "TerraFirmaCraft", slug }
            : query === "waystones" && payload.source === "curseforge"
              ? { title: "Waystones", slug: "waystones" }
              : null;
          return match ? { hits: [{
            ...match, project_id: match.slug, project_type: "mod", source: payload.source,
            downloads: 10, description: "Example mod.",
          }], total: 1 } : { hits: [], total: 0 };
        }
        if (action === "search" && payload.kind === "datapack" && payload.source === "modrinth") {
          return { hits: [{
            project_id: "example-datapack", title: "测试数据包", slug: "example-datapack",
            project_type: "datapack", source: "modrinth", downloads: 10,
          }], total: 1 };
        }
        if (action === "project_versions") {
          window.versionCalls.push(payload.project);
          if (payload.project === "modrinth shader 1") {
            await new Promise((resolve) => { window.finishShaderVersions = resolve; });
          }
          const versions = {
            shaderpacks: ["shader-v1", "shader.zip", "Shader 1.0"],
            mods: ["mod-v1", "mod.jar", "Mod 1.0"],
            datapacks: ["data-v1", "data.zip", "Data 1.0"],
          };
          const [id, filename, name] = versions[payload.kind] ?? versions.shaderpacks;
          return { versions: [{
            id, filename, name, type: "release",
            gameVersions: ["1.21.1"], compatible: true,
            requiredDependencies: [{ project_id: "iris", name: "Iris" }],
          }] };
        }
        if (action === "resource_requirements") {
          if (payload.kind === "shaderpacks") {
            await new Promise((resolve) => { window.finishShaderRequirements = resolve; });
            throw new Error("前置服务暂时不可用");
          }
          return { dependencies: payload.project === "required-library" ? [] : [{
            project_id: "required-library", name: "缺少的前置库", kind: "mods",
            source: payload.source, installed: Boolean(window.dependencyInstalled),
          }] };
        }
        if (action === "datapack_worlds") return [{ name: "测试存档" }];
        if (action === "install_project") {
          window.installPayload = payload;
          window.installPayloads = [...(window.installPayloads || []), payload];
          if (payload.project === "required-library") {
            await new Promise((resolve) => { window.finishDependencyInstall = resolve; });
            window.dependencyInstalled = true;
          }
          return { files: 1 };
        }
        if (action === "search") return { hits: [], total: 0 };
        if (action === "icon") return { data: payload.cacheOnly ? "" : "data:image/png;base64," + png };
        if (action === "game_directories") return { items: [], activeId: "default" };
        return [];
      },
    };
  }, { png, landscape, build });
  await page.goto(origin + "/?nosplash=1#discover");
  const filters = page.locator(".download-layout > aside");
  await filters.getByRole("heading", { name: "版本类型", exact: true }).waitFor();
  assert.equal(await filters.getByText("目标实例", { exact: true }).count(), 0);
  assert.equal(await filters.getByRole("combobox", { name: "资源安装目标" }).count(), 0);
  await page.locator(".version-row").filter({ hasText: "1.21.1" }).getByRole("button", { name: "安装", exact: true }).click();
  const gameInstaller = page.getByRole("dialog", { name: "安装 Minecraft 1.21.1", exact: true });
  await gameInstaller.getByRole("button", { name: "仅安装原版", exact: true }).click();
  await page.waitForFunction(() => window.gameInstallPayload?.version === "1.21.1");
  assert.equal(await page.evaluate(() => window.gameInstallPayload.loader), "vanilla");
  await page.getByRole("button", { name: "整合包", exact: true }).click();
  for (const title of ["COBBLEVERSE", "Sodium Plus"]) {
    await page.getByRole("img", { name: title + " 图标" }).locator("img.loaded").waitFor();
  }

  const shaderTab = page.getByRole("button", { name: "光影", exact: true });
  const firstShader = page.getByRole("heading", { name: "modrinth shader 1" });
  const lateShader = page.getByRole("heading", { name: "curseforge shader 1" });
  await shaderTab.click();
  await filters.getByRole("heading", { name: "目标实例", exact: true }).waitFor();
  assert.ok(await filters.getByRole("combobox", { name: "资源安装目标" }).isVisible());
  await page.waitForFunction(() => typeof window.finishSlowSource === "function");
  await firstShader.waitFor();
  assert.ok(await page.getByRole("img", { name: "modrinth shader 1 图标" }).locator("img.loaded").isVisible());
  await page.evaluate(() => window.finishSlowSource());
  await page.getByRole("tab", { name: "CurseForge" }).click();
  await lateShader.waitFor();
  await page.getByRole("tab", { name: "全部来源" }).click();
  assert.ok(await firstShader.isVisible());
  assert.equal(await lateShader.count(), 0);
  assert.equal(await page.evaluate(() => window.shaderCalls.filter((call) => call.page === 0).length), 2);

  const firstInstall = firstShader.locator("xpath=ancestor::article").getByRole("button", { name: "安装", exact: true });
  const picker = page.getByRole("dialog", { name: "选择光影版本", exact: true });
  await page.waitForFunction(() => typeof window.finishShaderVersions === "function");
  await firstInstall.click();
  assert.equal(await picker.count(), 0);
  assert.equal(await firstInstall.getAttribute("aria-busy"), "true");
  await page.evaluate(() => window.finishShaderVersions());
  await picker.getByText("Shader 1.0", { exact: true }).waitFor();
  assert.equal(await picker.getByText("正在获取版本…", { exact: true }).count(), 0);
  await page.waitForFunction(() => typeof window.finishShaderRequirements === "function");
  const installVersion = picker.getByRole("button", { name: "安装此版本", exact: true });
  assert.ok(await installVersion.isEnabled());
  await page.evaluate(() => window.finishShaderRequirements());
  await picker.getByText(/前置检查失败/).waitFor();
  await installVersion.click();
  await page.waitForFunction(() => window.installPayload?.versionId === "shader-v1");
  assert.equal(await page.evaluate(() => window.versionCalls.filter((project) => project === "modrinth shader 1").length), 1);
  await firstInstall.click();
  await picker.getByText("Shader 1.0", { exact: true }).waitFor();
  assert.equal(await picker.getByText("正在获取版本…", { exact: true }).count(), 0);
  await picker.getByRole("button", { name: "取消", exact: true }).click();

  await page.getByRole("button", { name: "下一页", exact: true }).click();
  const secondShader = page.getByRole("heading", { name: "modrinth shader 2" });
  await secondShader.waitFor();
  await page.getByRole("button", { name: "整合包", exact: true }).click();
  assert.ok(await page.getByRole("heading", { name: "COBBLEVERSE", exact: true }).isVisible());
  await shaderTab.click();
  assert.ok(await secondShader.isVisible());
  assert.equal(await page.getByRole("status", { name: "正在加载资源" }).count(), 0);
  assert.ok(await page.getByText(/第 2 \/ 2 页/).isVisible());
  assert.equal(await page.evaluate(() => window.shaderCalls.filter((call) => call.page === 1).length), 2);

  await page.getByRole("button", { name: "上一页", exact: true }).click();
  assert.ok(await firstShader.isVisible());
  await page.getByRole("button", { name: "刷新", exact: true }).click();
  assert.ok(await firstShader.isVisible());
  await lateShader.waitFor();
  assert.equal(await page.evaluate(() => window.shaderCalls.filter((call) => call.force).length), 2);

  await page.getByRole("button", { name: "模组", exact: true }).click();
  const modSearch = page.getByPlaceholder("搜索模组，支持中文 / English");
  await modSearch.fill("群巒傳說");
  await page.getByRole("heading", { name: "群峦传说", exact: true }).first().waitFor();
  await page.waitForFunction(() =>
    window.modSearches.some((call) => call.source === "curseforge" && call.query === "tfcraft") &&
    window.modSearches.some((call) => call.source === "modrinth" && call.query.toLowerCase() === "terrafirmacraft"),
  );
  await modSearch.fill("指路石");
  await page.getByRole("heading", { name: "传送石碑", exact: true }).waitFor();
  assert.equal(await page.getByRole("heading", { name: /指路石|Waystones/ }).count(), 0);
  await modSearch.fill("Waystones");
  await page.waitForFunction(() => window.modSearches.some((call) => call.query === "Waystones"));
  const mod = page.getByRole("heading", { name: "传送石碑", exact: true });
  await mod.locator("xpath=ancestor::article").getByRole("button", { name: "安装", exact: true }).click();
  const modPicker = page.getByRole("dialog", { name: "选择 传送石碑 的版本" });
  const modRequirements = modPicker.getByRole("region", { name: "此版本的必需前置" });
  const libraryRow = modRequirements.getByRole("listitem").filter({ hasText: "缺少的前置库" });
  await libraryRow.getByText("未安装", { exact: true }).waitFor();
  assert.equal(await modRequirements.getAttribute("data-missing"), "true");
  if (process.env.KXL_REQUIREMENTS_REPORT) await modPicker.screenshot({ path: process.env.KXL_REQUIREMENTS_REPORT });
  const requirementSummary = modPicker.locator("footer").getByRole("status");
  await requirementSummary.getByText("缺少 1 个必需前置模组", { exact: true }).waitFor();
  await modPicker.getByRole("button", { name: "查看前置清单", exact: true }).click();
  assert.equal(await modPicker.getByText("此版本的必需前置", { exact: true }).evaluate((node) => node === document.activeElement), true);
  assert.equal(await modPicker.getByRole("button", { name: "安装此版本", exact: true }).isEnabled(), true);
  const dependencyDownload = modPicker.getByRole("button", { name: "下载前置", exact: true });
  await dependencyDownload.click();
  const dependencyPicker = page.getByRole("dialog", { name: "下载前置 缺少的前置库" });
  await dependencyPicker.getByRole("button", { name: "关闭弹窗", exact: true }).click();
  await dependencyPicker.waitFor({ state: "detached" });
  assert.equal(await modPicker.count(), 0);
  await mod.locator("xpath=ancestor::article").getByRole("button", { name: "安装", exact: true }).click();
  await libraryRow.getByText("未安装", { exact: true }).waitFor();
  await modPicker.getByRole("button", { name: "下载前置", exact: true }).click();
  await dependencyPicker.getByRole("button", { name: "返回 传送石碑" }).click();
  await modPicker.getByRole("button", { name: "下载前置", exact: true }).click();
  await dependencyPicker.getByRole("button", { name: "安装此版本", exact: true }).click();
  await dependencyPicker.getByRole("status").filter({ hasText: "此版本正在后台安装" }).waitFor();
  for (const name of ["另存为", "返回 传送石碑", "关闭弹窗", "查看下载任务"]) {
    assert.equal(await dependencyPicker.getByRole("button", { name, exact: true }).isEnabled(), true);
  }
  await dependencyPicker.getByRole("button", { name: "返回 传送石碑", exact: true }).click();
  await dependencyPicker.waitFor({ state: "detached" });
  await libraryRow.getByText("正在后台安装", { exact: true }).waitFor();
  await requirementSummary.getByText("1 个必需前置模组正在后台安装", { exact: true }).waitFor();
  await modPicker.getByRole("button", { name: "查看前置", exact: true }).click();
  await dependencyPicker.getByRole("button", { name: "查看下载任务", exact: true }).click();
  const downloadTasks = page.getByRole("dialog", { name: "下载任务", exact: true });
  await downloadTasks.waitFor();
  assert.equal(await page.evaluate(() => window.installPayloads.filter((x) => x.project === "required-library").length), 1);
  await downloadTasks.getByRole("button", { name: "关闭弹窗", exact: true }).click();
  await downloadTasks.waitFor({ state: "detached" });
  await mod.locator("xpath=ancestor::article").getByRole("button", { name: "安装", exact: true }).click();
  await page.waitForFunction(() => typeof window.finishDependencyInstall === "function");
  await modPicker.getByRole("button", { name: "安装此版本", exact: true }).click();
  await modPicker.waitFor({ state: "detached" });
  await page.waitForFunction(() => window.installPayload?.project === "waystones");
  assert.equal(await page.evaluate(() => window.installPayload.manualDependencies), true);
  await page.evaluate(() => window.finishDependencyInstall());
  await mod.locator("xpath=ancestor::article").getByRole("button", { name: "安装", exact: true }).click();
  await libraryRow.getByText("已安装匹配版本", { exact: true }).waitFor();
  assert.equal(await requirementSummary.count(), 0);
  await modPicker.getByRole("button", { name: "取消", exact: true }).click();
  await modPicker.waitFor({ state: "detached" });

  await page.getByRole("button", { name: "数据包", exact: true }).click();
  const datapack = page.getByRole("heading", { name: "测试数据包", exact: true });
  await datapack.locator("xpath=ancestor::article").getByRole("button", { name: "安装", exact: true }).click();
  const dataPicker = page.getByRole("dialog", { name: "选择 测试数据包 的版本" });
  await dataPicker.getByRole("listitem").filter({ hasText: "缺少的前置库" }).getByText("已安装匹配版本", { exact: true }).waitFor();
  await dataPicker.getByRole("button", { name: "下一步：选择存档", exact: true }).click();
  const worldPicker = page.getByRole("dialog", { name: "安装 测试数据包" });
  await worldPicker.getByText("测试存档", { exact: true }).waitFor();
  await worldPicker.getByRole("button", { name: "安装到所选存档", exact: true }).click();
  await page.waitForFunction(() => window.installPayload?.kind === "datapacks");
  assert.equal(await page.evaluate(() => window.installPayload.world), "测试存档");

  await page.getByRole("button", { name: "地图", exact: true }).click();
  const mapWarning = page.getByRole("dialog", { name: "地图版权警告" });
  const mapOverlay = mapWarning.locator("xpath=..");
  const lockedClose = mapWarning.getByRole("button", { name: /关闭（\d+ 秒）/ });
  await lockedClose.waitFor();
  assert.ok(await lockedClose.isDisabled());
  const lockedAppearance = () => lockedClose.evaluate((button) => {
    const { animationName, backgroundColor, opacity } = getComputedStyle(button);
    return { animationName, backgroundColor, opacity, primary: button.classList.contains("primary") };
  });
  const initialAppearance = await lockedAppearance();
  assert.equal(initialAppearance.animationName, "none");
  assert.equal(initialAppearance.primary, false);
  assert.ok(Number(initialAppearance.opacity) < 1);
  await page.keyboard.press("Escape");
  await mapOverlay.click({ position: { x: 10, y: 250 } });
  await page.waitForTimeout(750);
  assert.ok(await mapWarning.isVisible());
  assert.equal(await mapOverlay.evaluate((overlay) => overlay.classList.contains("is-exiting")), false);
  assert.deepEqual(await lockedAppearance(), initialAppearance);
  const unlockedClose = mapWarning.getByRole("button", { name: "关闭", exact: true });
  await unlockedClose.waitFor();
  assert.ok(await unlockedClose.isEnabled());
  assert.ok(await unlockedClose.evaluate((button) => button.classList.contains("primary")));
  await page.keyboard.press("Escape");
  await mapWarning.waitFor({ state: "detached" });
  await page.getByRole("heading", { name: "下载", exact: true }).waitFor();

  await page.getByRole("button", { name: "投影", exact: true }).click();
  const warning = page.getByRole("dialog", { name: "投影版权警告" });
  await warning.getByRole("button", { name: /关闭（\d+ 秒）/ }).waitFor();
  await page.keyboard.press("Escape");
  assert.equal(await warning.locator("xpath=..").evaluate((overlay) => overlay.classList.contains("is-exiting")), false);
  await warning.getByRole("button", { name: "关闭", exact: true }).click();
  assert.equal(await page.getByText("免费下载 · 作品已标明作者和许可证", { exact: true }).count(), 0);
  assert.ok(await page.getByRole("button", { name: "导入并预览" }).isVisible());
  await page.getByRole("tab", { name: "像素茶艺" }).click();
  const loading = page.getByRole("status", { name: "正在加载投影" });
  await loading.waitFor();
  assert.equal(await loading.locator(".resource-skeleton-row").count(), 6);
  assert.equal(await loading.textContent(), "");
  await page.waitForFunction(() => typeof window.finishSchematicQuery === "function");
  await page.evaluate(() => window.finishSchematicQuery());
  await page.getByRole("heading", { name: "投影作品 1", exact: true }).waitFor();
  assert.equal(await loading.count(), 0);
  const cover = page.getByRole("img", { name: "投影作品 1 图标", exact: true }).locator("img.loaded");
  await cover.waitFor();
  assert.deepEqual(await cover.evaluate((image) => ({
    size: [image.naturalWidth, image.naturalHeight],
    fit: getComputedStyle(image).objectFit,
    frame: getComputedStyle(image.parentElement).borderTopWidth,
    background: getComputedStyle(image.parentElement).backgroundColor,
  })), { size: [160, 90], fit: "cover", frame: "0px", background: "rgba(0, 0, 0, 0)" });
  const firstWork = page.getByRole("article").filter({
    has: page.getByRole("heading", { name: "投影作品 1", exact: true }),
  });
  await firstWork.getByRole("button", { name: "下载", exact: true }).click();
  await firstWork.getByRole("button", { name: "正在下载…" }).waitFor();
  await page.waitForFunction(() => typeof window.finishSchematicDownload === "function");
  const download = await page.evaluate(() => {
    window.finishSchematicDownload();
    return window.schematicDownload;
  });
  assert.equal(download.id, "fixture");
  assert.equal(download.entry, "test_0");
  assert.equal(download.source, "pixelmap");
  await firstWork.getByRole("button", { name: "下载", exact: true }).waitFor();
  assert.equal(await page.getByText("投影已下载", { exact: true }).count(), 0);
  assert.equal(await page.getByRole("button", { name: "打开投影文件夹" }).count(), 0);
  await page.getByRole("button", { name: "下一页", exact: true }).click();
  await page.getByRole("heading", { name: "投影作品 21", exact: true }).waitFor();
  assert.equal(await page.getByRole("heading", { name: "投影作品 1", exact: true }).count(), 0);
  assert.ok(await page.getByRole("button", { name: "下一页", exact: true }).isDisabled());
  await shaderTab.click();
  await page.getByRole("button", { name: "投影", exact: true }).click();
  assert.ok(await warning.isVisible());
  await warning.getByRole("button", { name: "关闭", exact: true }).click();
  assert.ok(await page.getByRole("heading", { name: "投影作品 21", exact: true }).isVisible());
  await page.getByRole("button", { name: "上一页", exact: true }).click();
  await page.getByRole("heading", { name: "投影作品 1", exact: true }).waitFor();
  assert.deepEqual(await page.evaluate(() => window.catalogCalls), ["pixelmap_schematics"]);
} finally {
  await browser.close();
}
