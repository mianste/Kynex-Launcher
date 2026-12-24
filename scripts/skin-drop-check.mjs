// Run after pnpm build to exercise actual file drops in the bundled UI.
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { preview } from "vite";

const server = await preview({ preview: { host: "127.0.0.1", port: 0 } });
let browser;
try {
  browser = await chromium.launch({
    ...(process.env.KXL_BROWSER_PATH
      ? { executablePath: process.env.KXL_BROWSER_PATH }
      : process.platform === "win32" ? { channel: "msedge" } : {}),
  });
  const page = await browser.newPage({ viewport: { width: 1080, height: 720 } });
  const errors = [];
  page.on("pageerror", (error) => errors.push(error.message));
  page.setDefaultTimeout(10000);
  await page.goto(server.resolvedUrls.local[0] + "?nosplash=1#skin");
  await page.locator(".nav").waitFor();
  const start = page.locator(".changelog-modal").getByText("开始使用");
  if (await start.isVisible()) await start.click();
  await page.locator(".nav").getByRole("button", { name: "皮肤", exact: true }).click();
  await page.locator('[data-guide="skin-import"]').click();
  const zone = page.locator(".wardrobe-dropzone");
  const save = page.getByRole("button", { name: "保存并预览" });
  const ready = async (name) => {
    await page.waitForFunction(
      (name) => document.querySelector('[aria-label="皮肤名称"]')?.value === name,
      name,
    );
    assert.ok(await save.isEnabled());
    assert.equal(await page.locator(".drop-overlay,.wardrobe-drop-overlay").count(), 0);
    assert.equal(await page.locator(".wardrobe-import-sprite").count(), 1);
  };
  const steve = "src/assets/skins/steve.png";
  const alex = "src/assets/skins/alex.png";
  await zone.locator("b").drop({ files: steve });
  await ready("steve");
  await zone.drop({ files: alex });
  await ready("alex");
  await zone.drop({ files: { name: "无效.png", mimeType: "image/png", buffer: Buffer.from("invalid") } });
  await page.getByRole("alert").filter({ hasText: "只支持 PNG" }).waitFor();
  assert.ok(await save.isDisabled());
  await zone.drop({ files: [steve, alex] });
  await page.getByText("请一次拖入一张 PNG 皮肤").waitFor();
  await zone.drop({ files: alex });
  await ready("alex");
  await save.click();
  await page.getByRole("button", { name: "预览 alex" }).waitFor();
  await zone.waitFor({ state: "detached" });
  await page.locator(".wardrobe-stage").drop({ files: steve });
  await ready("steve");
  await page.getByLabel("上传 PNG 皮肤").setInputFiles(alex);
  await ready("alex");
  assert.deepEqual(errors, []);
  console.log("Skin drop, replacement, validation, save, stage and picker passed.");
} finally {
  await browser?.close();
  await server.close();
}
