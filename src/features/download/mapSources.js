export const MAP_COPYRIGHT_TITLE = "地图版权归原作者";
export const MAP_COPYRIGHT_BODY =
  "下载或使用前，请查看并遵守作者许可及站点规则。未经授权，不得转载、二次分发、商用或删除署名。如果遇到侵权内容，请停止使用。阅读这段提示不能代替许可，也不能自动免除责任。";
// 仅提供原站链接。作品和下载权限归各站点与作者，不采集页面、封面或分发文件。
export const MAP_SITES = [
  {
    id: "utcbbs", name: "UTCBBS", language: "中文",
    url: "https://bbs.mcutc.cn/resources/categories/5/",
    detail: "Java 版地图专区，收录城市建筑、冒险和跑酷地图。",
  },
  {
    id: "gamer", name: "巴哈姆特", language: "繁体中文",
    url: "https://forum.gamer.com.tw/B.php?bsn=18673",
    detail: "在 Minecraft 讨论区搜索「地圖」，查看作者发布的作品。",
  },
  {
    id: "planetminecraft", name: "Planet Minecraft", language: "英文",
    url: "https://www.planetminecraft.com/projects/",
    detail: "建筑与地形作品。请选择 Java 版世界存档，部分作品只提供投影。",
  },
  {
    id: "minecraftmaps", name: "Minecraft Maps", language: "英文",
    url: "https://www.minecraftmaps.com/",
    detail: "按玩法寻找冒险、跑酷、恐怖和解谜地图。",
  },
  {
    id: "ctm", name: "CTM Map Repository", language: "英文",
    url: "https://www.ctmrepository.com/browse.php",
    detail: "探索地牢、收集目标方块，完成纪念碑挑战。",
  },
  {
    id: "mcforum", name: "Minecraft Forum", language: "英文",
    url: "https://www.minecraftforum.net/forums/mapping-and-modding-java-edition/maps",
    detail: "Java 版经典地图与作者原帖，游玩前请核对游戏版本。",
  },
];
const PIXELMAP_SEARCH = "https://goto.pixelmap.cc/api/open/v1/maps/search";
function httpsUrl(value) {
  if (typeof value !== "string" || !value.startsWith("https://")) return;
  try {
    const url = new URL(value);
    if (url.username || url.password || url.protocol !== "https:") return;
    return url.toString();
  } catch {
    return;
  }
}
function text(value) {
  if (typeof value !== "string") return;
  const trimmed = value.trim();
  return trimmed || undefined;
}
function texts(value, take) {
  if (!Array.isArray(value)) return {};
  const items = value
    .filter((item) => typeof item === "string" && item.trim() !== "")
    .map((item) => item.trim());
  if (!items.length) return {};
  return { items: items.slice(0, take), count: items.length };
}
function pixelmapSlug(slug) {
  return /^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$/.test(slug) && slug.includes("_");
}
function pixelmapPage(url, slug) {
  const parsed = httpsUrl(url);
  if (parsed) {
    try {
      const page = new URL(parsed);
      if (page.hostname === "goto.pixelmap.cc") return page.toString();
    } catch {
      return;
    }
  }
  return pixelmapSlug(slug)
    ? `https://goto.pixelmap.cc/maps/${slug}`
    : undefined;
}
export function mapFromPixelmap(item) {
  if (!item || typeof item !== "object") return;
  const row = item;
  const title = text(row.title);
  if (!title) return;
  const slug = text(row.slug) ?? "";
  const slugOk = pixelmapSlug(slug);
  const pageUrl = pixelmapPage(row.url, slugOk ? slug : "");
  const id = slugOk ? slug : pageUrl;
  if (!id) return;
  const allowed = row.download_allowed === true && slugOk;
  const integrated = row.download_integrated === true;
  const action = allowed && integrated ? "file" : allowed ? "check" : "closed";
  const downloadNote =
    action === "closed"
      ? slugOk
        ? "作者未开放下载，接口没有给出文件"
        : "接口没有给出可用的地图标识"
      : undefined;
  const versions = texts(row.versions, 3);
  const categories = texts(row.categories, 4);
  return {
    id,
    title,
    summary: text(row.summary),
    author: text(row.author),
    previewUrl: httpsUrl(row.preview_image),
    pageUrl,
    source: "pixelmap",
    sourceLabel: "像素茶艺",
    action,
    downloadNote,
    versions: versions.items,
    versionCount: versions.count,
    categories: categories.items,
    views: typeof row.views === "number" ? row.views : undefined,
  };
}
export function normalizeMapPage(value, fallbackPage) {
  const row = value && typeof value === "object" ? value : {};
  const hits = Array.isArray(row.hits)
    ? row.hits.map(normalizeMapEntry).filter((entry) => !!entry)
    : Array.isArray(row.items)
      ? row.items.map(mapFromPixelmap).filter((entry) => !!entry)
      : [];
  const total = typeof row.total === "number" ? row.total : hits.length;
  const page = typeof row.page === "number" ? row.page : fallbackPage;
  const pageSize =
    typeof row.pageSize === "number"
      ? row.pageSize
      : typeof row.limit === "number"
        ? row.limit
        : 20;
  return { hits, total, page, pageSize };
}
function normalizeMapEntry(value) {
  if (!value || typeof value !== "object") return;
  const row = value;
  if (row.source === "pixelmap" && row.slug) return mapFromPixelmap(row);
  const title = text(row.title);
  const id = text(row.id);
  const source =
    row.source === "curseforge" || row.source === "pixelmap"
      ? row.source
      : undefined;
  if (!title || !id || !source) return mapFromPixelmap(row);
  const versions = texts(row.versions, 3);
  const categories = texts(row.categories, 4);
  return {
    id,
    title,
    summary: text(row.summary),
    author: text(row.author),
    previewUrl: httpsUrl(row.previewUrl),
    iconUrl: httpsUrl(row.iconUrl),
    pageUrl: httpsUrl(row.pageUrl),
    source,
    sourceLabel:
      text(row.sourceLabel) ??
      (source === "pixelmap" ? "像素茶艺" : "CurseForge"),
    action:
      row.action === "file" || row.action === "check" || row.action === "closed"
        ? row.action
        : row.action === "download"
          ? "file"
          : "closed",
    downloadNote: text(row.downloadNote) ?? text(row.download_note),
    versions: versions.items,
    versionCount:
      typeof row.versionCount === "number" ? row.versionCount : versions.count,
    categories: categories.items,
    views: typeof row.views === "number" ? row.views : undefined,
    downloads: typeof row.downloads === "number" ? row.downloads : undefined,
  };
}
export async function searchPixelmapInBrowser(query, page, version) {
  const url = new URL(PIXELMAP_SEARCH);
  const keyword = query.trim();
  if (keyword) url.searchParams.set("keyword", keyword);
  if (version.trim()) url.searchParams.set("version", version.trim());
  url.searchParams.set("page", String(page + 1));
  url.searchParams.set("limit", "20");
  url.searchParams.set("sort", "trend");
  const response = await fetch(url);
  if (!response.ok) throw new Error(`像素茶艺接口返回 HTTP ${response.status}`);
  return normalizeMapPage(await response.json(), page);
}
export function mapActionLabel(entry, desktop) {
  if (entry.action === "closed")
    return entry.downloadNote || "作者未开放下载，接口没有给出文件";
  if (!desktop) return "桌面版才能下载";
  return entry.action === "check" ? "下载" : "下载并安装";
}
export function mapStatusLabel(status) {
  if (status === "installed") return "已安装到存档";
  if (status === "downloaded") return "已下载，尚未安装到存档";
  return "没有完成";
}
export function versionLabel(entry) {
  const shown = entry.versions?.filter(Boolean) ?? [];
  if (!shown.length) return "";
  const count = entry.versionCount ?? shown.length;
  return count > shown.length
    ? `${shown.join("、")} 等 ${count} 个版本`
    : shown.join("、");
}
