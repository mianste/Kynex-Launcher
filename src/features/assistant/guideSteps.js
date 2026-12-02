export const GUIDE_STEPS = [
  {
    page: "home",
    target: "navigation-toggle",
    title: "顶部导航",
    text: "靠近刘海可临时切换导航，点击可收起或打开。",
  },
  {
    page: "home",
    selector: ".home-launch-controls",
    title: "进入游戏",
    text: "点启动箭头切换版本。左下角可编辑首页组件，点确定应用布局。",
  },
  {
    page: "library",
    selector: ".page-content .page-head",
    title: "管理版本",
    text: "在这里打开已安装的实例，查看模组、资源和存档。",
  },
  {
    page: "discover",
    target: "download-categories",
    section: "游戏本体",
    title: "下载游戏与资源",
    text: "选择游戏版本和加载器，也可以在这里搜索整合包和模组。",
  },
  {
    page: "workshop",
    selector: ".agent-panel .agent-controls",
    section: "overview",
    title: "整合包工坊（测试）",
    text: "从玩法模板开始，或选择已有实例进行维护。",
  },
  {
    page: "settings",
    section: "界面",
    selector: ".theme-choices",
    title: "切换主题",
    text: "在设置的「界面」里选择浅色、深色、跟随系统或自定义配色。",
  },
  {
    page: "home",
    selector: ".assistant-orb",
    title: "打开 AI 助手",
    text: "右下角机器人可以回答启动问题，也可以帮你分析游戏日志。",
  },
];

export const WORKSHOP_GUIDE_STEPS = [
  {
    page: "workshop",
    selector: ".agent-quick-entries",
    title: "三个快捷入口",
    text: "不想自己写的话，可以直接选现成的「玩法模板」、粘贴朋友发来的「分享码」，或者点「维护当前实例」来打理你已经装好的游戏。",
  },
  {
    page: "workshop",
    selector: ".agent-request",
    title: "说说你想玩啥",
    text: "在这儿写你想玩的版本和风格，比如轻量冒险、建筑养老，也可以直接点下面的小标签快速填入。",
  },
  {
    page: "workshop",
    selector: ".agent-composer-submit",
    title: "出清单、自动装好",
    text: "点「生成计划」让 AI 先配好清单给你看；把上面的自动搭建勾上，确认后就会自己装完，要是进不去游戏还会帮你最多修三次。",
  },
  {
    page: "workshop",
    selector: ".agent-history",
    title: "历史记录随时切",
    text: "以前做过的方案和维护记录都在这里，点一下就能接着看，不要的也能直接删（不会删你的游戏和存档）。",
  },
  {
    page: "workshop",
    selector: ".agent-detail",
    title: "看详情和用小工具",
    text: "点开任意一条任务，右边就能看模组清单和安装进度，还能给模组补中文、查哪个模组导致崩溃、升级版本，或者打包分享给朋友。",
  },
];
