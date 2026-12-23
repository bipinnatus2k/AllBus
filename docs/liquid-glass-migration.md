# UI 迁移规范：Material 3 → iOS Liquid Glass（mochi-compose）

> **2026-11-23 后续清理（现状优先）**：M3 依赖与最后一批残留组件（Surface/Text/Icon/IconButton/Button/
> TabRow/Progress/Snackbar 及 Material icons）已全部移除；`AllBusTheme` 只叠 `MochiTheme`
> （动态色取系统 Monet 主色当种子），`AppScaffold` 改为非滚动 `MochiTitleBar` + 内容层且不再传
> `PaddingValues`。**2026-11-24 导航改用 `MochiNavHost` + `MochiNavigator`**（androidx.navigation 已移除，
> 路由见 `AppRoute.kt`，Tab 在根路由内保存状态，详情页走 Mochi 转场）。本文 §2.1、§四 #2/#3/#4 中
> "保留 MaterialTheme / M3 Scaffold / androidx NavHost" 等过渡期描述仅作历史记录，以代码与本节为准。

> **2026-12-23 组件库切到本地 fork（现状优先）**：依赖由 Maven Central `io.github.feice11:mochi-*:0.5.0`
> 改为 `settings.gradle.kts` 的 `includeBuild("../mochi-compose")` 置换坐标（本地 `mochi-compose` 的
> `dev-custom` 分支；版本目录 `mochi = "dev-custom"` 仅作占位，置换失效会解析失败而不是回退上游）。
> 导航随之迁到 Navigation 3 typed key：`AppRoute : NavKey`（`Weather` 实现 `MochiNavKey` 携带 `mochiSource`）、
> `rememberNavBackStack(AppRoute.Main)`、`MochiNavHost(backStack, entryProvider)`，条目 ViewModel 域交给
> `rememberViewModelStoreNavEntryDecorator`；`MochiNavigator`/`rememberMochiNavigator` 与 JSON 字符串路由已删除。
> 选择控件按 dev-custom 值模型迁移（`MochiTabItem<T>`、`MochiSegmentedItem`、泛型 `MochiDropdown`）。
> 上文 2026-11-24 注记与 §1.1/§1.3/§四 #4 中的 0.5.0 / MochiNavigator / 字符串路由描述仅作历史记录。

> 本文是决策与契约，不含实现代码。所有 mochi API 名称均已对照
> `D:/Project/kotlin/mochi-compose/mochi-compose/api/mochi-compose.api`（0.3.0 权威公开 API 清单）与
> mochi-compose 源码逐一核实；AllBus 现状均给出仓库内文件出处。
> 设计参照：工作区已定稿原型 `原型/AceBus.html`（下称“原型”）。

---

## 一、接入与版本

### 1.1 版本目录条目（`gradle/libs.versions.toml`）

```toml
[versions]
mochi = "0.3.0"

[libraries]
mochi-compose = { module = "io.github.feice11:mochi-compose", version.ref = "mochi" }
mochi-icons   = { module = "io.github.feice11:mochi-icons",   version.ref = "mochi" }
mochi-ios     = { module = "io.github.feice11:mochi-ios",     version.ref = "mochi" }
```

三条目按任务要求全部登记；**实际引入的只有 mochi-compose 与 mochi-icons**。mochi-ios 是可选 iOS 外观包
（mochi-ios.api:133-136，`MochiIosTheme`/`iosColorScheme`/`iosControlPalette`/`iosMaterials`），
AllBus 保持自有品牌配色，玻璃开关走主库的 `mochiGlassMaterials`（见 §二.4），
不引入 iOS 外观包；条目保留作后续预留。mochi-nothing 同理不引入。
安装坐标与按需拆分见 mochi 仓库 `README.zh-CN.md:34-46`（`io.github.feice11:mochi-compose:0.3.0` 等，发布在 Maven Central）。

### 1.2 依赖落点

| 模块 | 写法 | 理由 |
|---|---|---|
| `:core:designsystem` | `api(libs.mochi.compose)` + `api(libs.mochi.icons)` | designsystem 是全 App 的主题/组件地基（现状 `core/designsystem/build.gradle.kts:15-25` 已经 `api` 了 compose-bom/material3/ui，feature 全部经它传递 M3）；玻璃材质、backdrop、主题叠层都定义在这里，必须对上层 `api` 可见 |
| `:core:component` | 不自引 | `core/component/build.gradle.kts:29` 已 `implementation(project(":core:designsystem"))`，mochi 经 designsystem 传递可见；若未来组件库需脱离 designsystem 独立编译再补 `implementation` |
| 8 个 feature / `:app` | **一律不改 build 文件**（本规范对四个并行工作包的硬约束） | 经 designsystem `api` 传递 |

注意传递依赖：mochi-compose 对 `com.kyant:capsule` 是 `api`、对 `kyant backdrop` 与 `materialkolor` 是
`implementation`（mochi-compose/build.gradle.kts:44-56），对 `kotlinx.collections.immutable` 是 `api`
（同文件 ：52-53，"公开 API 里用到 ImmutableList"）。上层写 `MochiTabBar(items = ImmutableList<MochiTabItem>)`
等签名（MochiTabBar 源码 ui/feice/mochi/basic/MochiTabBar.kt:117-132）时可直接用
`toImmutableList()`，依赖已传递到位。

### 1.3 与宿主版本兼容的依据

| 维度 | mochi 0.3.0（库） | AllBus（宿主） | 结论 |
|---|---|---|---|
| Kotlin | 2.3.0（mochi 仓库 libs.versions.toml:3；应用接入指南 application-integration.md:142 同口径） | 2.4.20（AllBus libs.versions.toml:14） | Kotlin 二进制向前兼容：2.4 编译器消费 2.3 元数据安全 |
| AGP | 8.13.2（mochi libs.versions.toml:2） | 9.4.1（AllBus libs.versions.toml:10） | AGP 只影响库的构建产物（AAR），与宿主消费无关 |
| Compose BOM | 2025.04.01（mochi libs.versions.toml:4） | 2026.09.00（AllBus libs.versions.toml:31） | androidx.compose 各版本间保持二进制向后兼容；库 `api` 的 ui/graphics/foundation（mochi-compose/build.gradle.kts:45-47）以宿主较新 BOM 解析 |
| compileSdk | 36（mochi-compose/build.gradle.kts:14） | 37（app/build.gradle.kts:103） | 宿主高于库，无降级 |
| minSdk | 23（mochi-compose/build.gradle.kts:17） | 24（app/build.gradle.kts:117） | 宿主 ≥ 库 |
| KMP | 纯 Android，非 KMP（任务给定已核实事实） | 纯 Android | 方向安全 |

**AGSL/blur 能力阶梯**（决定玻璃实际效果，任务给定事实 + MochiGlass.kt:38-39 KDoc）：
Android 13+ 走 AGSL 全效果（折射/渗色/高光/投影）；Android 12 只剩系统模糊 + 面色矩阵；
12 以下（minSdk 24-30）按 `MochiGlass.fallback` 画纯色（MochiGlass.kt:50-54：Thick 深 `0xF02C2C2E`/浅 `0xF2F5F5F7`，
Regular 深 `0xE62C2C2E`/浅 `0xEBF5F5F7`）。AllBus minSdk 24 的含义：24-30 的设备天然得到纯色 fallback，
无需 App 侧再写分支。

---

## 二、主题栈

### 2.1 叠层顺序：MochiTheme 在外、MaterialTheme 在里

`AllBusTheme`（core/designsystem/theme/Theme.kt:74-97）公开签名
`AllBusTheme(isDarkTheme: Boolean = isSystemInDarkTheme(), isDynamicColor: Boolean = true, content)`
**保持不变**；内部改为两层叠加：

1. 外层 `MochiTheme(colors = …, textStyles = …, shapes = …, materials = …, systemBarAppearance = true, content = …)`
   ——两处重载均已核实存在：`MochiTheme(ThemeController,…)` 与
   `MochiTheme(MochiColorScheme, MochiTextStyles, MochiShapes, MochiMotionScheme, systemBarAppearance, MochiMaterials, MochiShadows, content)`
   （mochi-compose.api:3070-3071；参数名见 MochiTheme.kt 源码 41-49/103-110）。AllBus 用 **colors 重载**，
   不用 ThemeController/Monet（见 2.2）。
2. 内层保留现有 `MaterialTheme(colorScheme = myColorScheme, typography = AllBusTypography, content)`
   （Theme.kt:92-96 原样），让过渡期仍在的 M3 组件（ModalBottomSheet、Card、ListItem……直至各包迁移完成）继续可用。

`systemBarAppearance = true` 让 MochiTheme 接管系统栏图标对比（application-integration.md:98
"Status bar icon contrast → Handled by MochiTheme"）。配套决策：MainActivity 的
`enableEdgeToEdge()`（MainActivity.kt:13）换成 mochi 的 `mochiEnableEdgeToEdge()`
（mochi-compose.api:3110，ComponentActivity 扩展；作用见 application-integration.md:175：
状态/导航栏全透明并关闭系统对比遮罩），避免两套系统栏逻辑打架。

### 2.2 MochiColorScheme 与品牌色映射

mochi 的配色构造方式（MochiColorScheme.kt:23-28 KDoc + 76-87 源码）：整套换色用
`lightColorScheme(keyColor, style, contrastLevel)` / `darkColorScheme(...)`（种子色 + PaletteStyle，
mochi-compose.api:2662-2666），个别覆盖用 `MochiColorScheme.copy(...)`（mochi-compose.api:2616）。
`MochiColorScheme` 的 38 个槽位与 M3 同名（MochiColorScheme.kt:30-66：
primary/secondary/tertiary/error/background/surface/surfaceVariant/inverse*/outline/scrim/shadow/
surfaceBright/surfaceDim/surfaceContainerLowest…Highest），因此映射是机械的：

| MochiColorScheme 槽位 | 浅色 | 深色 | 出处 |
|---|---|---|---|
| primary | Blue40 `#1546F6` | Blue80 `#B8C3FF` | Theme.kt:47/:17；原型 `--blue-500`（AceBus.html:17）、深色品牌亮调 `--blue-300`（:21） |
| onPrimary | White | Blue20 | Theme.kt:48/:18 |
| primaryContainer / onPrimaryContainer | Blue90 / Blue10 | Blue30 / Blue90 | Theme.kt:49-51/:19-21 |
| secondary 族 | DarkBlue40 族 | DarkBlue80 族 | Theme.kt:52-56/:22-26 |
| tertiary / onTertiary / tertiaryContainer | Yellow40 / White / Yellow90 | Yellow80 / Yellow20 / Yellow30 | Theme.kt:57-60/:27-30；琥珀 `#FABD1B` = Yellow80（Color.kt:23），即原型 `--amber`（AceBus.html:24） |
| error 族 | Red40 族 | Red80 族 | Theme.kt:61-65/:31-35 |
| background / surface | 由种子派生后 `copy` 覆盖为原型蓝白底（≈`--bg-2 #F1F5FF` 一族，AceBus.html:52） | `copy` 覆盖为原型蓝黑底（`#040926`/`#0A1440`/`#071034` 一族，AceBus.html:85） | 见下 |
| surfaceContainerLowest…Highest | 分组卡底（玻璃关时的卡片底色），取原型 `--inner-bg rgba(255,255,255,.38)`（:69）等价不透明色 | 原型 `--inner-bg rgba(255,255,255,.06)`（:102） | mochi 分组体系读这些槽位（MochiDefaults.kt:47/87 `groupedBackground()`/`groupedContainer()`） |
| onSurface / onSurfaceVariant | `--ink #0B1330` / `--ink-2`（AceBus.html:56-57） | `--ink #EDF0FF` / `--ink-2`（:89-90） | |
| outline / outlineVariant | 非玻璃描边取原型 `--glass-brd` 等价色（浅 .72 白、深 .16 白，:62/:95） | 同左 | 玻璃开着时描边由玻璃管线自己画，不用这组 |

**构造决策**：`lightColorScheme(keyColor = 品牌蓝, style = PaletteStyle.Vibrant)` +
`darkColorScheme(keyColor = 同种子)`，再 `copy()` 覆盖上表中的 background/surface 族与
onSurface 族。`isDynamicColor=true` 时（Theme.kt:80-90 现状逻辑保留）M3 层继续用 Material You 动态色；
Mochi 层种子色取动态方案的 primary（动态色关闭时取 Blue40），保证两套主题主色一致。
`PaletteStyle` 档位（TonalSpot/Expressive/Vibrant/Content/Fidelity/Neutral，MochiColorScheme.kt:70）
初选 Vibrant，金标准出图后允许 A 包微调，映射表槽位不变。

**语义色不进 scheme**（见 §四.14）：Color.kt:46-51 的 Orange40/Orange80、RoadNormal/RoadBusy/RoadBlock
保持顶层 val 原样使用，不映射进 MochiColorScheme，玻璃/材质系统不碰它们。

### 2.3 MochiTextStyles：由 AllBusTypography 派生 + 数字 tabular-nums

`MochiTextStyles` 共 20 个 TextStyle 槽位（mochi-compose.api:3000，含
largeTitle/navTitle/subhead/footnote/display*/headline*/title*/body*/body/label*），
`defaultTextStyles()`（api:3052）。决策：`textStyles = AllBusTypography 按名映射成 MochiTextStyles`
（titleMedium→titleMedium、bodyLarge→bodyLarge……同名对应；M3 没有的 largeTitle/navTitle/subhead/footnote
槽位按 iOS 语义用最近的 AllBus 档位派生），**Mochi 组件与 AllBus 文案共用一套字号**。

**tabular-nums 事实澄清与决策**：Type.kt:9-10 的 KDoc 写了"到站倒计时/时刻数字用等宽，避免跳动"，
但经全仓 grep（`tnum|VariantNumeral|FontFeatureSettings` 于 core/feature 目录）**当前没有任何一处真正设置**。
本次迁移把它落实为契约：所有时刻/倒计时/距离等数字样式
（`fontFeatureSettings = "tnum"` 写入对应 TextStyle），并同步进 MochiTextStyles 的对应槽位；
对应原型的 `font-variant-numeric:tabular-nums`（AceBus.html:296/420/426/461/648/650 等）。

### 2.4 MochiMaterials 三档玻璃 ↔ AceBus 材质参数

玻璃开关是一条开关：`materials = mochiGlassMaterials(...) ↔ MochiMaterials()`（全 null = 纯色，默认值，
MochiMaterials.kt:44-48 与 LocalMochiMaterials 默认值处）。`mochiGlassMaterials(glass, menu, scrollEdge)`
签名与默认值已核实（MochiGlass.kt:74-85；mochi-compose.api:2750）：
glass 默认 `MochiGlassDefaults.Regular`、menu 默认 `MochiGlassDefaults.Thick`、scrollEdge 默认
`MochiScrollEdge.Default`；它把 glass 填进 bar/control/sheet，把 menu 填进 menu/alert。

| AceBus 材质（原型参数） | mochi 落点 | 说明 |
|---|---|---|
| regular：blur 22px + saturate 160%，浅 `rgba(255,255,255,.34/.50)`、深 `rgba(18,26,66,.30/.44)`（AceBus.html:28-31/:59/:60/:92/:93） | `MochiGlassDefaults.Regular`（style=Regular，MochiGlass.kt:60-62） | mochi 不提供逐项调参（MochiGlass.kt:30-31"这里只选样式和染色，不提供逐项调参"）；其 AGSL 管线按玻璃短边连续变化，blur 数值是库内配方，**原型数值只作验收参照，不作配置项** |
| thick：blur 34px，浅 `.66`、深 `.58`（AceBus.html:29/:61/:94） | `MochiGlassDefaults.Thick`（MochiGlass.kt:64-65） | mochi Thick=12pt 模糊、饱和度翻倍（MochiGlass.kt:19-23），与原型"更实的菜单/弹层"意图一致 |
| 小件（.34 薄面，region-chip/icon-btn 等，AceBus.html:240-275） | `Regular` 同档（mochi 面色随玻璃尺寸自适应） | 原型把"小件"单独设档；mochi 里尺寸自适应，无需第三档 |
| 顶栏滚动后切厚（AceBus.html:221-230） | **不用"切档"实现**，用 `MochiScrollEdge.Default`（blur 16dp + fill 0.78/0.72，MochiMaterials.kt:77-104）：内容滚进栏下后整条栏变成均匀模糊 + 底色 + 硬边细线 | 这是 mochi 顶栏的 iOS 27 滚动边缘效果（MochiTitleBar 走 backgroundProgress 驱动，MochiTitleBar.kt 源码 KDoc）；"滚动换材质"是 CSS 原型的近似手法，mochi 有原生对应物，不引入每帧换档 |
| 强调玻璃（原型的蓝色主按钮底，AceBus.html:594-600） | `MochiButtonStyle.ProminentGlass`（mochi-compose.api MochiButton 行 :244；样式开关见 application-integration.md:22），或 `MochiGlass(tint = Blue40)`（MochiGlass.kt:32-33 染色语义；`MochiGlassDefaults.TintedBlue` 是系统蓝示例，:68） | 玻璃关时 ProminentGlass 自动回退实心（application-integration.md:22），主按钮语义不丢 |
| 深浅自适应 | `MochiGlass.adaptive = true`（默认，MochiGlass.kt:34-36：按背后亮度 250ms 采样翻转明暗，内容色 180ms 跟换） | 不写每屏深浅分支 |

### 2.5 MochiShapes 圆角体系

`MochiShapes` 九槽全为 Kyant/Capsule 连续曲率（MochiShapes.kt:12-26）：
extraSmall 4 / small 8 / medium 12 / large 16 / largeIncreased 20 / extraLarge 28 /
extraLargeIncreased 32 / extraExtraLarge 48 / full=MochiCapsule（api:2992-2993 `defaultShapes()`）。
映射原型形状规则（AceBus.html:32-35：交互=999 胶囊、容器=28、内部组=18）：

| 原型 | mochi 槽位 |
|---|---|
| `--r-capsule:999px`（交互元素：dock、chip、按钮、顶栏胶囊） | `full`（MochiCapsule） |
| `--r-panel:28px`（容器：面板/弹层/卡片） | `extraLarge`（28dp，数值完全一致） |
| `--r-inner:18px`（内部组：行、焦点卡、刻度行） | 槽位表没有 18：**决策统一落 `largeIncreased`（20dp）**，禁止散落 `RoundedCornerShape(18.dp)`；列表行实际圆角以 `MochiListDefaults.SectionCorner`（starter 用例 MochiAppStarter.kt:99）等库内常量优先 |

`shapes = defaultShapes()` 即满足上表（默认值就是上述数值），AllBus **不重定义 MochiShapes**；
M3 层继续无 Shapes 定制（现状即如此，Theme.kt:92-96 未传 shape）。

### 2.6 mochiGlassMaterials 开关位置

- **默认关**。mochi 的接线规范要求"玻璃开前先告知成本"（llms.txt:66
  "Ask before turning glass on: it costs power"；application-integration.md:69 要求在 MochiDialog 里说明功耗后由用户确认）。
- 落点：**设置屏新增"液态玻璃"开关**。数据层键位落 `core/datastore` 的 `SettingsStore`
  （core/datastore/src/main/kotlin/io/allbus/core/datastore/SettingsStore.kt:26，Preferences DataStore，
  键名常量集中在其 companion :111-116——新增液态玻璃 boolean 键与 Flow 访问器，A 包实现）；
  app 侧 `MainActivity` 经 Koin 读该流（SettingsStore 已注册 `single { SettingsStore(androidContext()) }`，
  app/src/main/kotlin/io/allbus/di/AppModule.kt:74）collect 成玻璃入参传入 `AllBusTheme`
  （生产调用点唯一：MainActivity.kt:16，其余命中全为 @Preview）。设置 UI（SettingsViewModel 上抛 +
  开关渲染）归 D 包，数据层与 app 接线归 A 包，接口契约为"键名 + Flow 签名"（§六）。
  `AllBusTheme` 参数化（新增内部参数，公开签名不变）→
  `materials = if (glassOn) mochiGlassMaterials() else MochiMaterials()`。
- 关闭玻璃时一切组件必须仍是完整可用形态（fallback 纯色 + 分组卡底），这是 D 包 settings 迁移的验收项之一。
- **禁止**在 feature 页面出现 `if (glass)` 分支（application-integration.md:41/68 的主题一次接线原则）；
  页面层需要"整块不用玻璃"时用 `MochiMaterialsScope(MochiMaterials()) { … }`（mochi-compose.api:2841）。

### 2.7 深浅双态与 AceBus 光场的 Compose 落地

- 原型深色背景 `#040926/#0A1440/#071034` + 三团 84-104s 漂移光场（AceBus.html:83-116/:138-155），
  浅色为 `#D9E5FF/#F1F5FF/#E7EEFF` + 蓝琥珀光斑（:50-82）。
- **决策：光场静态化**。漂移动画与仓库性能基线冲突（178b7a4"动画全移除排查性能"；
  AllBusNavHost.kt:57-59 注释），迁移不新增全局无限动画。落地：designsystem 提供
  `AllBusLightField()` composable —— 两三层 radial/linear 渐变（颜色取上表原型值，随深浅切换），
  画在根级 backdrop 来源层的最底部（见 §三.2），玻璃因此有可折射的背景。
- 原型的噪点 grain 层（`mix-blend-mode:overlay`，AceBus.html:157-160）**不迁移**：
  Compose 侧 BlendMode overlay 全屏成本高，由玻璃面色/描边高光补偿质感。
- 深浅切换沿用 `isDarkTheme` 单一入参（Theme.kt:76）；预览与截图金标准一律浅/深双态
  （现行仓库惯例：81fea35"组件库与详情屏全量补齐 IDE 预览(浅/深双态)"）。

---

## 三、backdrop 布线契约（四包共同遵守）

### 3.1 mochi 的机制（已核实）

- `rememberMochiBackdrop(background: Color = MochiDefaults.groupedBackground())` 建 `MochiBackdrop`
  （MochiBackdrop.kt:56-74）；`background` 是录进来源的底色，**必须等于页面底色**
  （:52-55 KDoc"应等于页面底色"），否则模糊露底。
- `Modifier.mochiBackdropSource(backdrop)` 把一块内容登记为玻璃的取样来源（:77-81）。
- `LocalMochiBackdrop provides backdrop`（:130-131，默认 null）供浮在内容上的玻璃兄弟组件取值；
  **玻璃不能画在来源里面**（会采样到自己，:42 KDoc），栏与内容必须是兄弟、栏画在后面。
- 来源取不到时玻璃按材质 fallback 画纯色（:129-131）——即：**没布线不崩，只是没有玻璃感**。
- 官方接线示例即 MochiBackdrop.kt:30-40 KDoc 的 `Box { PageContent(Modifier.mochiBackdropSource(backdrop)); CompositionLocalProvider(LocalMochiBackdrop provides backdrop) { MochiTabBar(…) } }`。
- 性能护栏：来源正文每帧只录一次（RecordOnce，MochiBackdrop.kt:84-118），AllBus 根级单来源不会产生 2^N 重放。

### 3.2 AllBus 根级布线（A 包实现，其余包只消费）

1. **designsystem 新增 `AllBusGlassBackdrop`**（包装 composable）：
   建 `rememberMochiBackdrop(background = AllBus 主题页面底色)`，
   `CompositionLocalProvider(LocalMochiBackdrop provides backdrop)` 后输出
   `Box { 内容槽（glass 来源层） ; 玻璃层槽 }` 两个兄弟槽位。
   它是全 App **唯一**的 backdrop 源；禁止在任何 feature/组件内部再建第二个
   `rememberMochiBackdrop`（例外见 3.4 的顶栏懒录）。
2. **MainActivity**（app 模块，A 包）：`mochiEnableEdgeToEdge()` +
   `AllBusTheme { AllBusGlassBackdrop { AllBusNavHost() } }`
   （MainActivity.kt:15-19 现结构只加一层）。
3. **AllBusNavHost**（A 包）：根 `Box`（AllBusNavHost.kt）内，
   `MochiNavHost(...)` 外层包 `Modifier.mochiBackdropSource(backdrop)` 并在最底部放
   `AllBusLightField()`（§二.7）——光场必须在来源层内，玻璃才取样得到；
   底部 `MochiTabBar`（替代 FloatingTabBar，AllBusDockBar 包装）保持现有
   "NavHost 之后绘制"的兄弟顺序，从 `LocalMochiBackdrop.current` 取 backdrop
   （MochiTabBar 的 backdrop 参数默认值即 `LocalMochiBackdrop.current`，MochiTabBar.kt:131）。
4. **屏幕内容全透明化**（布线成立的前提）：来源层里任何不透明底色都会挡住光场。
   各屏 `AppScaffold` 的 `containerColor`（现默认 `MaterialTheme.colorScheme.background`，
   AppScaffold.kt:99）改为透明、`ContextualTopAppBar` 的 `containerColor = surface.copy(alpha=0.98f)`
   （AppScaffold.kt:49）撤除，底色与玻璃统一由根层负责。此改动在 A 包完成
   AppScaffold/ContextualTopAppBar 内部化改造时一并落地，**不改两者的公开签名**。

### 3.3 组件层消费规则（B/C/D 遵守）

- 玻璃组件一律 `backdrop = LocalMochiBackdrop.current`（或省略让组件默认取值，如 MochiTabBar）；
  **禁止**自建 backdrop、禁止把 `MochiBackdrop` 当参数层层手传。
- 页面内容的玻璃卡用 designsystem 的 `AllBusGlassSurface` 包装（A 包提供）：玻璃开时 =
  `MochiGlassSurface(style=Regular, backdrop=LocalMochiBackdrop.current)`（api:1554，参数：
  Modifier/MochiGlass/MochiBackdrop/Dp/InteractionSource/Alignment/content）；
  玻璃关时 = `MochiListCard` 同视觉的实心分组卡。这是唯一允许判断玻璃状态的地方，
  集中在 designsystem，页面无分支（§2.6 原则）。
- WebView 例外条款（本次不触发，但要写进契约）：全仓 grep 未发现 feature/core 使用 WebView，
  一旦未来页面内嵌 WebView，按 application-integration.md:21：WebView 必须留在
  `mochiBackdropSource` 之外，用页面快照作来源，否则 Vulkan 设备渲染线程崩溃。

### 3.4 顶栏的懒录 backdrop

`MochiTitleBar`/`MochiLargeTitleScaffold` 等标题脚手架的按钮玻璃走
`rememberMochiBarBackdrop()`（MochiBackdrop.kt:120-127：控制玻璃关时返回 null 不多录一层）；
用法是"列表加 `Modifier.mochiBackdropSource(它)`、MochiTitleBar 传 `backdrop = 它`"（KDoc :120-124）。
A 包在 AppScaffold 内部化改造时把这条接好；B/C/D 迁移顶栏时**只调 AppScaffold/ContextualTopAppBar
既有签名**，不直接触碰这条布线。

---

## 四、M3 → mochi 组件映射表

**总原则**：下表"目标组件"全部在 mochi-compose.api 中核实存在（行号随表）；
目标组件的布局微调要点按原型 §2.5/§2.6 的形状与节奏。签名兼容项是并行迁移的安全带，优先级最高。

### A 包（组件库 + 导航）

| # | 现状组件 / 文件 | 目标组件（已核实） | 布局微调要点 |
|---|---|---|---|
| 1 | `FloatingTabBar`（core/component/floatingtabbar/FloatingTabBar.kt，vendored 上游 io.github.elyesmasour:floatingTabBar）+ `rememberFloatingTabBarScrollConnection`（AllBusNavHost.kt:33-34/:91/:208-282） | `MochiTabBar`（api:1141；签名 selectedIndex/onSelect/items:ImmutableList<MochiTabItem>/scrollBehavior/onReselect/search/accessory/material=MochiTheme.materials.bar/backdrop=LocalMochiBackdrop.current，MochiTabBar.kt:117-132） | iOS 26 浮起胶囊玻璃 dock；`MochiTabItem(label, icon, selectedIcon, badge)`（MochiTabBarDefaults.kt:43-48）。4 个 Tab 全部作为普通 item（含 search），**不用** search/accessory 槽位改导航语义。滚动隐藏由 `rememberMochiTabBarScrollBehavior()`（api:1137）下滚收成小胶囊替代 rememberFloatingTabBarScrollConnection。`onReselect = null`（保持现行为，不加回顶）。material 参数默认取主题 bar 材质，勿写死。vendored FloatingTabBar 与其豁免目录 **保留不删**（detekt 排除 `**/floatingtabbar/**`，QualityConventionPlugin.kt:56），新代码全量过 detekt/ktlint |
| 2 | `AppScaffold`（core/component/layout/AppScaffold.kt:83-114，签名保持） | 内部换骨：`M3 Scaffold` 保留骨架（现有调用点 20+ 处不动），`ContextualTopAppBar` 分支换玻璃顶栏；containerColor 默认透明（§3.2.4） | 公开签名逐参数不变（title/navigationIcon/actions/topBar/bottomBar/snackBarHost/floatingActionButton/…）；FAB 保留 M3（RouteDetailScreen.kt 刷新 FAB 等），玻璃化属于后续，不在本期 |
| 3 | `ContextualTopAppBar`（AppScaffold.kt:38-79；`containerColor = surface.copy(alpha=0.98f)` :49；large=true 走 LargeTopAppBar） | compact → `MochiTitleBar`（api:2279；title/subtitle/navigationIcon/actions/background/barHeight/titleProgress/backgroundProgress/backdrop，MochiTitleBar.kt 源码 ：17-60）；large → `MochiLargeTitleScaffold` 族（api:2045-2048 有 Large/LazyLarge/Compact/LazyCompact 四件） | 顶栏玻璃 + 滚动边缘模糊（§2.4 第 4 行）；`backgroundProgress` 接列表滚动（`MochiScrollEdgeDefaults.progress`，api:2164-2166，ScrollState/LazyListState/LazyGridState 三重载）；返回钮用 `MochiBackButton`（api:2037）时它自动登记 navId,在 MochiNavHost 内直接 pop;AllBus 已改用 MochiNavHost（见 #4） |
| 4 | androidx.navigation `NavHost`（原 AllBusNavHost.kt，已删除依赖） | **改用 MochiNavHost + MochiNavigator**（2026-11-24 用户指令）：根路由 `AppRoute.Main` 承载 4 Tab（不压栈，SaveableStateHolder 保存各 Tab 状态），详情页以 `AppRoute` JSON 字符串路由 push/pop；每路由值一份 ViewModelStore，线路/站点详情参数经 Koin `parametersOf` 注入；`allbus://station/{stopId}` 由 MainActivity 解析并在 `onNewIntent` 续接 | Mochi 导航自带 iOS 侧推/预测性返回转场，替代原 `Enter/ExitTransition.None` 基线与 type-safe androidx routes；返回栈由 `rememberMochiNavigator` 跨重建保存；androidx.navigation-compose 依赖已移除 |
| 5 | `AppListItem`（core/component/list/AppListItem.kt:48-59，ConstraintLayout，8 槽位） | 内部玻璃化 + 双轨：**AppListItem 保留自研容器、只做玻璃语境适配（改读主题槽位/透明底，不换库组件）**——它独有的 overlineContent/secondTrailingContent/thirdTrailingContent/endContent 槽位在 `MochiListRow`（api:1980；全参 title/subtitle/value/leading/trailing/chevron/checked/loading/enabled/destructive/colors/titleTrailing/status/leadingStyle/leadingSize，MochiListRow.kt:105-126 源码已核实）**没有对应槽位，特别是没有 overline**；不使用这些独有槽位的调用点才可换 `MochiListRow` 坐进 `MochiListCard`（api:1962）/`MochiListSection`（api:1963）。AppListItem 公开签名保持 | 行高与内边距跟 iOS 26 度量（application-integration.md:27 "MochiListRow for settings and key/value rows (iOS 26 metrics)"）；哪些调用点换行按 §四 #9 的 overline 判定执行 |
| 6 | `SearchTextField`/`QuarkTextField`（core/component/text/SearchTextField.kt:27） | `MochiSearchBar`（api:874；query/onQueryChange/placeholder="搜索"/cancelText/onSearch/onCancel，源码已核实） | 在 core/component 提供 AllBus 搜索壳（保持 QuarkTextField 签名兼容或新增并行组件，由 A 定），placeholder/cancel 文案走资源；样式为 iOS 搜索胶囊玻璃关时实心 |
| 7 | `AppIcon`（core/component/image/AppIcon.kt）/各处 Material Icons | `MochiIonicon(name, …)`（mochi-icons.api:38）+ `rememberMochiIonicon`（:40）；名称检索用 `MochiIonicons.search`（application-integration.md:92） | 新组件（dock/顶栏）一律 MochiIonicon；存量屏迁移时各包在自有文件内顺手替换。**具体 Ionicons 名称串不在此表臆造**：以 `MochiIonicons.search` 实测为准（home/notifications/settings/search/back/heart/refresh 七个语义各选 outline/filled 成对），核对结果记录在各包 PR |

### B 包（主页 feature/home/**）

| # | 现状组件 / 文件 | 目标组件（已核实） | 布局微调要点 |
|---|---|---|---|
| 8 | `HomeScreen` 内 `Scaffold` + `TopAppBarDefaults.exitUntilCollapsedScrollBehavior()`（HomeScreen.kt:102-108）+ `HomeTopCollapseBar` | `MochiLazyLargeTitleScaffold`（api:2048；title/navigationIcon/actions/onRefresh 等，starter 用例 MochiAppStarter.kt:94/113-141） | 大标题首页（原型 hero 无卡片包裹直排在光场上，AceBus.html:287-313）；三个面板（附近/收藏/历史，HomeScreen.kt:117-151）按"面板=玻璃卡"重排为 `AllBusGlassSurface`/`MochiListCard`；列表底部避让 80dp（listBottomSpacing，HomeScreen.kt:62）保留 |
| 9 | `HomeRowListItem`/`RouteRowItem`/`StopRowItem`（HomeRowItems.kt:145/169/204）与 `RouteListItem`/`StopListItem`/`RealtimeStatus`（PaneListItem.kt:81/159/189）——**在用户未提交改动之上继续**（git status: 两文件 M） | **overline 判定（全仓 grep 核实）**：`RouteListItem`（PaneListItem.kt:94）与 `StopListItem`（:173）传 `overlineContent`（线路名/站名，titleMedium），而 `MochiListRow` 无 overline 槽（MochiListRow.kt:105-126）→ 这两行**保留自研 `AppListItem` 容器**、走 A 包 #5 的玻璃语境适配；**禁止**为塞进 MochiListRow 把 overline 降级并入 subtitle/leading，也禁止自创包装组件，否则线路名/站名内容回归。不传 overline 的 `RouteRowItem`/`StopRowItem`/`HomeRowListItem`（HomeRowItems.kt，grep 无 overlineContent 命中）行主体换 `MochiListRow`（api:1980）；组卡换 `MochiListCard`（api:1962，自带 animateHeight）；拖动/追加场景沿用现有行偏移 key 方案（dea626a 修复勿回退） | 行内实时徽标语义不动；换行型的 `value` 槽放时刻/距离（tabular-nums，§2.3）；`loading = true` 时 MochiListRow 自带行尾加载位（源码签名） |
| 10 | `HomeDetailScaffold`（Nearby/Favorite/History 详情壳，HomeDetailScaffold.kt:119 `ModalBottomSheet` + :209 `CircularProgressIndicator`） | 弹层壳 → `MochiSheet`（见 #16 通用行）；加载 → `MochiActivityIndicator`（api:637；modifier/size=20dp/color/reveal，MochiIndicators.kt:44-50） | 详情页列表避让 dock；分页 append 语义不动（HomeDetailPagingSpec 覆盖） |
| 11 | `home/screenshotTest`（HomePreviewScreenshotTest.kt） | 三套截图照常（§七.4） | 迁移完成跑 record 任务重录金标准并随代码提交 |

### C 包（详情屏族 feature/routedetail、stationdetail、notices、alert）

| # | 现状组件 / 文件 | 目标组件（已核实） | 布局微调要点 |
|---|---|---|---|
| 12 | `RouteDetailScreen` 的 `AppScaffold`（RouteDetailScreen.kt:94-112）+ 底部三键栏 + 刷新 FAB | 顶栏走 #2 的玻璃化结果（签名不变）；底部三键栏换 `MochiGlassCapsule`（api:1487；backdrop/Modifier/MochiGlass/Alignment/content）或 `MochiGlassGroup`（api:1500）承载三个动作 | 三键栏是浮在内容上的玻璃胶囊（原型 dock/操作行同款，AceBus.html:476-488/:584-600）；FAB 暂留 M3（A 包决策） |
| 13 | `ScheduleSheet`（ScheduleSheet.kt:42 `ModalBottomSheet`） | `MochiSheet`（见 #16） | 时刻表弹层半屏档（`rememberMochiSheetState(detents)`，MochiSheet.kt:112-115） |
| 14 | `StopTimeline`（designsystem/semantic/StopTimeline.kt:120）、`ArrivalBadge`（ArrivalBadge.kt:71）、`stopRealtimeViews`/`RealtimeStateView`（StopRealtimeView.kt:21，Components.kt:138）——在 glass 语境下 | **不换库组件，只做玻璃语境适配（改动所有权归 A 包，见 §六）**：`ArrivalBadgeSpec` 的琥珀语义（Color.kt:23，原型 `.badge.hl`，AceBus.html:422-433）原样保留；StopTimeline 的轴线/站点圆点颜色改读主题 ink/outline 槽位以适配透明底；路况三色 RoadNormal/RoadBusy/RoadBlock（Color.kt:49-51）**保留原值**，在玻璃卡上直接使用 | 语义色禁入玻璃染色（tint）系统；选中站橙 Orange40/80（Color.kt:47-48）同上。时间轴行圆点与文字对比度按深浅双态金标准验收（semantic 属 designsystem 金标准示范模块的覆盖范围，docs/screenshot-testing.md:11） |
| 15 | `StationDetailScreen` 的 `PullToRefreshBox`（StationDetailScreen.kt:98，全仓唯一一处） | `MochiRefreshIndicator`（api:809）+ `rememberMochiRefreshState(overscrollEffect, listState, onRefresh)`（api:811，MochiPullRefresh.kt:92-96）+ `Modifier.mochiRefreshHold`（api:810） | 根级必须已包 `ProvideMochiOverscroll`（api:1842，A 包地基职责；llms.txt:10 baseline）；LazyList 场景必传 listState（MochiPullRefresh.kt:87-90 KDoc 明确）；刷新指示器贴列表上沿（源码 ：154-156） |
| 16 | **通用行**：`ModalBottomSheet` → `MochiSheet`（HomeDetailScaffold.kt:119、ScheduleSheet.kt:42、RouteDetailScreen.kt:270） | `MochiSheet(state, modifier, onDismiss, color, grabber, hideNavigationBar, navigator = null, content: ColumnScope)`（MochiSheet.kt:169-177）+ `rememberMochiSheetState()`（:112-115）+ `MochiSheetHeader`/`MochiSheetContent`/`MochiSheetScaffold`（MochiSheet.kt:602/632/689；api:956-958） | **已核实：navigator 参数默认 null，单页弹层不需要 mochi navigator**（MochiSheet.kt:176）；只有"弹层内多页"才需要自建 navigator 传入（application-integration.md:33-34），AllBus 三个弹层均为单页 → navigator 不传。注意 KDoc :149"iOS 的底部面板（sheet），不做玻璃"：面板本体是 `MochiDefaults.sheetBackground()` 实色（MochiDefaults.kt:64），不追求玻璃面板；页面根可加 `Modifier.mochiSheetBackdrop(state)` 获得 iOS 卡片堆叠退后效果（MochiSheet.kt:118-146），按屏可选 |
| 17 | `AlertConfigBottomDialogContent`（feature/alert/AlertConfigBottomSheet.kt:34-41，home 与 routedetail 两处调用） | **公开签名逐参数保持**（routeName/stopName/stops/leadMinuteOptions/onConfirm/onDismiss）；内部：`DropdownMenu`/`DropdownMenuItem`（:63-76）→ `MochiDropdown`（api:561；expanded/onExpandedChange/items:ImmutableList<MochiItem>/onItemClick(Int)，源码已核实；`MochiItem(label, destructive, icon)` 见 MochiDropdownDefaults.kt:148-152）；`FilterChip`（:87-92）→ `MochiChip`（api:336；label/selected/onClick/showCheck/leadingIcon，源码已核实） | 两处弹层壳（B 包 HomeDetailScaffold、C 包 RouteDetailScreen）各自换 `MochiSheet`，内容组件签名不动即两包解耦；`MochiDropdown` 需要 `toImmutableList()`（§1.2） |

### D 包（搜索 / 设置 / 关于）

| # | 现状组件 / 文件 | 目标组件（已核实） | 布局微调要点 |
|---|---|---|---|
| 18 | `SearchScreen`：`QuarkTextField`（SearchScreen.kt:96，经 #6 的壳）+ `LinearProgressIndicator`（:106）+ `LazyColumn`（:112）+ `AppScaffold`（:94） | 搜索框 → `MochiSearchBar`（api:874）；进行中 → `MochiActivityIndicator`（api:637）；列表行 → `MochiListRow` + `mochiListSection`（api:1903，LazyListScope 扩展：key/header/footer/rows——"一个 section 一个 item"）；search screenshotTest 照常 | `MochiSearchBar` 自带取消钮与提交回调（源码签名 placeholder/cancelText/onSearch/onCancel）；结果分组（线路/站点）用 mochiListSection 而非每行套卡（application-integration.md:83 反例） |
| 19 | `SettingsScreen`：`Card`×10（:482/:588/:644/:685 等）+ `ListItem`（:320）+ `Switch`（:593/:609/:697）+ `OutlinedTextField`（:611/:619/:646/:653/:660）+ `FilterChip`（:495）+ `SnackbarHost`（:122-141） | `MochiListCard`（api:1962）+ `MochiListSection(header, footer)`（api:1963）+ `MochiListRow`（api:1980）+ `MochiSwitch`（api:1070）+ `MochiTextField`（api:1220，含 secure 内置显隐）+ `MochiChip`（api:336）+ `MochiToastHost`/`rememberMochiToastState`（api:1264；starter:212-213 用例） | settings 是 `MochiListCard`/`MochiListSection` 最自然落点（任务给定）；分类入口的选中态用 `MochiListPickerRow`（api:1956）或行高亮实现二选一，D 包定；`SupportingPaneScaffold` 双栏骨架（SettingsScreen.kt:44-49/167-180）**不在迁移范围**，保留 M3 adaptive |
| 20 | `AboutScreen`（feature/about） | `MochiListSection` + `MochiListRow(value=)` + `MochiListSectionFooter`（api:1964，16dp 缩进脚注，application-integration.md:84）；版本号等只读行用 value 槽 | 文案遵守 mochi 拷贝规范（application-integration.md §5：禁"·"黏连、禁空洞形容词）；`CopiableText`（core/component/text/CopiableText.kt）保留，放 MochiListRow trailing 内 |
| 21 | 设计系统语义组件复用面：`EmptyState`/`ErrorState`/`StaleBanner`（Components.kt:214/245/235） | `MochiEmptyState`（api:593；title/modifier/subtitle/icon/action）用于空态；错误/重试横幅保留自研（语义色与重试动作不被 Mochi 空态组件覆盖），仅玻璃语境下改读主题槽位 | 空态替换点：HomeScreen.kt:175/214/270 等 `EmptyState(...)` 调用处 |

### 跨包禁改清单（B/C/D 共同）

- 不改任何 ViewModel/数据语义（HomeViewModel.kt、SearchViewModel.kt、NoticesViewModel.kt、各 detail VM 原样）。
- 转场：2026-11-24 起导航改用 MochiNavHost，页面转场由库的 iOS 侧推/预测性返回接管；原 `Enter/ExitTransition.None` 基线仅作历史。Mochi 组件**内部**的按压/选中微交互随组件自带，
  发现卡顿即按 §七.2 降级路径关玻璃验证。
- 不改 build 文件：mochi 依赖经 designsystem `api` 传递（§1.2）；**catalog/designsystem/component 的 build 改动全部归 A**。
- 不自建 backdrop、不写 `if (glass)` 页面分支、不引 mochi-ios/mochi-nothing（§2.6/§3.3）。
- feature/alert 的 `AlertConfigBottomDialogContent` 签名、designsystem 的
  `AllBusTheme`/`AppScaffold`/`ContextualTopAppBar`/`AppListItem` 签名、`AlertConfigSheet` 语义：兼容期锁定（§六开头已述）。

---

## 五、布局微调原则

1. **dock 悬浮与内容避让**：dock 玻璃胶囊居中悬浮，bottom 18dp（原型 `bottom:18px`，AceBus.html:477）+
   `navigationBarsPadding`（现 AllBusNavHost.kt:212-214 结构保留）；dock 高度参照 `--dock-h:64px`（:44）。
   内容避让沿用现状：home 80dp（HomeScreen.kt:62）、settings 88dp（SettingsScreen.kt:93）；
   A 包提供统一的 dock 避让常量供各屏取值，替换散落的魔法数（application-integration.md:97 反对手写 Spacer）。
2. **间距节奏 4/8/12/16/24/32/48**（AceBus.html:38-39）：迁移中新增间距只允许取这套刻度；
   库组件内部间距以 `MochiListDefaults.RowPadding` 为准（application-integration.md:101），不自定 padding 覆盖。
3. **圆角体系**：交互元素胶囊（MochiShapes.full）、容器 28dp（extraLarge）、内部组 20dp（largeIncreased）；
   禁止新增 `RoundedCornerShape(任意值)`（§2.5）。连续曲率由 mochi 的 G2 形状体系自带（MochiShapes.kt:12-13）。
4. **tabular-nums 保留并补实**：现状 Type.kt 只写了意图未落实（§2.3 已澄清）；本次在
   AllBusTypography 派生 MochiTextStyles 时对数字样式统一加 `fontFeatureSettings="tnum"`，
   覆盖：时刻/倒计时（ArrivalBadge、RealtimeStatus）、首末班、距离、公告日期、进度。
5. **深浅双态**：所有新/改组件的 @Preview 与三套截图金标准一律浅/深两份（仓库现行惯例 81fea35）；
   玻璃深浅由 `MochiGlass.adaptive`（MochiGlass.kt:34-36）+ 主题双份 MochiColorScheme 自动处理，组件不写深浅分支。
6. **玻璃只用在"浮在内容上"的东西**：dock、顶栏、底部动作胶囊、菜单、弹层（materials 覆盖面，
   application-integration.md:68）；页面正文卡在玻璃开时经 `AllBusGlassSurface`（§3.3）取 Regular 材质，
   玻璃关时取分组卡底，不出现"玻璃叠玻璃"（application-integration.md:222 反例）。

---

## 六、四个并行工作包

**工作区未提交改动保护（四包硬约束，开工前先读）**：除 B 包名下的 `feature/home/HomeRowItems.kt`、
`feature/home/PaneListItem.kt` 外，工作区实测（`git status --porcelain`，2026-11-23）尚有未提交改动与
未跟踪目录：`app/build.gradle.kts`、`app/src/main/kotlin/io/allbus/di/AppModule.kt`、
`core/plugin-engine/build.gradle.kts`、`settings.gradle.kts`，以及本地未入库的测试插件与未定稿设计原型
（仅保留在本地，不入库）。这些是用户的本地在途工作，与本迁移无关：
**四包一律按文件精确 `git add <path>`，禁止 `git add -A`/`git add .` 整目录暂存，禁止 `git stash`/
`git checkout -- <文件>`/分支切换覆盖这些路径**；A 包在 app 模块（MainActivity.kt/AppModule.kt/AllBusNavHost.kt）
动工前，须先与用户确认本地在途基线并在其上继续（与 B 包对 home 两文件同款条款）。

**依赖顺序**：A 包的地基（catalog + designsystem 主题栈/AllBusGlassBackdrop/AllBusGlassSurface/AllBusLightField +
semantic 语义组件玻璃适配（§四 #14）+ MainActivity/NavHost 布线 + MochiTabBar dock +
SettingsStore 玻璃键位与 app DI 接线）**先行合入**；B/C/D 在地基合入后开工。
合入前 B/C/D 只做不动地基的准备工作（如梳理文件）。

### A = 组件库 + 导航

- **所有权**：`gradle/libs.versions.toml`（mochi 三条目）、`core/designsystem/**`（含 build.gradle.kts：api 引入 mochi-compose/mochi-icons，主题栈、AllBusGlassBackdrop/AllBusGlassSurface/AllBusLightField；**含 semantic/ 四件 StopTimeline/ArrivalBadge/StopRealtimeView/Components 的玻璃语境适配——它们被 home(B) 与 routedetail/stationdetail(C) 双向消费（import 实测），必须单点在地基完成，见 §四 #14**）、`core/component/**`（含 build.gradle.kts：FloatingTabBar→MochiTabBar、AppScaffold/ContextualTopAppBar 内部玻璃化、AppListItem/QuarkTextField 壳）、`core/datastore/**`（SettingsStore 新增液态玻璃键位与 Flow 访问器，SettingsStore.kt:26/:111-116）、`app` 的 MainActivity.kt / AllBusNavHost.kt / AppRoute.kt / di/AppModule.kt（玻璃状态流接线；该文件含用户本地在途改动，遵守 §六开头保护条款）。
- **任务要点**：§一（依赖）、§二（主题栈全节）、§三（backdrop 契约 + 布线 + ProvideMochiOverscroll 根级 +
  mochiEnableEdgeToEdge）、§四 #1-#7 与 #14；玻璃开关数据层：SettingsStore 键位 + Flow、
  app 接线 = MainActivity 经 Koin 既有 `single { SettingsStore(androidContext()) }`（AppModule.kt:74）collect
  成入参传 `AllBusTheme`（生产调用点唯一：MainActivity.kt:16）；设置 UI（SettingsViewModel 上抛 +
  开关渲染）归 D，两包以"键名 + Flow 签名"为接口契约。
- **兼容性红线**：`AllBusTheme`、`AppScaffold`、`ContextualTopAppBar`、`AppListItem`、`QuarkTextField`
  公开签名不动（8 个 feature 并行在调它们）；vendored FloatingTabBar 目录保留（detekt 豁免依赖它存在，
  QualityConventionPlugin.kt:55-56）；AppRoute.kt 只增不改（深链 `allbus://station/{stopId}` 解析在 AllBusNavHost.kt）。

### B = 主页

- **所有权**：`feature/home/**` 全部（main/screenshotTest/test/androidTest），**在 HomeRowItems.kt、
  PaneListItem.kt 的用户未提交改动之上继续**（git status 两文件 M；先与其基线对齐再动工，不回退 dea626a 的 key 修复）。
- **任务要点**：§四 #8-#11；`MochiLazyLargeTitleScaffold` 首页、面板玻璃卡、行迁 MochiListRow、
  `AlertConfigSheet` 壳（HomeDetailScaffold.kt:119）换 `MochiSheet`（§四 #16）。
- **约束**：HomeViewModel.kt 与三个 panel 的数据流语义（静态流打底 + 槽内实时收集，HomeScreen.kt:179-184/:218-223 注释）不动；
  screenshotTest 重录金标准；不改 build 文件。

### C = 详情屏族

- **所有权**：`feature/routedetail/**`（含 screenshotTest）、`feature/stationdetail/**`、`feature/notices/**`、`feature/alert/**`。
- **任务要点**：§四 #12-#17；RouteDetail 玻璃顶栏+底部三键栏（MochiGlassCapsule/Group）、
  ScheduleSheet→MochiSheet、StationDetail 下拉刷新→MochiRefreshIndicator（含 overscroll 布线验证）、
  Notices 列表→MochiListRow/mochiListSection、`AlertConfigBottomDialogContent` **签名保持**下的内部迁移（DropdownMenu→MochiDropdown、FilterChip→MochiChip）。
  语义组件（StopTimeline/ArrivalBadge/路况色）**不在 C 包改动范围**：其玻璃语境适配由 A 包在地基完成（§四 #14），
  C 只消费成品，按深浅双态金标准验收并把问题反馈给 A（不直接改 semantic/ 文件，避免双包同改）。
- **约束**：AlertRuleEntity 落库语义不动（AlertConfigBottomSheet.kt:29-31 契约）；screenshotTest 只覆盖 routedetail（任务给定范围）。

### D = 搜索 / 设置 / 关于

- **所有权**：`feature/search/**`（含 screenshotTest）、`feature/settings/**`、`feature/about/**`。
- **任务要点**：§四 #18-#21；SearchScreen 换 MochiSearchBar + 分组列表；Settings 是
  `MochiListCard`/`MochiListSection` 的主落点（Card×10+ListItem+Switch+OutlinedTextField+FilterChip 全量迁移，
  SupportingPaneScaffold 保留）；玻璃开关的设置 UI 在此实现，读写 A 提供的 SettingsStore 键位与 Flow
  （§2.6/§六 A 的接口契约；MainActivity 侧接线归 A，D 不碰 app 模块）；
  About 用 MochiListSection/Footer。
- **约束**：SettingsViewModel/事件流（PluginInstalled 等，SettingsScreen.kt:133-143）不动；
  SnackbarHost→MochiToastHost 允许屏级实例；search screenshotTest 重录金标准。

---

## 七、风险与降级

1. **JVM/Robolectric 下玻璃按 fallback 纯色渲染属预期**：三套截图全部 JVM 渲染（paparazzi layoutlib /
   roborazzi Robolectric RNG / preview host-side，docs/screenshot-testing.md:9-13），AGSL RuntimeShader
   在这些环境不执行，玻璃组件画 `MochiGlass.fallbackColor(dark)`（MochiGlass.kt:50-54）。
   **契约**：金标准按 fallback 形态录制；深浅两套 fallback 色写进验收说明，verify 不算误报。
   真机玻璃效果无法在本机验证（无虚拟化，screenshot-testing.md:22），发布前须真机自检
   （manual-e2e-checklist.md 流程）。
2. **Android 版本阶梯**：minSdk 24；13+ 全效果、12 系统 blur、24-30 纯色 fallback（§1.3）。
   风险：低版本设备上"玻璃卡"（AllBusGlassSurface）退化为分组卡底——这同时是**降级开关**：
   玻璃关（MochiMaterials() 全 null）≈ 全 App 回到纯色 iOS 分组形态，作为性能问题的第一逃生门。
3. **MochiTabBar 的持续动画成本**：选中块果冻/融球/按压发光是组件自带（MochiTabBar.kt:91-100 KDoc），
   替换 vendored FloatingTabBar 后首帧/滚动功耗需真机验证；mochi 自带
   `LocalMochiReduceMotion`（api:68）与 motionScheme 通道，确因性能回退时优先关玻璃、
   其次评估 motion 通道，**不回退到 FloatingTabBar**（detekt 豁免目录保留仅是存量，不再扩展）。
   detekt：新代码（dock、顶栏、AllBus* 包装）全量过 `./gradlew detekt ktlintCheck`
   （docs/quality.md:36）；**ktlint 对新目录不豁免**，只有 `**/floatingtabbar/**` 存量豁免（QualityConventionPlugin.kt:56）。
4. **三套截图机制可编译性**：金标准目录 `src/test/snapshots/images/`（paparazzi）、
   `src/test/screenshots/`（roborazzi）、`src/screenshotTestDebug/reference/`（preview）全部入库
   （docs/screenshot-testing.md:11-13/:72），任务名 `record/verifyPaparazziDebug`、
   `record/verifyRoborazziDebug`、`update/validateDebugScreenshotTest` 不变（ScreenshotTestingConventionPlugin.kt:17-20）。
   **契约**：B/C/D 改动各自模块后跑对应 record 并随代码提交金标准；发布前自检命令
   `gradlew verifyPaparazziDebug verifyRoborazziDebug validateDebugScreenshotTest`（docs/screenshot-testing.md:78）。
   screenshotTest 源集禁引用 RequiresOptIn——已核实 mochi-compose 0.3.0 公开 API 无任何
   `@RequiresOptIn`/Experimental 注解（全源 grep 无命中），此约束主要针对 M3 的
   `ExperimentalMaterial3Api`：迁移后的 screenshotTest 不再 import M3 组件，该风险自然消失。
5. **MochiSheet 不做玻璃**（MochiSheet.kt:149）与原型"玻璃 sheet"（AceBus.html:549-557）的差异：
   按 mochi 语义落地（实色面板 + mochiSheetBackdrop 页面退后），不追求玻璃面板；若设计侧坚持玻璃面板，
   需要重新评估（MochiSheet 无玻璃档位），当前规范按非玻璃执行。
6. **玻璃取样与内容透明化的联动**：§3.2.4 的"屏容器透明"若漏改（仍有 opaque background），
   玻璃会采样到整屏底色而非内容——表现为"玻璃没内容可折射"。验收：任意屏滚动时 dock/顶栏
   玻璃内可见行内容移动。该风险集中在 A 包地基与各包首批改造，PR 自检项。
7. **原型参数 ≠ 配置项**：mochi 不开放逐项玻璃调参（MochiGlass.kt:30-31）；AceBus 的
   blur 22/34px、白色 .34/.50/.66、描边 .72/.16 只能作为**视觉验收参照**，不可实现为配置。
   若设计侧要求逐像素对齐，属 mochi 库上游改造，超出本规范范围。
