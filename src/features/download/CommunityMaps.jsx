import { useState } from "react";
import { ArrowUpRight, FolderOpen } from "lucide-react";
import { Badge, Button, Empty } from "../../components/ui";
import { api, desktop, external, pickFile } from "../../lib/bridge";
import { guarded } from "../../store";
import { MAP_SITES } from "./mapSources";

export function MapImport({ target }) {
  const [busy, setBusy] = useState(false);
  async function choose() {
    if (!desktop || !target || busy) return;
    setBusy(true);
    try {
      const path = await pickFile([{ name: "地图压缩包", extensions: ["zip", "rar", "7z"] }]);
      if (!path) return;
      await api("install_map", {
        id: target.id, source: "file", path,
        name: path.split(/[\\/]/).pop().replace(/\.(zip|rar|7z)$/i, ""),
      });
    } finally {
      setBusy(false);
    }
  }
  return (
    <Button disabled={!desktop || !target} busy={busy} onClick={() => guarded(choose)}>
      <FolderOpen size={15} />导入地图
    </Button>
  );
}


export function CommunityMaps({ query }) {
  const terms = query.trim().toLowerCase().split(/\s+/);
  const sites = MAP_SITES.filter(({ name, language, detail }) => {
    const text = [name, language, detail].join(" ").toLowerCase();
    return terms.every((term) => text.includes(term));
  });
  return (
    <section className="community-maps">
      <p className="muted">
        {desktop ? "在原站下载 Java 版地图后，点「导入地图」选择 ZIP、RAR 或 7z 文件。" : "网页预览 · 可打开原站，导入地图需要桌面版。"}
      </p>
      {sites.length ? (
        <div className="project-results" role="list" aria-label="地图站点">
          {sites.map(({ id, name, language, detail, url }) => (
            <article key={id} role="listitem" className="project-result-row">
              <div className="project-copy">
                <div className="project-title-line">
                  <h3>{name}</h3>
                  <Badge>{language}</Badge>
                </div>
                <p>{detail}</p>
              </div>
              <Button aria-label={`打开原站 ${name}`} onClick={() => guarded(() => external(url))}>
                打开原站<ArrowUpRight size={14} />
              </Button>
            </article>
          ))}
        </div>
      ) : <Empty title="没有匹配的站点" detail="试试站点名、中文、英文或跑酷等玩法。" />}
    </section>
  );
}
