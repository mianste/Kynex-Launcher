# 参考来源与署名

## 正版披风显示名

- 中文 Minecraft Wiki 贡献者的[披风](https://zh.minecraft.wiki/w/披风)和[月光小径](https://zh.minecraft.wiki/w/Minecraft_Experience%3A_Moonlight_Trail)条目（[CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/)），用于核对中文术语。
- [MCProfiles 正版披风目录](https://mcprofiles.me/capes/official)用于交叉核对英文别名，未引入其素材或数据库。未列出中文名的款式采用本项目暂译。映射见 `src/features/skin/capeNames.js`。

## 启动动画检索

- Tauri 官方 splashscreen 例子：https://github.com/tauri-apps/tauri/tree/dev/examples/splashscreen
- SVG 描边动画思路：https://github.com/moarwick/react-mt-svg-lines

仅参考窗口启动生命周期与 stroke-dashoffset 的通用方法；不引入这些项目的运行库，不复制其图形。棱晶 K 图形由用户提供；按用户要求以图像编辑生成透明背景版本，保留于 `src/assets/kxl-icon.png`。切面轮廓、裁切和时间编排在 `src/app/Splash.jsx` 与 `src/styles.css` 中独立编写。

## 真实接口与文档

- Tauri 2：https://v2.tauri.app/
- Mojang 官方版本清单：https://piston-meta.mojang.com/mc/game/version_manifest_v2.json
- Fabric 元数据：https://meta.fabricmc.net/
- Quilt 元数据：https://meta.quiltmc.org/
- Forge 官方 Maven：https://maven.minecraftforge.net/
- NeoForge 官方 Maven：https://maven.neoforged.net/releases/
- Forge 兼容版本列表使用 BMCLAPI 元数据：https://bmclapi2.bangbang93.com/
- Modrinth API：https://docs.modrinth.com/api/
- 像素茶艺地图站开放平台：https://goto.pixelmap.cc/maps/pixelmap_official_openplatform 。投影目录通过公开搜索和作品详情识别作者提供的投影文件，并保留原帖及作者信息。
- Microsoft 设备授权：https://learn.microsoft.com/en-us/entra/identity-platform/v2-oauth2-device-code
- authlib-injector：https://github.com/yushijinhun/authlib-injector

## 官方新闻

- 新闻内容来自 Minecraft.net 官方 RSS：https://www.minecraft.net/en-us/feeds/community-content/rss
- Mojang Launcher 新闻 JSON 仅作为官方 RSS 不可用时的备用源：https://launchercontent.mojang.com/v2/news.json
- 缺少封面时读取 Minecraft.net 原文的公开分享图片。新闻与图片版权归 Mojang、Microsoft 及各自权利人所有，仅在运行时访问官方来源。

## MineRadio 与音乐平台

- MineRadio：https://github.com/KD-CHL/Mineradio
- 仅参考其“本地播放器与平台入口并存”的产品思路。MineRadio 使用 GPL-3.0，KXL 的 Tauri/React 播放器、队列和界面均为独立实现，未复制其源代码、视觉资产或品牌表达。
- 网易云音乐：https://music.163.com/
- 根据用户最终要求，在线音乐仅保留网易云：二维码、账号、歌单、搜索及播放地址直接请求网易云官方域名；登录会话仅保存在操作系统凭据库，不回传前端或写入整合包，不保存平台密码。不再展示其他平台入口。

## DangoMusic 音乐界面

- 项目：https://github.com/Sorihiko/DangoMusic
- 作者：Sorihiko；许可：GPL-3.0。
- 参考用户要求的侧栏、歌单、歌曲列表与底部播放栏层级，播放器由 Tauri/React 独立完成。本轮用户给出的 JAR 路径已不存在，未重新检查或反编译该文件，也未复制其 Java/Kotlin 源码、着色器、图标、字体或音乐服务实现。

## 加载器配套组件

- [Fabric Resource Loader v1 文档](https://github.com/FabricMC/fabric-api/blob/26.4/fabric-resource-loader-v1/src/main/java/net/fabricmc/fabric/api/resource/v1/package-info.java)说明模组内置资源的显示规则。KXL 根据本机启动日志核对加载情况，无需复制 Fabric 的代码或资源。

- Fabric 官方安装说明：https://wiki.fabricmc.net/install
- Fabric API（Modrinth 项目 P7dR8mSH，Apache-2.0）：https://modrinth.com/mod/fabric-api/versions
- Quilted Fabric API / Quilt Standard Libraries（Modrinth 项目 qvIfYCYJ，Apache-2.0）：https://modrinth.com/mod/qsl/versions
- 参考 [PCL 的公开更新说明](https://github.com/Meloong-Git/PCL/discussions/4527) 中自动安装时获取 Fabric API 信息的行为。KXL 独立实现，不包含 PCL 代码或上述模组文件。
- 新建 Fabric/Quilt 实例时，KXL 分别通过 Modrinth 安装匹配版本的 Fabric API/QSL 及其依赖；旧实例在打开 Mod 页时检查本地 JAR 元数据并按需补齐。Forge/NeoForge 不添加不存在的通用必备 Mod。

下载的游戏文件、模组、运行库、官方安装器与 authlib-injector 各自遵循其权利人的许可，本源代码包不附送 Minecraft 游戏内容。

## 作者链接

产品：Kynex Launcher；缩写：KXL。作者：珂珂。
爱发电：https://afdian.com/a/keke_657

## 本次修订

- 皮肤查看器采用 MIT 许可的 skinview3d / skinview-utils：https://github.com/bs-community/skinview3d 。使用其 Three.js 模型、外层纹理、Slim、相机与动作实现；界面参考 NameMC 的简洁皮肤查看方式，不复制其站点脚本或皮肤作品。
- 国内镜像路由根据 BMCLAPI 文档：https://bmclapidoc.bangbang93.com/ 。游戏清单、客户端、资源与依赖优先镜像，失败退回官方；微软与 Xbox 认证不经过镜像。

- 官方皮肤流程参考：https://www.minecraft.net/en-us/article/what-is-minecraft-skin 。本次改为命名、模型选择、PNG 浏览、保存/保存并应用；不复制官方启动器资产。

## 白色亚克力与兼容格式修订

- UI 设计指导：https://github.com/anthropics/skills/tree/main/skills/frontend-design 。安装并按其设计计划、实现和截图复查流程重新排版；保留原默认背景。
- Windows 窗口区域：https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setwindowrgn 。外框抗锯齿修订清除 GDI 二值区域硬裁剪，保留透明窗口合成器的半透明边缘像素，避免原生裁剪与 CSS 圆角相交造成台阶。
- Modrinth 整合包标准：https://support.modrinth.com/en/articles/8802351-modrinth-modpack-format-mrpack 。按清单与 overrides 规范读写 MRPACK。
- 加载器官方图标的逐项来源在 `src/assets/loaders/SOURCES.json` 中列明，用于识别对应项目。
- 音乐网页适配器已被原生网易云适配器替换，不再加载或抓取整张音乐网页。
# 2026-10-27 设置、音乐与动效修订

- 使用用户提供的 Kynex Launcher Source.zip 为本次基线，保留其中的登录与主题修改。
- 音乐原生数据请求固定为网易云域名，不再创建子 WebView 或 iframe；付费、地区和登录限制由平台返回结果决定，不绕过限制。
- 版本配置下载使用官方 SHA-1 校验、缓存复用和有时限的源竞速，取消可中断网络等待。

## OptiFine 直接安装与 Forge 组合

- [OptiFine 官方下载表](https://optifine.net/downloads)：游戏版本、OptiFine 发行版以及推荐 Forge 版本的关系；不把所有 Forge 版本视为兼容。
- [BMCLAPI 文档](https://bmclapidoc.bangbang93.com/)：读取 OptiFine 版本元数据，使用公开的版本下载接口在启动器内取得安装器。
- 安装时重新验证游戏版本与已声明的 Forge 兼容版本；暂无发行版时显示空结果，不打开下载网页。Fabric、Quilt、NeoForge 不与 OptiFine 任意组合。

## 网易云扫码恢复

- [API Enhanced 的扫码检查适配](https://github.com/neteasecloudmusicapienhanced/api-enhanced/blob/main/module/login_qr_check.js) 与 [二维码密钥适配](https://github.com/neteasecloudmusicapienhanced/api-enhanced/blob/main/module/login_qr_key.js)：核对当前 type=3 参数及官方接口路径。仅参考请求协议，KXL 独立实现 Rust 会话隔离与 React 状态恢复，不使用公开代理服务器。
- 平台暂时异常或网络中断不会直接清除二维码；仅真正过期或用户刷新时结束当前二维码。登录已授权但歌单未返回时继续同步，避免误报扫码失败。

## 8821 官方验证修订

- 用户配合的真实扫码测试返回 8821，随后网页二维码请求返回 -462（网络环境风险）；不能以等待扫码 801 测试代替完整登录成功。
- [上游 8821 问题记录](https://github.com/chaunsin/netease-cloud-music/issues/26)：8821 与行为验证有关。KXL 不生成反作弊令牌、不伪造浏览器指纹或绕过验证。
- WEAPI 请求封装按 AES-CBC、RSA 公钥协议独立实现；[官方账号接口路径参考](https://github.com/neteasecloudmusicapienhanced/api-enhanced/blob/main/module/login_status.js)为 /api/w/nuser/account/get。
- 登录接口拒绝或要求验证时，在主窗口内加载网易云官方登录模块，由官方页面执行其验证流程。仅登录区域使用子 WebView；歌单、搜索和播放继续使用 KXL 原生界面，不恢复整页音乐网站。
- 官方登录页面没有启动器命令权限；所有 dispatch 仅接受 main WebView。导航限定网易域名，拒绝额外弹窗，主导航切换时关闭验证区域。

最终交互按用户要求保留原生二维码卡片：后台官方模块处理自己的登录 SDK 与授权，前端只显示其二维码图片及登录状态。只有平台确实要求人工验证时提供当前窗口内的验证步骤，不伪造或自动完成验证。正常歌单、歌曲和播放不展示整页网站。

Windows 凭据只保存必要的登录字段，使用系统凭据库的字节存储；后台网页的完整 Cookie 不回传前端、不写入源码包。图片显示统一采用 HTTPS 和 no-referrer。

## 标准音源与播放模式

- [上游标准音源参数](https://github.com/neteasecloudmusicapienhanced/api-enhanced/blob/master/module/song_url_v1.js)：核对 /api/song/enhance/player/url/v1 的 ids、level、encodeType 字段；KXL 独立请求 standard / mp3，不使用解锁音源服务。
- 真实 CDN 返回 403 时保留授权限制并显示中文提示，不将 HTML 当作音频，也不声称已修复平台拒绝。播放模式队列算法独立实现。

## 收藏音源与格式修复（2026-10-28）

通过真实对照定位到播放请求缺少 os=pc 平台字段，补齐后原 403 地址恢复有效音源。只在请求中声明桌面平台，不改变已保存账号会话。MP3 采用官方码率参数，FLAC 采用 lossless；按音频文件头确认实际格式。上游 [请求字段处理](https://github.com/neteasecloudmusicapienhanced/api-enhanced/blob/master/util/request.js) 与 [音源接口](https://github.com/neteasecloudmusicapienhanced/api-enhanced/blob/master/module/song_url.js) 仅用于核对协议；KXL 独立实现，不接入第三方解锁或公共代理。

## 投影文件管理

- 参考 [Litematica 使用说明](https://github.com/maruohon/litematica/wiki/Frequently-Asked-Questions#loading-a-schematic) 与 [Sakura-Ryoko 维护分支的配置定义](https://github.com/sakura-ryoko/litematica/blob/1.21.8/src/main/java/fi/dy/masa/litematica/config/Configs.java)，核对默认 `schematics` 目录、游戏内加载入口和自定义投影目录设置。启动器读取配置并管理本地文件。
- 投影预览按 [Litematica 方块容器](https://github.com/maruohon/litematica/tree/pre-rewrite/fabric/1.21.1-masa/src/main/java/fi/dy/masa/litematica/schematic/container) 和 [Sponge 投影规范](https://github.com/SpongePowered/Schematic-Specification) 核对数据布局，独立读取投影的方块坐标与状态。
- 方块外观按 [Fabric 方块模型文档](https://docs.fabricmc.net/develop/blocks/block-models) 解释 JSON 模型、状态和纹理。优先读取已安装的 Minecraft Java 客户端，缺少可读取的客户端时从 [Mojang 版本清单](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json) 记录的地址缓存并校验 1.21.11 客户端。Minecraft 模型和纹理用于本机预览，安装包只包含读取和绘制逻辑。
- 缺失的方块属性查 [Misode mcmeta 的 Java 原版方块注册表](https://github.com/misode/mcmeta#summary)（各 `<版本>-summary` 标签下的 `blocks/data.min.json`），例如省略轴向的原木沿 Y 轴。使用 `scripts/package-minecraft-preview-defaults.py` 把已核验的注册表精简为版本间的默认值变化。投影明确保存的属性始终优先，玩家的投影文件保持原样。
- 箱子、床、潜影盒和告示牌的方块实体预览参考 [AZO234 的 mc_schem_viewer](https://github.com/AZO234/mc_schem_viewer/blob/main/src/textures.js) 了解实体贴图的布局与双箱的拼接方向，结合 [Fabric 方块实体渲染文档](https://docs.fabricmc.net/develop/blocks/block-entity-renderer) 核对普通方块模型和实体外观的区别。KXL 独立实现静态几何，纹理仍取自 Minecraft Java 客户端。
- 实体坐标参考 [LitematicWebViewer 的区域解析](https://github.com/Gudu-Z/LitematicWebViewer/blob/main/src/litematica.js) 与 [Sponge v3 规范](https://github.com/SpongePowered/Schematic-Specification/blob/master/versions/schematic-3.md)。模型首次使用时从 [InventivetalentDev 的 Java 实体模型导出](https://github.com/InventivetalentDev/minecraft-entity-models) 下载固定修订并校验 SHA-1，原版贴图来自本机 Minecraft 客户端。启动器独立构建 Three.js 网格，安装包不附送游戏模型或纹理，投影内容在本机解析。
- 投影下载内置 [Block Library 的三份 CC0 原创建筑](https://blocklibrary.net/guides/original-builds.html#source-and-reuse) 的重新封装文件。这三份文件按作者公开的 [小屋](https://blocklibrary.net/guides/plans/cabin.json)、[凉亭](https://blocklibrary.net/guides/plans/pavilion.json) 和 [石桥](https://blocklibrary.net/guides/plans/bridge.json) 方块坐标及状态生成，保留作品署名。将三份公开 JSON 放进同一目录后，可以运行 `python scripts/package-block-library-schematics.py <目录>` 重新生成。清单记录内置文件的 SHA-256，供预览和保存前校验。

## Java 下载与加载器

- Forge 和 NeoForge 使用官方 Maven 目录和安装器校验文件，OptiFine 从发布页取得版本和 Forge 兼容信息。 [Forge Maven](https://maven.minecraftforge.net/)、[NeoForge Maven](https://maven.neoforged.net/releases/)、[OptiFine 下载](https://optifine.net/downloads)
- 资源搜索和文件版本按平台提供的分页及兼容性字段读取。用户填写的 CurseForge API 密钥只用于官方接口。 [Modrinth 接口](https://docs.modrinth.com/api/operations/searchprojects/)、[CurseForge 接口](https://docs.curseforge.com/rest-api/)

## 资源目录加载

- KXL 独立实现按筛选和页码缓存列表，图标与列表一起显示。慢来源后续返回时缓存该来源结果，当前列表保持稳定。

## 启动设置与参数（2026-11-28）

- 按用户验收反馈移除初始内存与默认直连服务器；“自定义版本信息”保留原设置名称，改为游戏进程窗口标题，使用 Windows EnumWindows / GetWindowThreadProcessId 定位本次游戏窗口，再通过有超时的 WM_SETTEXT 更新 Unicode 标题，不改游戏 JAR。接口参考 [Microsoft Win32 文档](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-sendmessagetimeoutw)。

## 用户提供的液态玻璃资料（2026-11-28）

参考用户提供的八份 YeMotion 液态玻璃资料包：第20期控件、第9期拟态动效、形变菜单、拖拽、搜索框、歌词播放器、8件套和透明边缘折射。署名画心人（simot0etf）与资料包注明的原作者。仅参考边缘厚度、局部折射、高光、胶囊形态及动作连续性，KXL 独立实现 CSS 材质与低分辨率静态位移图，不引入资料包的整屏 WebGL 引擎、歌曲、示例背景或品牌资源。群友来源的源码未直接复制。

页面转场与加载反馈另参考用户提供的「第八期 8个页面动效资料包」（PageMotion Pack，画心人，MIT）：采用双向转场、骨架占位和即时校验反馈的思路，未增加滑动删除等用户未要求的数据操作。

导航指示器的短暂融合参考用户提供的「融球效果资料包实验台」（画心人 / simot0etf），独立采用小区域 SVG 模糊与 Alpha 阈值合成，不过滤文字，也不运行常驻的融球模拟。

用户另提供「液态玻璃第二期详细资料包 LiquidGlass-Pack-v2」（画心人，MIT），参考局部法线折射、细亮边与开关/滑块形变的视觉原则。项目未引入其中的 TSX 或 GLSL 文件，交付仍为 Java、JavaScript 和 Python。

玻璃材质集中在设置中的“玻璃主题”，沿用原壁纸、强调色和节日配色。采用静态边缘位移图、局部背景模糊与 CSS 高光；长列表条目不逐行增加背景滤镜。主题单独保存透明度，切回其他主题保留原设置。字体适配按实际壁纸缩放、节日遮罩和面板叠色计算，转场结束后再次校准；静态背景即时更新，视频背景保留稳定阈值。

交互动效在既有转场上叠加短时的控件反馈：标签回弹、菜单文字进入、勾选描画、滑杆按压、图标悬停与按钮扫光。以 CSS 和短时 WAAPI 实现，连点中断旧水波，闲置时无新增循环；减少动态效果时保留可操作状态。节日判断、节日壁纸和装饰继续使用既有流程。

主题与强调色更换采用浏览器 View Transition 的短时快照淡入淡出。壁纸单独使用可衔接的背景层：图片解码、视频首帧就绪后才淡入，等待时保留当前背景与视频播放；过渡后释放旧层。节日开关不经过整页历史快照，上传图片留在当前页，首页切出时卸载旧首页组件。参考 [MDN View Transition 接口文档](https://developer.mozilla.org/en-US/docs/Web/API/Document/startViewTransition)，不引入额外动效运行库。聚焦提示以控件内反馈代替额外描边，保留键盘输入与导航。
