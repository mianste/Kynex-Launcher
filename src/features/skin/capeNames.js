// 中文 Minecraft Wiki 的名称和活动译名，来源见 docs/REFERENCES.md。
// 仅用于展示。服务端和旧账号缓存可能使用不同的别名、空格和标点。
function aliasKey(name) {
  return name
    .toLowerCase()
    .replace(/^the\s+/, "")
    .replace(/[^a-z0-9]/g, "")
    .replace(/cape/g, "");
}

const names = new Map();
function register(label, ...aliases) {
  for (const alias of aliases) names.set(aliasKey(alias), label + "披风");
}

register("薄煎饼", "Pan", "Pancake");
register("迁移者", "Migrator", "Migration");
register("原版", "Vanilla", "One Vanilla");
register("普通", "Common");
register("创始人", "Founder", "Founder's");
register("进步骄傲", "Progress Pride", "Pride");
register("樱花", "Cherry Blossom");
register("追随者", "Follower", "Follower's", "TikTok");
register("紫色心形", "Purple Heart", "Twitch");
register(
  "15周年纪念",
  "15th Anniversary",
  "Minecraft 15th Anniversary",
  "15th",
);
register(
  "MCC 15周年",
  "MCC 15th Year",
  "MCC 15th Anniversary",
  "MCC 15th",
  "MCC",
);
register("Mojang办公室", "Mojang Office", "Office", "Mojang Office Party");
register("家园", "Home");
register("入侵", "Menace");
register("渴望", "Yearn");
register("铜", "Copper");
register("僵尸马", "Zombie Horse");
register("建造者", "Builder");
register("扭曲", "Twisted", "Warped");
register("英雄", "Hero");
register("极光", "Aurora");
register("雪傀儡", "Snow Golem", "Snowman");
register("飞扑", "Pounce");
register("冬日之翼", "Winter Wings");
register("冰冷肩甲", "Cold Shoulder");
register(
  "我的世界·实境探险",
  "Minecraft Experience",
  "Experience",
  "Villager Rescue",
);
register("月光小径", "Moonlight Trail", "Minecraft Experience Moonlight Trail");
register("工匠", "Crafter");
for (const year of [2011, 2012, 2013, 2015, 2016]) {
  register(
    `MINECON ${year}参与者`,
    `Minecon ${year}`,
    `Minecon ${year} Attendee`,
  );
}

register("卷轴冠军", "Scrolls", "Scrolls Champion", "Scrolls Championship");
register("钴", "Cobalt");
register("翻译者", "Translator", "Crowdin Translator");
register(
  "中文翻译者",
  "Translator Chinese",
  "Chinese Translator",
  "Crowdin Chinese Translator",
);
register(
  "日文翻译者",
  "Translator Japanese",
  "Japanese Translator",
  "Crowdin Japanese Translator",
);
register("Mojira管理者", "Moderator", "Mojira Moderator", "Mojira");
register("Realms地图制作者", "Mapmaker", "Realms Mapmaker", "Realms");
register(
  "旧版Mojang",
  "Mojang Classic",
  "Old Mojang",
  "Mojang Old",
  "Mojang 2010",
);
register("Mojang员工", "Mojang", "Mojang 2015");
register("Mojang工作室", "Mojang Studios", "Mojang 2021");
register("微软Xbox", "Microsoft Xbox", "Xbox");
register("4J工作室", "4J Studios");

register("培根", "Bacon", "Bacon Strip");
register(
  "一百万",
  "Millionth Sale",
  "Millionth Customer",
  "Millionth",
  "1 Million",
);
register("dB专属", "dB", "dannyBstyle");
register("雪傀儡（JulianClark专属）", "JulianClark");
register("cheapsh0t的", "cheapsh0t");
register("黑桃", "Spade", "MrMessiah");
register("海晶石", "Prismarine");
register("海龟", "Turtle");
register("生日", "Birthday");
register("情人节", "Valentine", "Valentine's", "Valentine's Day");
register("滨菊", "Oxeye", "Oxeye Daisy");
register("蓝图", "Blueprint", "Document");
register("测试", "Test");
register("嗅探兽", "Sniffer");
register("蜗牛", "Snail");
register("青蛙", "Frog");
register("ICU一号", "ICU 1");
register("ICU二号", "ICU 2");
register("2010圣诞节", "Christmas 2010", "Christmas");
register("新年", "New Year", "New Year 2011");
register("Xbox 1周岁", "Xbox 1st Birthday");

export function capeDisplayName(alias) {
  const name = alias?.trim() || "正版披风";
  if (/\p{Script=Han}/u.test(name)) return name;
  return names.get(aliasKey(name)) ?? name;
}
