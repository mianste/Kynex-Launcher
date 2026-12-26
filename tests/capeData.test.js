import { it, expect } from "vitest";
import { capeFileFromData } from "../src/features/skin/cape";
import { capeDisplayName } from "../src/features/skin/capeNames";

it("localizes the wardrobe options while retaining distinct cape names", () => {
  const aliases = [
    "Moonlight Trail",
    "Snow Golem",
    "Menace",
    "Purple Heart",
    "Home",
    "Pan",
    "Mojang Cape (Classic)",
    "Bacon",
    "Millionth Sale",
    "dB",
    "JulianClark",
    "MINECON 2011",
    "Translator",
    "MINECON 2012",
    "Translator (Japanese)",
    "MINECON 2013",
    "Scrolls Champion",
    "Moderator",
    "Translator (Chinese)",
    "MINECON 2015",
    "Mojang",
    "MapMaker",
    "MrMessiah",
    "Cobalt",
    "Prismarine",
    "MINECON 2016",
    "Turtle",
    "Founder's",
    "Birthday",
    "Migrator",
    "Mojang Studios",
    "Valentine",
    "One Vanilla",
    "Cherry Blossom",
    "15th Anniversary",
    "Follower's",
    "MCC 15th Year",
    "Mojang Office",
    "Yearn",
    "Common",
    "Oxeye",
    "Copper",
    "Document",
    "Zombie Horse",
    "Builder",
    "Crafter",
    "Aurora",
    "Twisted",
    "Test",
    "Minecraft Experience",
    "Cold Shoulder",
    "Hero",
    "Pounce",
    "Winter Wings",
  ];
  const labels = aliases.map(capeDisplayName);
  expect(labels.slice(0, 6)).toEqual([
    "月光小径披风",
    "雪傀儡披风",
    "入侵披风",
    "紫色心形披风",
    "家园披风",
    "薄煎饼披风",
  ]);
  expect(new Set(labels).size).toBe(aliases.length);
  for (const label of labels) {
    expect(label).toMatch(/披风$/);
    expect(capeDisplayName(label)).toBe(label);
  }
});

it("handles cached alias variants and preserves unfamiliar names", () => {
  expect(capeDisplayName(" FOLLOWER’S Cape ")).toBe("追随者披风");
  expect(capeDisplayName("minecon_2016")).toBe("MINECON 2016参与者披风");
  expect(capeDisplayName("New Event")).toBe("New Event");
  expect(capeDisplayName("")).toBe("正版披风");
});
it("converts native PNG bytes without a CSP-blocked network request", async () => {
  const file = capeFileFromData("data:image/png;base64,iVBORw0KGgo=");
  expect(file.type).toBe("image/png");
  expect([...new Uint8Array(await file.arrayBuffer())]).toEqual([
    137, 80, 78, 71, 13, 10, 26, 10,
  ]);
  expect(() => capeFileFromData("https://example.com/cape.png")).toThrow();
});
