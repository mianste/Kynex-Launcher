import { Converter } from "opencc-js/t2cn";

const CJK = /[\u3400-\u9fff]/;
const toSimplifiedChinese = Converter({ from: "t", to: "cn" });

const translations = [
  {
    match: ["sodium", "钠"],
    name: "钠",
    description: "提高游戏帧率，减少卡顿。",
    tags: ["性能优化", "客户端"],
    search: "Sodium",
  },
  {
    match: ["embeddium", "嵌入钠", "铷", "rubidium"],
    name: "Embeddium",
    description: "Forge / NeoForge 平台的 Sodium 高性能渲染移植版。",
    tags: ["性能优化", "客户端"],
    search: "Embeddium",
  },
  {
    match: ["iris-shaders", "iris", "iris shaders", "鸢尾", "光影加载器", "光影"],
    name: "Iris 光影",
    description: "兼容 Fabric / NeoForge 的光影加载器，可搭配 Sodium 使用。",
    tags: ["光影", "渲染"],
    search: "Iris Shaders",
    extraQueries: ["Oculus"],
  },
  {
    match: ["oculus", "眼眸", "奥库鲁斯"],
    name: "Oculus 光影",
    description: "Forge 平台的 Iris 光影加载器移植版。",
    tags: ["光影", "渲染"],
    search: "Oculus",
  },
  {
    match: ["lithium", "锂"],
    name: "锂",
    description: "优化游戏逻辑、方块与实体运算，减少服务器和客户端负载。",
    tags: ["性能优化", "通用"],
    search: "Lithium",
  },
  {
    match: ["indium", "铟"],
    name: "铟",
    description: "为 Sodium 补充 Fabric 渲染 API 兼容支持。",
    tags: ["渲染", "兼容"],
    search: "Indium",
  },
  {
    match: ["entityculling", "entity culling", "实体渲染机制优化", "实体剔除"],
    name: "实体渲染机制优化",
    description: "跳过不可见实体和方块实体的渲染，降低画面负载。",
    tags: ["性能优化", "客户端"],
    search: "Entity Culling",
  },
  {
    match: ["cloth-config", "cloth config", "cloth config api", "布料配置"],
    name: "布料配置 API",
    description: "为模组提供统一配置界面的常用前置库。",
    tags: ["前置", "配置"],
    search: "Cloth Config API",
  },
  {
    match: ["fabric-api", "fabric api", "fabric前置"],
    name: "Fabric API",
    description: "Fabric 模组常用的核心接口与运行前置。",
    tags: ["前置", "Fabric"],
    search: "Fabric API",
  },
  {
    match: ["modernfix", "modern fix", "现代化修复"],
    name: "现代化修复",
    description: "改善启动速度、内存占用并修复多项现代版本性能问题。",
    tags: ["性能优化", "通用"],
    search: "ModernFix",
  },
  {
    match: ["ferrite-core", "ferritecore", "铁氧体磁芯"],
    name: "铁氧体磁芯",
    description: "减少方块状态等数据占用的内存。",
    tags: ["内存优化", "通用"],
    search: "FerriteCore",
  },
  {
    match: ["immediatelyfast", "immediately fast", "立即加速"],
    name: "立即加速",
    description: "优化界面、粒子和实体等即时渲染路径。",
    tags: ["性能优化", "客户端"],
    search: "ImmediatelyFast",
  },
  {
    match: ["distanthorizons", "distant horizons", "遥远的地平线", "远景", "地平线"],
    name: "遥远的地平线",
    description: "使用 LOD 技术大幅提升可视距离并保持流畅帧率。",
    tags: ["渲染", "视距"],
    search: "Distant Horizons",
  },
  {
    match: ["jei", "just enough items", "物品管理器", "物品查询", "合成表"],
    name: "JEI 物品管理器",
    description: "查看物品、配方与用途的经典辅助模组。",
    tags: ["配方", "辅助"],
    search: "Just Enough Items",
    extraQueries: ["Roughly Enough Items", "EMI"],
  },
  {
    match: ["rei", "roughly enough items", "rei物品管理器"],
    name: "REI 物品管理器",
    description: "适用于 Fabric / Forge 的现代配方查询模组。",
    tags: ["配方", "辅助"],
    search: "Roughly Enough Items",
  },
  {
    match: ["emi"],
    name: "EMI",
    description: "支持配方树与快捷合成的现代物品配方查询模组。",
    tags: ["配方", "辅助"],
    search: "EMI",
  },
  {
    match: ["jade", "玉", "信息显示", "高亮显示"],
    name: "玉",
    description: "在准星指向方块或实体时显示实用信息。",
    tags: ["信息显示", "辅助"],
    search: "Jade",
    extraQueries: ["WTHIT"],
  },
  {
    match: ["appleskin", "apple skin", "苹果皮"],
    name: "苹果皮",
    description: "显示食物饱食度与隐藏的饱和度信息。",
    tags: ["界面", "辅助"],
    search: "AppleSkin",
  },
  {
    match: ["journeymap", "journey map", "旅行地图"],
    name: "旅行地图",
    description: "提供实时小地图、全屏地图和路径点功能。",
    tags: ["地图", "探索"],
    search: "JourneyMap",
  },
  {
    match: [
      "xaeros-minimap",
      "xaero's minimap",
      "xaero minimap",
      "xaero小地图",
      "小地图",
    ],
    name: "Xaero 的小地图",
    description: "轻量的实时小地图与路径点工具。",
    tags: ["地图", "客户端"],
    search: "Xaero's Minimap",
    extraQueries: ["JourneyMap"],
  },
  {
    match: ["xaeros-world-map", "xaero's world map", "xaero世界地图", "世界地图", "大地图"],
    name: "Xaero 的世界地图",
    description: "全屏查看已探索地形并与 Xaero 小地图联动。",
    tags: ["地图", "客户端"],
    search: "Xaero's World Map",
  },
  {
    match: ["the-twilight-forest", "twilight forest", "暮色森林"],
    name: "暮色森林",
    description: "添加暮色森林世界、迷宫和首领。",
    tags: ["冒险", "维度"],
    search: "Twilight Forest",
  },
  {
    match: ["create", "机械动力"],
    name: "机械动力",
    description: "添加齿轮、传动轴和自动生产机器。",
    tags: ["科技", "自动化"],
    search: "Create",
  },
  {
    match: ["botania", "植物魔法"],
    name: "植物魔法",
    description: "用花朵收集魔力，制作魔法装备和装置。",
    tags: ["魔法", "自动化"],
    search: "Botania",
  },
  {
    match: [
      "applied-energistics-2",
      "applied energistics 2",
      "ae2",
      "应用能源",
      "应用能源2",
    ],
    name: "应用能源 2",
    description: "提供数字化存储、网络管理与自动合成系统。",
    tags: ["科技", "存储"],
    search: "Applied Energistics 2",
  },
  {
    match: ["refined-storage", "refined storage", "精致存储", "rs"],
    name: "精致存储",
    description: "简洁易用的数字化物品与流体存储网络。",
    tags: ["科技", "存储"],
    search: "Refined Storage",
  },
  {
    match: ["farmers-delight", "farmer's delight", "农夫乐事"],
    name: "农夫乐事",
    description: "添加农作物、厨具和食物。",
    tags: ["农业", "食物"],
    search: "Farmer's Delight",
  },
  {
    match: ["waystones", "传送石碑", "指路石", "传送石"],
    name: "传送石碑",
    description: "放置并激活传送石碑，在世界与维度之间快速传送。",
    tags: ["传送", "探索"],
    search: "Waystones",
  },
  {
    match: ["sophisticated-backpacks", "sophisticated backpacks", "精妙背包"],
    name: "精妙背包",
    description: "支持多种功能升级的便携背包模组。",
    tags: ["背包", "存储"],
    search: "Sophisticated Backpacks",
  },
  {
    match: ["背包"],
    name: "背包",
    description: "各类便携背包与扩展存储模组。",
    tags: ["背包", "存储"],
    search: "Sophisticated Backpacks",
    extraQueries: ["backpack", "Traveler's Backpack"],
  },
  {
    match: ["touhou-little-maid", "touhou little maid", "车万女仆", "女仆"],
    name: "车万女仆",
    description: "以东方 Project 为主题的多功能女仆伙伴模组。",
    tags: ["伙伴", "冒险"],
    search: "Touhou Little Maid",
    extraQueries: ["LittleMaidMob"],
  },
  {
    match: ["ftb-ultimine", "ftb ultimine", "连锁", "连锁挖矿", "连锁挖掘", "连锁破坏", "连锁采矿"],
    name: "连锁破坏",
    description: "按住快捷键一次性挖掘整片相邻方块或矿脉。",
    tags: ["辅助", "采矿"],
    search: "FTB Ultimine",
    extraQueries: ["Vein Mining", "Ore Excavation"],
  },
  {
    match: ["timeless-and-classics-zero", "tacz", "永恒枪械", "永恒枪械工坊", "枪械"],
    name: "永恒枪械工坊：零",
    description: "高质量现代枪械与自定义枪包扩展模组。",
    tags: ["枪械", "战斗"],
    search: "Timeless and Classics Zero",
    extraQueries: ["gun"],
  },
  {
    match: ["litematica", "投影", "蓝图"],
    name: "投影 Litematica",
    description: "在游戏内显示建筑蓝图投影并支持材料统计。",
    tags: ["建筑", "客户端"],
    search: "Litematica",
  },
  {
    match: ["cataclysm", "l_ender's cataclysm", "灾变"],
    name: "L_Ender 的灾变",
    description: "添加大型地牢结构与高难度 Boss 战斗。",
    tags: ["冒险", "Boss"],
    search: "L_Ender's Cataclysm",
  },
  {
    match: ["ice-and-fire-dragons", "ice and fire", "冰与火", "冰火传说", "冰与火之歌"],
    name: "冰火传说",
    description: "添加龙族、神话生物与装备锻造体系。",
    tags: ["冒险", "生物"],
    search: "Ice and Fire",
  },
  {
    match: ["cobblemon", "方糖宝可梦", "宝可梦", "神奇宝贝", "精灵宝可梦"],
    name: "方糖宝可梦",
    description: "融入 Minecraft 原版画风的宝可梦收集与对战模组。",
    tags: ["冒险", "生物"],
    search: "Cobblemon",
    extraQueries: ["Pixelmon"],
  },
  {
    match: ["simple-voice-chat", "simple voice chat", "简单语音", "语音聊天", "语音"],
    name: "简单语音聊天",
    description: "支持近距离 3D 音效和群组通话的游戏内语音模组。",
    tags: ["联机", "社交"],
    search: "Simple Voice Chat",
  },
  {
    match: ["irons-spells-n-spellbooks", "iron's spells 'n spellbooks", "铁魔法", "铁的法术", "铁的法术与魔法书"],
    name: "铁的法术与魔法书",
    description: "经典 RPG 风格的法术、法杖与魔法书战斗系统。",
    tags: ["魔法", "冒险"],
    search: "Iron's Spells 'n Spellbooks",
  },
  {
    match: ["ars-nouveau", "ars nouveau", "新生魔艺"],
    name: "新生魔艺",
    description: "自定义法术组合、魔法生物与自动化的现代魔法模组。",
    tags: ["魔法", "自动化"],
    search: "Ars Nouveau",
  },
  {
    match: ["explorers-compass", "explorer's compass", "探索者罗盘", "探险家指南针"],
    name: "探险家指南针",
    description: "快速定位世界中的各类遗迹与建筑结构。",
    tags: ["探索", "工具"],
    search: "Explorer's Compass",
  },
  {
    match: ["natures-compass", "nature's compass", "自然罗盘", "生物群系指南针"],
    name: "自然罗盘",
    description: "搜索并指引前往任意生物群系的实用罗盘。",
    tags: ["探索", "工具"],
    search: "Nature's Compass",
  },
  {
    match: ["mouse-tweaks", "mouse tweaks", "鼠标手势", "鼠键"],
    name: "鼠标手势",
    description: "增强背包与容器中的滚轮和拖拽物品操作体验。",
    tags: ["辅助", "界面"],
    search: "Mouse Tweaks",
  },
  {
    match: ["inventory-profiles-next", "一键整理", "背包整理", "r键整理", "整理"],
    name: "一键背包整理",
    description: "自动整理背包与箱子、快捷补货与装备切换。",
    tags: ["辅助", "整理"],
    search: "Inventory Profiles Next",
    extraQueries: ["Inventory Tweaks"],
  },
  {
    match: ["corpse", "尸体", "墓碑", "死亡不掉落"],
    name: "尸体 / 墓碑",
    description: "玩家死亡后安全保留掉落物品，避免物品消失。",
    tags: ["生存", "辅助"],
    search: "Corpse",
    extraQueries: ["Gravestone"],
  },
  {
    match: ["curios", "饰品栏", "饰品"],
    name: "饰品栏 Curios",
    description: "为各类模组提供可扩展的饰品装备槽位前置。",
    tags: ["前置", "装备"],
    search: "Curios API",
    extraQueries: ["Trinkets"],
  },
  {
    match: ["storage-drawers", "储物抽屉", "抽屉"],
    name: "储物抽屉",
    description: "高容量可视化单品存储抽屉与收纳控制器。",
    tags: ["存储", "装饰"],
    search: "Storage Drawers",
    extraQueries: ["Functional Storage"],
  },
  {
    match: ["mekanism", "通用机械", "mek"],
    name: "通用机械",
    description: "涵盖能源、五倍矿物处理与高级机甲的大型科技模组。",
    tags: ["科技", "自动化"],
    search: "Mekanism",
  },
  {
    match: ["slashblade", "拔刀剑"],
    name: "拔刀剑",
    description: "添加可成长、附带连招与剑气的日式拔刀剑武器系统。",
    tags: ["战斗", "武器"],
    search: "SlashBlade",
  },
  {
    match: ["tinkers-construct", "tinkers construct", "匠魂", "匠魂2", "匠魂3"],
    name: "匠魂",
    description: "建造冶炼炉并自由组合部件打造专属工具与武器。",
    tags: ["工具", "科技"],
    search: "Tinkers' Construct",
  },
  {
    match: ["aether", "天境", "以太"],
    name: "天境",
    description: "经典浮空岛维度冒险模组，包含神殿、Boss 与独特装备。",
    tags: ["维度", "冒险"],
    search: "The Aether",
  },
  {
    match: ["quark", "夸克"],
    name: "夸克",
    description: "模块化的原版风格内容扩展与便捷特性合集。",
    tags: ["原版扩展", "装饰"],
    search: "Quark",
  },
  {
    match: ["supplementaries", "锦上添花", "补充"],
    name: "锦上添花",
    description: "丰富且贴合原版风格的装饰方块与实用小道具。",
    tags: ["装饰", "原版扩展"],
    search: "Supplementaries",
  },
  {
    match: ["draconic-evolution", "龙之研究", "龙之进化", "龙研"],
    name: "龙之进化 / 龙之研究",
    description: "超高能级的后期科技装备、反应堆与混沌守护者 Boss。",
    tags: ["科技", "后期"],
    search: "Draconic Evolution",
  },
  {
    match: ["avaritia", "无尽贪婪"],
    name: "无尽贪婪",
    description: "以终极合成与无尽装备著称的后期模组。",
    tags: ["后期", "装备"],
    search: "Avaritia",
  },
  {
    match: ["projecte", "等价交换"],
    name: "等价交换",
    description: "通过 EMC 能量实现物品转化与炼金装备。",
    tags: ["魔法", "科技"],
    search: "ProjectE",
  },
  {
    match: ["framedblocks", "伪装方块", "框架方块"],
    name: "框架方块",
    description: "可套用任意方块贴图的斜坡、楼梯与异形建筑方块。",
    tags: ["建筑", "装饰"],
    search: "FramedBlocks",
  },
  {
    match: ["lambdynamiclights", "动态光源", "动感光源"],
    name: "动态光源",
    description: "手持火把、发光物品或实体时实时照亮周围环境。",
    tags: ["渲染", "客户端"],
    search: "LambDynamicLights",
    extraQueries: ["Dynamic Lights"],
  },
  {
    match: ["continuity", "无缝玻璃", "连接纹理"],
    name: "连接纹理 Continuity",
    description: "支持玻璃等方块的无缝连接纹理与发光贴图。",
    tags: ["渲染", "客户端"],
    search: "Continuity",
  },
  {
    match: ["zoomify", "望远镜", "缩放", "放大镜"],
    name: "缩放 Zoomify",
    description: "可自定义平滑过渡与倍率的视角缩放工具。",
    tags: ["客户端", "辅助"],
    search: "Zoomify",
  },
  {
    match: ["freecam", "自由视角", "灵魂出窍"],
    name: "自由视角",
    description: "脱离角色自由移动镜头观察周围建筑与地形。",
    tags: ["客户端", "建筑"],
    search: "Freecam",
  },
  {
    match: ["replaymod", "回放", "录像"],
    name: "回放模组 Replay Mod",
    description: "录制游戏过程并自由编排运镜导出高清视频。",
    tags: ["客户端", "创作"],
    search: "Replay Mod",
  },
  {
    match: ["carry-on", "carry on", "搬运", "抱起"],
    name: "搬运 Carry On",
    description: "空手蹲下直接抱起箱子、刷怪笼与小型动物。",
    tags: ["生存", "辅助"],
    search: "Carry On",
  },
  {
    match: ["alexs-mobs", "alex's mobs", "alex的生物", "亚历克斯的生物"],
    name: "Alex 的生物",
    description: "添加数十种机制独特、动画精细的现实与幻想生物。",
    tags: ["生物", "冒险"],
    search: "Alex's Mobs",
  },
  {
    match: ["spark", "火花", "性能分析"],
    name: "spark 性能分析",
    description: "排查卡顿、分析帧率与服务端 TPS 占用的专业工具。",
    tags: ["性能优化", "工具"],
    search: "spark",
  },
  {
    match: ["clumps", "经验球合并", "经验合并"],
    name: "经验球合并",
    description: "将附近分散的经验球合并为一个，显著减少卡顿。",
    tags: ["性能优化", "通用"],
    search: "Clumps",
  },
  {
    match: ["controlling", "键位冲突", "按键冲突"],
    name: "键位冲突 Controlling",
    description: "在按键设置中快速搜索绑定并排查按键冲突。",
    tags: ["界面", "辅助"],
    search: "Controlling",
  },
  {
    match: ["furniture", "家具"],
    name: "家具",
    description: "丰富的室内外装饰与互动家具模组。",
    tags: ["建筑", "装饰"],
    search: "furniture",
    extraQueries: ["MrCrayfish's Furniture", "Macaw's Furniture"],
  },
  {
    match: ["immersive-aircraft", "沉浸式飞机", "飞机"],
    name: "沉浸式飞机",
    description: "制作双翼机、飞艇与旋翼机翱翔天际。",
    tags: ["载具", "探索"],
    search: "Immersive Aircraft",
  },
  {
    match: ["goety", "诡厄巫法"],
    name: "诡厄巫法",
    description: "围绕灵魂能量、黑魔法与仪式展开的暗黑魔法模组。",
    tags: ["魔法", "冒险"],
    search: "Goety",
  },
  {
    match: ["tweakeroo", "微调"],
    name: "微调 Tweakeroo",
    description: "面向生电与建筑玩家的客户端高频操作辅助工具集。",
    tags: ["客户端", "辅助"],
    search: "Tweakeroo",
  },
];

// Single-word English keywords work cleanly on both Modrinth and CurseForge searchFilter.
const keywordTranslations = [
  ["性能优化", "performance optimization"],
  ["内存优化", "memory"],
  ["世界生成", "worldgen"],
  ["生物群系", "biome"],
  ["信息显示", "hud"],
  ["血量显示", "health"],
  ["一键整理", "inventory"],
  ["小地图", "minimap"],
  ["传送门", "portal"],
  ["装饰品", "decoration"],
  ["光影", "shader"],
  ["地图", "map"],
  ["前置", "library"],
  ["配方", "recipe"],
  ["背包", "backpack"],
  ["存储", "storage"],
  ["储存", "storage"],
  ["科技", "tech"],
  ["魔法", "magic"],
  ["冒险", "adventure"],
  ["建筑", "building"],
  ["装饰", "decoration"],
  ["家具", "furniture"],
  ["生物", "mobs"],
  ["怪物", "mobs"],
  ["地形", "terrain"],
  ["农业", "farming"],
  ["食物", "food"],
  ["烹饪", "cooking"],
  ["传送", "teleport"],
  ["枪械", "gun"],
  ["武器", "weapon"],
  ["防具", "armor"],
  ["盔甲", "armor"],
  ["装备", "armor"],
  ["工具", "tools"],
  ["火车", "train"],
  ["铁路", "rails"],
  ["铁道", "rails"],
  ["蒸汽", "steam"],
  ["飞机", "aircraft"],
  ["载具", "vehicle"],
  ["地牢", "dungeon"],
  ["遗迹", "structure"],
  ["群系", "biome"],
  ["附魔", "enchantment"],
  ["音效", "sound"],
  ["声音", "sound"],
  ["语音", "voice"],
  ["界面", "ui"],
  ["血量", "health"],
  ["整理", "inventory"],
  ["矿石", "ore"],
  ["矿物", "ore"],
  ["砍树", "tree"],
  ["钓鱼", "fishing"],
  ["宠物", "pet"],
  ["坐骑", "mounts"],
  ["女仆", "maid"],
  ["优化", "optimization"],
  ["修复", "fix"],
  ["兼容", "compat"],
  ["附属", "addon"],
  ["拓展", "addon"],
  ["扩展", "addon"],
  ["自动化", "automation"],
  ["红石", "redstone"],
  ["能源", "energy"],
  ["电力", "energy"],
  ["光源", "lights"],
  ["动画", "animation"],
  ["物理", "physics"],
  ["真实", "realistic"],
  ["天气", "weather"],
  ["季节", "seasons"],
  ["睡眠", "sleep"],
  ["箱子", "chest"],
  ["指南", "guide"],
  ["罗盘", "compass"],
  ["材质", "texture"],
  ["像素", "pixel"],
  ["龙", "dragon"],
  ["枪", "gun"],
];

const normalize = (value) => {
  const text = String(value || "");
  return (CJK.test(text) ? toSimplifiedChinese(text) : text)
    .normalize("NFKC")
    .trim()
    .toLocaleLowerCase()
    .replace(/[\s_'’\-.：:()（）【】[\]「」!！?？,，、·~`]+/g, "");
};

const splitAliases = (value) => {
  const raw = String(value || "").trim();
  if (!raw) return [];
  const parts = new Set();
  for (const segment of raw.split(/[/|｜、]/)) {
    const cleaned = segment.trim();
    if (!cleaned) continue;
    parts.add(cleaned);
    const stripped = cleaned.replace(/[（(][^）)]*[）)]/g, "").trim();
    if (stripped && stripped !== cleaned) parts.add(stripped);
  }
  return [...parts];
};

const cleanEnglishQuery = (raw, fallbackSlug = "") => {
  const primary = String(raw || "").split(/[/|]/)[0] || "";
  const stripped = primary
    .replace(/\([^)]*\)/g, " ")
    .replace(/\[[^\]]*\]/g, " ")
    .replace(/[^\x20-\x7e]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (/[A-Za-z0-9]/.test(stripped)) return stripped;
  const slug = String(fallbackSlug || "")
    .replace(/[-_]+/g, " ")
    .trim();
  return /[A-Za-z0-9]/.test(slug) ? slug : "";
};

const isTightSubsequence = (needle, haystack) => {
  if (!needle || !haystack || needle.length < 2 || needle.length > haystack.length) {
    return -1;
  }
  let pos = 0;
  let first = -1;
  let gaps = 0;
  let prev = -1;
  for (let i = 0; i < needle.length; i += 1) {
    const found = haystack.indexOf(needle[i], pos);
    if (found === -1) return -1;
    if (first === -1) first = found;
    if (prev !== -1) gaps += found - prev - 1;
    prev = found;
    pos = found + 1;
  }
  // Reject very loose scattered matches across long titles.
  if (gaps > Math.max(4, needle.length * 2)) return -1;
  return first + gaps * 2;
};

let nameRows = [];
let searchEntries = [];
const names = new Map();
let namesPromise;

export function loadModNames() {
  return (namesPromise ??= import("./modNameIndex.json").then(async (module) => {
    nameRows = module.default;
    const builtEntries = [];
    const titles = new Map();
    const shouldYield =
      typeof window !== "undefined" && typeof requestAnimationFrame !== "undefined";
    const chunkSize = 2500;
    for (let i = 0; i < nameRows.length; i += 1) {
      const [cf, mr, zh, en, ids] = nameRows[i];
      const cfKey = cf ? normalize(cf) : "";
      const mrKey = mr ? normalize(mr) : "";
      if (cfKey) names.set(`curseforge:${cfKey}`, zh);
      if (mrKey) names.set(`modrinth:${mrKey}`, zh);
      if (ids) {
        for (const id of ids.split(";")) {
          if (id) names.set(`mod:${normalize(id)}`, zh);
        }
      }
      if (en) {
        const key = normalize(en);
        if (key) titles.set(key, titles.has(key) && titles.get(key) !== zh ? null : zh);
        const cleanEnKey = normalize(cleanEnglishQuery(en));
        if (cleanEnKey && cleanEnKey !== key) {
          titles.set(
            cleanEnKey,
            titles.has(cleanEnKey) && titles.get(cleanEnKey) !== zh ? null : zh,
          );
        }
      }
      const queryText = cleanEnglishQuery(en, mr || cf);
      if (zh && queryText) {
        const aliases = splitAliases(zh).map(normalize).filter(Boolean);
        builtEntries.push({
          zh,
          zhNorm: normalize(zh),
          aliases,
          en: queryText,
          enNorm: normalize(queryText),
          curseforge: cf,
          modrinth: mr,
          platformKeys: [cfKey, mrKey].filter(Boolean),
          hasPlatform: Boolean(cfKey || mrKey),
        });
      }
      if (shouldYield && i > 0 && i % chunkSize === 0) {
        await new Promise((resolve) => window.setTimeout(resolve, 0));
      }
    }
    searchEntries = builtEntries;
    for (const [key, zh] of titles) if (zh) names.set(`title:${key}`, zh);
  }));
}

export function localModName(ids = [], filename = "") {
  for (const id of ids) {
    const name = names.get(`mod:${normalize(id)}`);
    if (name) return name;
  }
  const slug = filename
    .replace(/\.jar(?:\.disabled)?$/i, "")
    .replace(/[-_+](?:v?\d).*$/, "");
  const key = normalize(slug);
  return (
    names.get(`mod:${key}`) ||
    names.get(`curseforge:${key}`) ||
    names.get(`modrinth:${key}`) ||
    ""
  );
}

function translateKeywords(value) {
  let expanded = value;
  for (const [chinese, english] of keywordTranslations) {
    if (expanded.includes(chinese)) {
      expanded = expanded.replaceAll(chinese, ` ${english} `);
    }
  }
  return expanded.replace(/\s+/g, " ").trim();
}

function scoreEntry(entry, normalizedQuery, tokens, isPureCjk) {
  let best = 0;
  for (let i = 0; i < entry.aliases.length; i += 1) {
    const alias = entry.aliases[i];
    const aliasPenalty = i === 0 ? 0 : 18;
    if (alias === normalizedQuery) {
      best = Math.max(best, 1000 - aliasPenalty);
    } else if (alias.startsWith(normalizedQuery)) {
      best = Math.max(
        best,
        780 - aliasPenalty - Math.min(180, (alias.length - normalizedQuery.length) * 14),
      );
    } else if (alias.includes(normalizedQuery)) {
      best = Math.max(
        best,
        580 - aliasPenalty - Math.min(180, (alias.length - normalizedQuery.length) * 12),
      );
    } else if (isPureCjk && normalizedQuery.length >= 2) {
      const gapPenalty = isTightSubsequence(normalizedQuery, alias);
      if (gapPenalty >= 0) {
        best = Math.max(best, 340 - aliasPenalty - Math.min(140, gapPenalty * 18));
      }
    }
  }
  if (tokens.length > 1) {
    const allInZh = tokens.every((t) => entry.zhNorm.includes(t) || entry.enNorm.includes(t));
    if (allInZh) {
      const tokenLength = tokens.reduce((sum, t) => sum + t.length, 0);
      best = Math.max(
        best,
        660 - Math.min(180, Math.max(0, entry.zhNorm.length - tokenLength) * 10),
      );
    }
  }
  if (!best) return 0;
  return best + (entry.hasPlatform ? 75 : 0);
}

function scoreCurated(entry, normalizedQuery, tokens, isPureCjk) {
  let best = 0;
  for (const candidate of entry.match) {
    const norm = normalize(candidate);
    if (!norm) continue;
    if (norm === normalizedQuery) best = Math.max(best, 1180);
    else if (norm.startsWith(normalizedQuery)) {
      best = Math.max(best, 920 - Math.min(160, (norm.length - normalizedQuery.length) * 14));
    } else if (norm.includes(normalizedQuery) && normalizedQuery.length >= 2) {
      best = Math.max(best, 720 - Math.min(160, (norm.length - normalizedQuery.length) * 12));
    } else if (isPureCjk && normalizedQuery.length >= 2) {
      const gapPenalty = isTightSubsequence(normalizedQuery, norm);
      if (gapPenalty >= 0) best = Math.max(best, 440 - Math.min(120, gapPenalty * 16));
    }
  }
  if (!best && tokens.length > 1) {
    const combined = `${normalize(entry.name)} ${normalize(entry.search)} ${entry.match.map(normalize).join(" ")}`;
    if (tokens.every((t) => combined.includes(t))) best = 760;
  }
  return best;
}

function buildSearchPlanSync(query, kind = "mod") {
  const originalQuery = String(query || "").trim();
  const matchedSlugs = new Map();
  const matchedTitles = new Set();
  if (!originalQuery) {
    return { originalQuery: "", isChinese: false, queries: [""], matchedSlugs, matchedTitles };
  }
  const isChinese = CJK.test(originalQuery);
  if (!isChinese) {
    return {
      originalQuery,
      isChinese: false,
      queries: [originalQuery],
      matchedSlugs,
      matchedTitles,
    };
  }

  const normalized = normalize(originalQuery);
  const simplifiedQuery = toSimplifiedChinese(originalQuery);
  const rawTokens = simplifiedQuery.split(/\s+/).filter(Boolean);
  const tokens = rawTokens.map(normalize).filter(Boolean);
  const isPureCjk = /^[\u3400-\u9fff]+$/.test(normalized);
  const queryPool = [];
  const seenQueries = new Set();

  const pushQuery = (candidate, priority) => {
    const clean = String(candidate || "").replace(/\s+/g, " ").trim();
    if (!clean) return;
    const key = clean.toLocaleLowerCase();
    if (seenQueries.has(key)) return;
    seenQueries.add(key);
    queryPool.push({ text: clean, priority });
  };

  // 1. Score curated popular mod aliases.
  const curatedHits = [];
  for (const entry of translations) {
    const score = scoreCurated(entry, normalized, tokens, isPureCjk);
    if (score > 0) curatedHits.push({ entry, score });
  }
  curatedHits.sort((a, b) => b.score - a.score);
  for (const { entry, score } of curatedHits.slice(0, 4)) {
    matchedTitles.add(normalize(entry.name));
    matchedTitles.add(normalize(entry.search));
    for (const alias of entry.match) {
      const slugNorm = normalize(alias);
      if (slugNorm && !CJK.test(alias)) {
        matchedSlugs.set(slugNorm, Math.max(matchedSlugs.get(slugNorm) || 0, score));
      }
    }
    // For shaders category searching "光影", prefer generic "shader" rather than mod loader "Iris Shaders".
    if (kind === "shader" && normalized === "光影") {
      pushQuery("shader", score + 50);
    } else {
      pushQuery(entry.search, score);
      if (entry.extraQueries && score >= 900) {
        entry.extraQueries.forEach((extra, idx) => pushQuery(extra, score - 90 - idx * 30));
      }
    }
  }

  // 2. Score the full 13k+ Chinese-English mod name index (fuzzy & multi-alias).
  const indexedHits = [];
  for (let i = 0; i < searchEntries.length; i += 1) {
    const entry = searchEntries[i];
    const score = scoreEntry(entry, normalized, tokens, isPureCjk);
    if (score > 0) indexedHits.push({ entry, score });
  }
  indexedHits.sort((a, b) => b.score - a.score);
  for (const { entry, score } of indexedHits.slice(0, 40)) {
    for (const slug of entry.platformKeys) {
      matchedSlugs.set(slug, Math.max(matchedSlugs.get(slug) || 0, score));
    }
    matchedTitles.add(entry.enNorm);
    matchedTitles.add(entry.zhNorm);
  }
  for (const { entry, score } of indexedHits.slice(0, 6)) {
    pushQuery(entry.en, score);
  }

  // 3. Mixed/multi-token Chinese translation (e.g., "机械动力 火车" -> "Create train", "家具" -> "furniture").
  if (rawTokens.length > 1) {
    const translatedTokens = rawTokens.map((token) => {
      if (!CJK.test(token)) return token;
      const tn = normalize(token);
      const exactCurated = translations.find((e) =>
        e.match.some((m) => normalize(m) === tn),
      );
      if (exactCurated) return exactCurated.search;
      const exactIndexed = searchEntries.find((e) => e.aliases.includes(tn));
      if (exactIndexed) return exactIndexed.en;
      return translateKeywords(token);
    });
    const combined = translatedTokens.join(" ").replace(/\s+/g, " ").trim();
    if (combined && !CJK.test(combined)) {
      pushQuery(combined, 950);
    }
  }

  const keywordExpanded = translateKeywords(simplifiedQuery);
  if (keywordExpanded && keywordExpanded !== simplifiedQuery && !CJK.test(keywordExpanded)) {
    const isExactKeyword = keywordTranslations.some(([zh]) => normalize(zh) === normalized);
    pushQuery(keywordExpanded, isExactKeyword ? 880 : 620);
  }

  queryPool.sort((a, b) => b.priority - a.priority);
  const queries = queryPool.slice(0, 3).map((item) => item.text);
  if (!queries.length) queries.push(keywordExpanded || originalQuery);

  const queriesBySource = {};
  if (["mod", "datapack"].includes(kind) && rawTokens.length === 1) {
    for (const source of ["curseforge", "modrinth"]) {
      const hit = indexedHits.find(
        ({ entry, score }) => entry[source] &&
          (entry.aliases.includes(normalized) || (score >= 780 && (curatedHits[0]?.score ?? 0) < 900)),
      );
      if (!hit) continue;
      const slugQuery = cleanEnglishQuery("", hit.entry[source]);
      if (slugQuery && normalize(slugQuery) !== normalize(queries[0])) {
        queriesBySource[source] = [slugQuery, ...queries.filter((query) => normalize(query) !== normalize(slugQuery))].slice(0, 3);
      }
    }
  }

  return {
    originalQuery,
    isChinese: true,
    queries,
    queriesBySource,
    matchedSlugs,
    matchedTitles,
  };
}

export function expandResourceQuery(query, kind = "mod") {
  return buildSearchPlanSync(query, kind).queries[0] || "";
}

export async function planResourceSearch(query, kind = "mod") {
  const value = String(query || "").trim();
  if (CJK.test(value)) {
    await loadModNames().catch(() => {});
  }
  return buildSearchPlanSync(value, kind);
}

export async function resolveResourceQuery(query, kind = "mod") {
  const plan = await planResourceSearch(query, kind);
  return plan.queries[0] || "";
}

export function localizeProject(project) {
  const slugNorm = normalize(project.slug);
  const titleNorm = normalize(project.title);
  const cleanTitleNorm = normalize(cleanEnglishQuery(project.title));
  const keys = [slugNorm, titleNorm, cleanTitleNorm].filter(Boolean);
  const entry = translations.find((candidate) =>
    candidate.match.some((alias) => keys.includes(normalize(alias))),
  );
  const source = project.source || "modrinth";
  const otherSource = source === "curseforge" ? "modrinth" : "curseforge";
  const indexed =
    project.project_type === "mod" || !project.project_type
      ? (slugNorm &&
          (names.get(`${source}:${slugNorm}`) ||
            names.get(`${otherSource}:${slugNorm}`) ||
            names.get(`mod:${slugNorm}`))) ||
        (titleNorm && names.get(`title:${titleNorm}`)) ||
        (cleanTitleNorm && names.get(`title:${cleanTitleNorm}`))
      : undefined;
  const aliases = splitAliases(indexed || entry?.name);
  const name = aliases[0] || project.title;
  return {
    name,
    aliases,
    originalName: name === project.title ? "" : project.title,
    description: entry?.description || project.description,
    originalDescription: entry ? project.description : "",
    tags: entry?.tags || [],
  };
}

export function rankResourceResults(projects, plan) {
  if (!Array.isArray(projects) || projects.length <= 1) return projects || [];
  if (!plan?.originalQuery) {
    return projects
      .slice()
      .sort((a, b) => (b.downloads || 0) - (a.downloads || 0) || String(a.title || "").localeCompare(String(b.title || "")));
  }

  const queryNorm = normalize(plan.originalQuery);
  const queryTokens = plan.originalQuery.split(/\s+/).map(normalize).filter(Boolean);
  const isPureCjk = /^[\u3400-\u9fff]+$/.test(queryNorm);
  const englishQueries = (plan.queries || []).map((q) => ({
    raw: q.toLocaleLowerCase(),
    norm: normalize(q),
    tokens: q.toLocaleLowerCase().split(/\s+/).filter(Boolean),
  }));

  const scored = projects.map((project, index) => {
    const localized = localizeProject(project);
    const zhName = localized.name || "";
    const zhAliases = (localized.aliases.length ? localized.aliases : splitAliases(zhName)).map(normalize).filter(Boolean);
    const zhNorm = normalize(zhName);
    const titleRaw = String(project.title || "").toLocaleLowerCase();
    const titleNorm = normalize(cleanEnglishQuery(project.title) || project.title);
    const slugNorm = normalize(project.slug);
    const descRaw = String(project.description || "").toLocaleLowerCase();

    let relevance = 0;

    // 1. Direct Chinese localized name match against the user's original query.
    if (plan.isChinese && queryNorm) {
      for (let i = 0; i < zhAliases.length; i += 1) {
        const alias = zhAliases[i];
        const penalty = i === 0 ? 0 : 25;
        if (alias === queryNorm) relevance = Math.max(relevance, 1300 - penalty);
        else if (alias.startsWith(queryNorm)) {
          relevance = Math.max(relevance, 960 - penalty - Math.min(180, (alias.length - queryNorm.length) * 12));
        } else if (alias.includes(queryNorm)) {
          relevance = Math.max(relevance, 740 - penalty - Math.min(160, (alias.length - queryNorm.length) * 10));
        } else if (isPureCjk && queryNorm.length >= 2) {
          const gap = isTightSubsequence(queryNorm, alias);
          if (gap >= 0) relevance = Math.max(relevance, 440 - penalty - Math.min(140, gap * 16));
        }
      }
      if (queryTokens.length > 1 && queryTokens.every((t) => zhNorm.includes(t) || titleNorm.includes(t))) {
        relevance = Math.max(relevance, 840);
      }
    }

    // 2. Local index slug match bonus (connects CF/MR slugs directly to Chinese hits).
    const slugHitScore = (slugNorm && plan.matchedSlugs?.get(slugNorm)) || 0;
    if (slugHitScore > 0) {
      relevance = Math.max(relevance, Math.min(1150, slugHitScore));
    }

    // 3. English title / slug match against translated (or direct English) queries.
    for (let i = 0; i < englishQueries.length; i += 1) {
      const q = englishQueries[i];
      if (!q.norm) continue;
      const tierPenalty = i * 210;
      if (titleNorm === q.norm || slugNorm === q.norm) {
        relevance = Math.max(relevance, 1080 - tierPenalty);
      } else if (titleNorm.startsWith(q.norm) || slugNorm.startsWith(q.norm)) {
        relevance = Math.max(
          relevance,
          760 - tierPenalty - Math.min(140, Math.max(0, titleNorm.length - q.norm.length) * 6),
        );
      } else if (titleRaw.includes(q.raw) || titleNorm.includes(q.norm) || slugNorm.includes(q.norm)) {
        relevance = Math.max(relevance, 560 - tierPenalty);
      } else if (q.tokens.length > 1 && q.tokens.every((t) => titleRaw.includes(t) || slugNorm.includes(t))) {
        relevance = Math.max(relevance, 520 - tierPenalty);
      } else if (q.tokens.length > 0 && q.tokens.every((t) => descRaw.includes(t))) {
        relevance = Math.max(relevance, 140 - Math.min(100, i * 40));
      }
    }

    // 4. Smooth logarithmic popularity tie-breaker so popular exact matches outrank obscure clones
    // without letting huge unrelated mods outrank exact title matches.
    const popularity = Math.log10(Math.max(10, Number(project.downloads) || 0)) * 32;
    return { project, score: relevance + popularity, index };
  });

  scored.sort(
    (a, b) =>
      b.score - a.score ||
      (b.project.downloads || 0) - (a.project.downloads || 0) ||
      a.index - b.index,
  );
  return scored.map((item) => item.project);
}
