import { describe, expect, it } from "vitest";
import {
  localizeProject,
  planResourceSearch,
  rankResourceResults,
  resolveResourceQuery,
} from "./modLocalization";

describe("Chinese mod search and ranking", () => {
  it("resolves slash-separated aliases, partial prefixes, and curated nicknames", async () => {
    expect(await resolveResourceQuery("传送石碑")).toBe("Waystones");
    expect(await resolveResourceQuery("指路石")).toBe("Waystones");
    expect(await resolveResourceQuery("传送石")).toBe("Waystones");
    expect(await resolveResourceQuery("龙之研究")).toBe("Draconic Evolution");
    expect(await resolveResourceQuery("龙研")).toBe("Draconic Evolution");
    expect(await resolveResourceQuery("精妙背包")).toBe("Sophisticated Backpacks");
    expect(await resolveResourceQuery("车万女仆")).toBe("Touhou Little Maid");
    expect(await resolveResourceQuery("铁魔法")).toBe("Iron's Spells 'n Spellbooks");
    expect(await resolveResourceQuery("遥远的地平线")).toBe("Distant Horizons");
  });

  it("expands broad Chinese queries into clean multi-query search plans", async () => {
    const chain = await planResourceSearch("连锁", "mod");
    expect(chain.isChinese).toBe(true);
    expect(chain.queries).toContain("FTB Ultimine");
    expect(chain.queries).toContain("Vein Mining");

    const createTrain = await planResourceSearch("机械动力 火车", "mod");
    expect(createTrain.queries).toContain("Create train");

    const shaderCategory = await planResourceSearch("光影", "shader");
    expect(shaderCategory.queries[0]).toBe("shader");
  });

  it("finds traditional names and uses each platform's own project identifier", async () => {
    const plan = await planResourceSearch("群巒傳說", "mod");
    expect(plan.queriesBySource.curseforge[0]).toBe("tfcraft");
    expect((plan.queriesBySource.modrinth ?? plan.queries)[0].toLowerCase()).toBe("terrafirmacraft");
    const alias = await planResourceSearch("指路石", "mod");
    const waystones = { slug: "waystones", title: "Waystones", source: "curseforge", project_type: "mod" };
    expect(localizeProject(waystones).name).toBe("传送石碑");
    expect(localizeProject(waystones).aliases).toContain("指路石");
    expect(rankResourceResults([{ title: "Unrelated", downloads: 1_000_000_000 }, waystones], alias)[0]).toBe(waystones);
  });

  it("ranks exact Chinese and English matches above higher-download unrelated mods", async () => {
    const plan = await planResourceSearch("机械动力", "mod");
    const ranked = rankResourceResults(
      [
        {
          slug: "xaeros-minimap",
          title: "Xaero's Minimap",
          description: "Create waypoints and explore the world.",
          downloads: 123_000_000,
          source: "modrinth",
          project_type: "mod",
        },
        {
          slug: "create-steam-n-rails",
          title: "Create: Steam 'n' Rails",
          description: "Trains for Create.",
          downloads: 13_000_000,
          source: "modrinth",
          project_type: "mod",
        },
        {
          slug: "create",
          title: "Create",
          description: "Building Tools and Aesthetic Technology",
          downloads: 28_000_000,
          source: "modrinth",
          project_type: "mod",
        },
      ],
      plan,
    );
    expect(ranked.map((item) => item.slug)).toEqual([
      "create",
      "create-steam-n-rails",
      "xaeros-minimap",
    ]);
  });

  it("localizes titles containing emoji or cross-source slugs", async () => {
    await planResourceSearch("玉", "mod");
    expect(
      localizeProject({
        slug: "jade",
        title: "Jade 🔍",
        description: "Shows block info",
        source: "modrinth",
        project_type: "mod",
      }).name,
    ).toBe("玉");
  });
});
