# 多后端：城市目录、覆盖路由与并发查询设计

> 状态：2026-11-27 设计（经一轮用户纠正：**聚合型后端必须有城市目录接口，不能只给裸 cityId 输入框**）。
> 实施进度：**P0 / P0.5 / P1 / P2 / P3 / P4 全部完成**。
>
> 2026-12 架构改进轮（docs/architecture-improvement.md）对本篇的修订：§7.3（主站点扩展收回类本体,重开原裁定）、§8（UNKNOWN 覆盖附近默认不查,工单 06）、§10.4 第 4 条（空站点升级为 SiteResolution.Primary,工单 01）、§13（导航带 site 全量完成）。
> P1 实施中修正了两处本设计的判断，见 §7.3「实施修正」——其中 `RouteDetailCache` 必须按城市分桶这一条是**跨城市串数据的真实缺陷**。
> P2 见 §9.4、P3 见 §10.4、P4 见 §8.1（含一处**接口层面的修正**：不做并行路由层）。
> 配套：[architecture.md](architecture.md)、[gtfs-native.md](gtfs-native.md)、[plugin-authoring.md](plugin-authoring.md)、[transit-api-v1.md](transit-api-v1.md)。
> 设计语言沿用 codebase-design：module / interface / seam / adapter / depth / locality。领域语言：Route / Direction / Stop / Arrival / Notice / City。

## 1. 摘要

两个能力落地为同一件事：**把「只有一个后端」这个结构性假设从数据层拆掉**。

1. **按定位自动确定城市并路由到支持的后端**——覆盖元数据（bbox / 城市中心）三级来源（作者声明、GTFS 派生、城市目录），由 `CoverageResolver` 深接口统一裁决。
2. **多后端并发**——搜索时同时查多个后端、收藏与历史行分属不同后端仍各自显示实时、并能跳到对应详情页。身份单位从 `BackendId` 升级为 `Site = (backendId, cityId?)`。

关键结论：

1. **身份单位是 `Site`，不是后端**。聚合型后端（如 chelaile 型：一个插件服务全国）的 `RouteId` 在城市内才有意义——今天 `chelaile` 的路线 id 就是线路名（`"71"`），上海与北京都可能有 71 路。没有城市的引用是**假引用**，会把用户收藏静默解析成另一座城市的同名线路。
2. **聚合型后端必须能列城市**。新增可选能力 `city_directory`（wire 同名），op **不带 cityId 参数**（否则构成鸡生蛋：用户正因为不知道 cityId 才需要目录）。manifest 用 `"city": {"param": "cityId"}` 声明"我按城市参数查询"及其配置键。
3. **插件 JS 零改动**。`PluginBackend` 本就逐调用把 `config` 打进信封（`PluginBackend.kt:45`），切城市 = 换一份 config 视图（`withConfig`）。一个 QuickJS runtime 服务全部城市。附一条契约：插件不得在模块级持有城市相关状态。
4. **城市目录顺带解决自动选城**。目录项若带坐标（城市中心），聚合型后端也能参与覆盖路由——用户既不需要知道城市 ID，也不需要手动选。无坐标 → 只能选择器（诚实降级）。
5. **两条不变量**：覆盖**只影响发现**（附近/搜索/公告），绝不影响显式引用（收藏/历史）的解析；模型 id 保持不透明，归属在数据层，`TransitBackend` 接缝与插件协议 op 零破坏性变更。
6. **两处既有缺口**顺带修复：`Scope(city, region)` 是死字段（`PluginManifestParser` 从不解析，`GtfsSpec` 反把它列为"此字段不生效"直接 Parse 拒绝）；`WidgetGraph` 自建注册表时未装配 GTFS 原生工厂，GTFS 后端钉选站本来就跑不起来。
7. **公告仍跟随主后端**——多源公告需要 k 路归并 + 去重 + 游标语义统一，对 Paging3 代价远大于收益。这是显式的 scope boundary，不是遗漏。

## 2. 目标与非目标

### 目标

- 新装即用：进入首页，定位命中城市后自动选中该城市的数据源，用户无需任何配置。
- 用户显式指定城市/后端时，手动选择**永远优先**于自动结果。
- 搜索/附近同时查询全部可用 site，结果带来源且排序合理；单 site 失败不影响整体。
- 收藏/历史条目跨后端、跨城市并存：各自实时、各自跳详情、各自可提醒、可钉小组件。
- 插件作者以最小增量接入：JS 侧加一个 op 实现 + manifest 两个字段；既有插件不写 `city_directory` 也能继续工作（单城市模式）。
- 全部裁定落在既有接缝后：UI 只见 `Hit`/`Realtime`/`Outcome`，错误是值，时间归宿主。

### 非目标

- 公告多源归并（见 §11）。
- 跨后端 id 去重/归并（不同后端的"1路"是两条线路，见 §9）。
- 地理编码（`Geocoder` 依赖网络且不可靠；城市名 = 后端自称，见 §8）。
- 城市目录的增量同步、搜索代理（目录规模通常 <1000 项，全量缓存在宿主）。
- GTFS 后端的多城市（一个 feed 就是一个城市，`city` 块在 GTFS 族显式拒绝）。

## 3. 现状与约束

### 3.1 「只有一个后端」的结构性假设

| 位置 | 现状 | 后果 |
|---|---|---|
| `core/data/BackendRegistry.kt:58` | `active(selector)` 只返回 1 个 `TransitBackend` | 全部取数经 `withActive {}` 收敛到唯一后端 |
| `core/data/PollEngine.kt:38` | `PollKey` 只有 `stopId/routeId/directionId` | 两后端同名 id 的轮询键串线 |
| `core/data/TransitRowRepository.kt:129` | 行池键 = `(StopId, RouteId?)` | 收藏行跨后端时同 raw id 共享错误上游 |
| `app/navigation/AppRoute.kt:24` | `RouteDetail(routeId)` 无来源 | 跳详情只能落到"当前激活后端" |
| `core/database/Entities.kt` | 收藏/历史/提醒/钉选全无 `backendId`/`cityId` | 多后端条目无法表达归属 |
| `core/backend/Manifest.kt:20` | `Scope(city, region)` **存在但从未被解析** | 城市自动识别无数据可依 |

### 3.2 两处既有缺口（本设计修复）

1. **`Scope` 是死字段**：`PluginManifestParser` 整段不读 `scope`；`GtfsSpec.kt:61` 把 `scope` 列进"此字段不生效"直接 Parse 拒绝。要么复活它，要么删掉——本设计复活（`bounds` + `city`）。
2. **`WidgetGraph.kt:73` 自建注册表时缺 GTFS 原生工厂**：`nativeFactories` 未传，GTFS 后端的钉选站取数恒失败。多后端之后钉选站必须带 site，这里一并修。

### 3.3 约束

- `Capability` 是封闭集，`CapabilitySpec` 钉了 `entries.size == 7`——新增能力须同步改断言与规则集。
- `RouteDetailCache` 已按 `backendId` 分桶（`RouteDetailCache.kt:25`）——设计时预留对了，本设计无需改它。
- QuickJS 每插件一个 runtime、单线程 dispatcher 封闭（非线程安全）——切城市不能"每城市一个 runtime"。
- 工具链冻结（Kotlin 2.4.20 / JVM 17 / minSdk 24）；Android 端零新增第三方依赖。
- 测试 JVM-only，禁模拟器/公网；`:fixtures` 是唯一事实源。

## 4. 两条不变量

后续任何实现都必须能通过这两条的自检：

**不变量 A —— 覆盖只影响发现，不影响解析**
定位命中的城市决定"附近/搜索/公告查谁"，**绝不**决定"收藏/历史里的显式条目能不能用"。否则用户出差一趟，收藏面板全空。守护用例：后端无覆盖/无定位时，收藏行的实时流仍正常出数。

**不变量 B —— 模型 id 保持不透明，归属在数据层**
`RouteId`/`StopId` 语义不变（后端内唯一、跨后端可能撞车）。跨后端/跨城市唯一性由数据层的限定引用（`SiteId`）提供。`TransitBackend` 六个方法签名不变；插件协议不新增 op 参数位置（`city_directory` 是**新增** op，不动既有 op）。

## 5. 总体架构与接缝

```
SettingsStore（每后端配置）      DataStore（城市目录缓存，TTL 24h）
        │                              ▲
        │                              │ 拉取/缓存
        ▼                              │
BackendRegistry ── activeSites() ──► CityDirectoryRepository
   │  (物化 SiteHandle 列表)            │
   │                                   └─ 经 CityDirectoryProvider（可选能力接口）
   │                                        └─ PluginBackend.call("city_directory")
   ▼
SiteHandle(site = (backendId, cityId?), backendView = backend)
   │  城市参数经 PluginBackend.withConfig(param to cityId) 派生，共享 runtime
   │
   ├─► TransitClient 单点解析（显式 RouteRef/StopRef，不经覆盖路由 —— 不变量 A）
   │        └─ RouteDetailCache / PollEngine / RealtimeOrchestrator（键含 SiteId）
   │
   ├─► 扇出（search / nearby）
   │        └─ 全部 activeSites ∩ 该能力，并发查询，Unsupported 视为不参与
   │
   └─► CoverageResolver.routing(flow of GeoPoint?) : Flow<Routing>
            来源：manifest bbox → GTFS 派生 bbox → 城市目录中心 → 探测（可选）
```

### 接缝裁定

- **`TransitBackend` 不动**。两个新增能力都走**可选能力接口**（与 `StopArrivalsStreaming`/`PreparationReporter` 同一惯例）：`CityDirectoryProvider`、`CoverageReporter`。这是既有惯例的延续，不是新范式。
- **`SiteHandle` 是真缝**：两个适配器真实存在——单城市后端（`backendView === backend`，cityId=null）与聚合型后端（派生 config 视图）。它也是"列表该不该显示 cityId"的唯一判断点。
- **`CoverageResolver` 是深模块**：`routing(point: Flow<GeoPoint?>): Flow<Routing>` 一个方法吃掉全部策略（来源合并、面积最小优先、探测缓存、随准备态重算、手选优先）。调用方（`HomeViewModel`）只见 `Matched/Uncovered`。删除测试：把策略散进 ViewModel，探测缓存与"准备态抵达后重算"会各写一份——不过。
- **`CityDirectoryRepository` 是浅外观**（拉取 + 缓存 + 降级），不承担路由判断；它的存在理由是缓存生命周期与 `SettingsStore` 共享，不是为了隐藏复杂度。
- **`PollKey` 加 site 是纯增量**（`data class` 相等性按键，不透明 id 不拼字符串——沿用 `PollEngine.kt:38` 既有纪律）。

## 6. 协议增量

### 6.1 新能力 `city_directory`

```kotlin
// core:model —— Capability 加一项（CapabilitySpec 的 entries.size 断言 7 → 8）
CITY_DIRECTORY("city_directory")
```

```kotlin
// core:model —— 城市目录项
data class CityInfo(
    val id: String,               // 后端内部城市 id，不透明（勿假设数字/长度）
    val name: String,             // 展示名，如「上海」
    val region: String? = null,   // 上级区划，用于消歧（「上海市」/「江苏省」）
    val center: GeoPoint? = null, // 城市中心；缺省 = 不参与自动选城（只可手选）
)
```

**契约**：

- op 名 `city_directory`，请求 `q = {}`（**不接受、也不应依赖任何 cityId 参数**），响应信封同既有 op。
- data 形状：`{"cities": [{"id","name","region"?,"lat"?,"lon"?}]}`。
- 尺寸约束：宿主一次全量取回并缓存。目录 >5000 项视为上游设计异常 → `Parse`（提示作者改用分页——今天没有此类上游）。
- `Unsupported`（未声明能力）→ 宿主视为"单城市后端"，不渲染选择器。
- 该能力**只对 QUICKJS 族有意义**；GTFS 族 `GtfsSpec` 不派生它。

### 6.2 manifest 声明块 `city`

```json
{
  "id": "io.allbus.chelaile",
  "capabilities": ["route_catalog", "...", "city_directory"],
  "city": { "param": "cityId" }
}
```

- `city.param` = 该后端用来选城市的**配置键名**（必须同时出现在 `settings` 里，否则 Parse）。
- 有 `city` 块 ⇒ 该后端的站点/线路 id 理解为"在 `param` 取值下才有意义"。
- **`BackendManifest` 增字段**：`val cityParam: String? = null`。
- **GTFS 族显式拒绝**：`GtfsSpec` 把 `city` 加入禁止字段表（与 `capabilities`/`pollHintSeconds`/`minHostApi` 同处），报"此字段不生效（一个 feed 即一个城市）"。`scope` **合法**（§6.3:作者声明覆盖优先）。
- **缺省语义**：manifest 的 `settings[].default` 对 city param **被宿主忽略**（视为"自动"）。新装即用不依赖作者填对默认城市。

### 6.3 `Scope` 复活

```kotlin
// core:model —— 新增（经度在前，GeoJSON 顺序；显式校验防经纬颠倒）
data class GeoBounds(
    val minLon: Double,
    val minLat: Double,
    val maxLon: Double,
    val maxLat: Double,
) {
    init {
        require(minLon in -180.0..180.0 && maxLon in -180.0..180.0) { "经度越界" }
        require(minLat in -90.0..90.0 && maxLat in -90.0..90.0) { "纬度越界" }
        require(minLon <= maxLon && minLat <= maxLat) { "bounds 的 min 必须不大于 max（注意经度在前）" }
    }

    fun contains(point: GeoPoint): Boolean
    val areaDeg2: Double   // 排序用，不做真实面积换算
}

// core:backend —— Scope 增量
data class Scope(
    val city: String? = null,
    val region: String? = null,
    val bounds: GeoBounds? = null,
)
```

`PluginManifestParser` 解析 `scope: {city, region, bounds: [minLon, minLat, maxLon, maxLat]}`；`bounds` 也接受对象形式 `{minLon,…}`（两者都写清楚，避免作者猜）。

### 6.4 可选能力接口

```kotlin
// core:backend
interface CityDirectoryProvider {
    suspend fun cityDirectory(): TransitOutcome<List<CityInfo>>
}

interface CoverageReporter {
    /** GTFS：静态索引就绪后从 stops 现算 bbox（按需算一次并缓存，不动快照格式，免版本升级）。 */
    fun coverage(): BackendCoverage?
}

data class BackendCoverage(
    val bounds: GeoBounds?,
    val cityLabel: String?,        // scope.city ?: agencyName ?: manifest.name
    val source: CoverageSource,
)

enum class CoverageSource { DECLARED, DERIVED, CITY_CENTER, PROBED, UNKNOWN }
```

`CoverageReporter` 是**同步**的：它只读已就绪的内存状态，不做 I/O；GTFS 首次计算在摄入完成时顺带（O(n) 扫 stops 坐标，n ≤ 数万，一次性）。

## 7. 身份：`Site` 与限定引用

```kotlin
// core:data
data class SiteId(val backendId: BackendId, val cityId: String? = null)

data class RouteRef(val site: SiteId, val routeId: RouteId)
data class StopRef(val site: SiteId, val stopId: StopId)

// 命中携带来源；不把归属塞进 RouteSummary/StopSummary（否则 47 处构造点全改且污染领域）
data class RouteHit(val site: SiteId, val summary: RouteSummary)
data class StopHit(val site: SiteId, val summary: StopSummary)
```

### 7.1 `SiteHandle` 与"只物化当前城市"

```kotlin
// core:data —— BackendRegistry 物化
data class SiteHandle(
    val site: SiteId,
    /** 单城市后端：与 registered 同一实例；聚合型：withConfig(param to cityId) 的派生视图。 */
    val backend: TransitBackend,
)

suspend fun activeSites(): List<SiteHandle>
fun backendFor(site: SiteId): TransitBackend?    // 按 site 现取（不必提前物化）
```

**物化范围 = 每个后端一个 site**（当前选中或自动选中的城市），**不是**全部城市。否则 300 城市的 chelaile 会在每次搜索时变成 300 个扇出查询。

跨城市收藏行的解析走 `backendFor(site)`：按需用 `withConfig` 派生视图（无状态、可缓存、廉价），因此收藏不参与扇出、但永远可解析（不变量 A）。

```kotlin
// core:plugin-engine —— PluginBackend 增量
fun withConfig(overrides: Map<String, String>): PluginBackend =
    PluginBackend(plugin, manifest, codec, config.withValues(overrides))
```

插件契约新增一条（写进 `plugin-authoring.md`）：**插件不得在模块级持有城市相关状态**——config 逐调用变化，同一 runtime 会在不同城市间复用。今天的插件本来就得满足（设置页随时可改 cityId），只是过去没有明说。

### 7.2 城市选取：`@auto` 哨兵

存储在既有 per-backend config 里（`SettingsStore.setBackendValue(backendId, param, value)`），**存储层零改动**：

| 存值 | 语义 |
|---|---|
| 空 / 缺省 | 自动（等同 `@auto`） |
| `@auto` | 自动：交给 `CoverageResolver` 决定城市 |
| 具体 id | 手动指定，永远优先于自动 |

`@auto` 在 `activeSites()` 内被解析成具体 cityId **之后**才进插件 config，因此插件永远看不到哨兵。自动无法确定城市（无定位/城市目录无坐标/全不覆盖）→ 该聚合型后端**不产出 site**，首页显式提示"未确定城市"，而不是拿作者填的默认城市乱查。

**P1 实施补充（重要）**：`activeSites()` 的自动解析要在 **P4**（接 `CoverageResolver`）才成立。在那之前，`@auto` 或未选城市时聚合型后端**不产出 site**——这是刻意的诚实降级。同时 `PluginBackend.configAsJson()` 在 config 进 JS 前剥除 `@auto`（否则插件会把 `"@auto"` 当城市 id 发给上游）；P4 之后这条剥除仍应保留作为兜底。

### 7.3 实施修正（P1，2026-11-27）

写进实现时发现本设计有两处判断不准，均已按实际约束改正：

1. **`RouteDetailCache` 必须按城市分桶——原设计「已按 backend 分桶无需改」是错的。**
   它此前只按 `backendId` 分桶。`Site` 引入 cityId 后，聚合型后端同一 `routeId` 在不同城市是不同线路
   （车来了的 id 就是线路名，"71" 上海与北京都有）→ 切城后会读到上一座城市的线路详情。
   `getOrFetch(backend, cityId, routeId)` 现以 `backendId\0cityId` 为桶；`invalidate(backendId)`
   清该后端**全部城市**桶。守护用例见 §12「同 raw id 跨城市」。

2. **派生视图需要 `:core:backend` 层的接缝，不能只在 `PluginBackend` 上开方法。**
   `:core:data` 看不到 `:core:plugin-engine`（依赖方向），因此 `withConfig` 提升为
   `CityScopedBackend` 接口放在 `:core:backend`，由 `PluginBackend` 实现。数据层只依赖接口。

另有一处接口按 depth 原则瘦身：`TransitClient` 一度膨胀到 26 个函数（detekt 阈值 20），
根因是新增的「主站点」重载本质是"补一个默认参数的语法糖"。已把这类重载移出类，做成
`TransitClientPrimary.kt` 里的扩展函数——类本体只保留**必须显式 site** 的完整接口；
同时删除了零生产消费者的 `supports()` 与可由 `primarySite()` 替代的 `activeBackendId()`。


## 8. 覆盖与路由

```kotlin
// core:data
sealed interface Routing {
    data class Matched(
        val primary: BackendCoverage,
        val candidates: List<BackendCoverage>,   // 含 primary，按面积/距离升序
        val origin: GeoPoint,
    ) : Routing

    data class Uncovered(val considered: List<BackendCoverage>) : Routing   // 有坐标但谁都不覆盖

    data object NoLocation : Routing                                        // 无坐标
}

interface CoverageResolver {
    /** 随 GTFS 准备态/启停/城市目录到达自动重发。 */
    fun coverage(): StateFlow<List<BackendCoverage>>

    /** 一个方法吃掉全部策略；point 发 null = 无定位。 */
    fun routing(point: Flow<GeoPoint?>): Flow<Routing>
}
```

**来源优先级**（每条带 `CoverageSource`，UI 能说清是声明值还是推导值）：

1. `manifest.scope.bounds` → `DECLARED`
2. GTFS 静态索引派生 bbox → `DERIVED`
3. 城市目录项的 `center` → `CITY_CENTER`（对聚合型后端：取最近城市，距离阈值 120km）
4. `STOP_NEARBY` 探测（最近站距 ≤ 25km）→ `PROBED`（约 5km 网格 + TTL 缓存，市内移动不重复探测）
5. 都没有 → `UNKNOWN`

**匹配策略**（全在接口后面，可单测）：

- 包含该点的后端里，**面积最小者胜**（市政 feed 压过全国 feed）；
- `UNKNOWN` 覆盖不参与自动选择；**附近查询默认也不查**（2026-12 工单 06 修改本条原「仍参与扇出」:性能优先——无覆盖信息的后端只有用户在设置里手动打开才参与,且界面上标注"未声明覆盖"）。
- 用户手选优先：`@auto` 之外的值直接决定 site，绕过 `Routing`；
- 城市名 = `scope.city ?: DERIVED 的 agencyName ?: manifest.name`——**不引入 Geocoder**，诚实的答案是"当前城市 = 被命中的后端自称的城市"。

`routing` 必须是 Flow 而非 suspend：GTFS 的 bbox 要等静态包摄入完成（`BackendPreparation` 推进）才有，`coverage()` 一变就重算。

### 8.1 实施修正（P4，2026-11-27）：不做并行的路由层

落 P4 时**没有**按上面的 `CoverageResolver.routing()` 实现，理由是它会造成两套并存的
"选哪座城"状态：

- 配置里已经有城市选择（`city.param` 的值，设置页可见可改）；
- 再加一个查询期裁决的 `Routing`，同一时刻可能出现"配置说上海、路由说北京"，
  用户改了设置却不生效，或反之。

改为**单一真相源 + 一次解析**：

```kotlin
class AutoCityResolver(directories, location, clock) {
    /** 该后端当前自动该用哪座城；null = 无法确定(无定位/目录不可用/无城市在阈值内)。 */
    suspend fun cityFor(backend: BackendId): String?

    companion object {
        /** 唯一优先级规则：手动指定 > 自动；@auto/空白/未设置 → 自动结果。 */
        fun selectCity(stored: String?, auto: String?): String?
    }
}
```

接线：`BackendRegistry.citySelector = CitySelector { backend -> selectCity(配置值, cityFor(backend)) }`。
城市选择由此**发生在 site 物化那一刻**，结果进入配置语义（可被设置页看见与覆盖），
查询路径上没有第二个裁决点。

`AutoCityResolver` 的判据仍是原设计的 `CITY_CENTER` 来源：城市目录里离定位最近、
且不超过 120km 的城市中心；无坐标城市不参与（只能手选）。结果缓存 60s
（城市级精度不需要实时；扇出会频繁调用）。

**没做的部分及原因**：

- `CoverageResolver.routing()`/`Routing` 三态：与上述单一真相源重复，不实现。
- `PROBED`（最近站距探测）：探测要打网络、且无法区分"没数据"与"不在这座城"，
  在城市目录已能给出结论时收益为负；留作后续（`CoverageSource.PROBED` 已在枚举里占位）。
- GTFS 的 `DERIVED` bbox 仍用于设置页展示与 `searchRoutes` 的覆盖优先排序，
  但**不参与城市选择**（GTFS 无 `city.param`，本来就是单城后端）。

## 9. 扇出语义

### 9.1 搜索 / 附近

```kotlin
suspend fun searchRoutes(query: String, origin: GeoPoint? = null): TransitOutcome<List<RouteHit>>
suspend fun searchStops(query: String, origin: GeoPoint? = null): TransitOutcome<List<StopHit>>
suspend fun stopNearby(center: GeoPoint, limit: Int? = null): TransitOutcome<List<StopHit>>
```

- 目标集 = `activeSites() ∩ 声明了对应能力`；
- 并发查询；`Unsupported` 视为**不参与**而非失败；
- 单 site 失败/超时不影响整体：只要有一路成功即 `Ok`，全失败才 `Err`（取第一个非 Unsupported 错误）；
- 排序：**覆盖命中 → 声明城市 → 其余**，组内保持各后端原序；
- **不按名字去重**：不同后端的"1路"本就是两条线路，去重会把真实结果吞掉；
- UI 仅在**多于一个 site 贡献结果**时显示来源标签（否则纯噪声）。

### 9.2 实时

每行独立 `observe*` 自己的 ref：

```kotlin
fun observeStopArrivals(ref: StopRef, routeId: RouteId? = null, policy: RefreshPolicy? = null): Flow<Realtime<StopArrivals>>
fun observeRouteRealtime(ref: RouteRef, directionId: DirectionId, policy: RefreshPolicy? = null): Flow<Realtime<RouteRealtime>>
```

`PollKey` 全变体带 `SiteId` → 天然互不干扰。某后端被禁用/准备失败时只让**该行**落到 `Error/Unsupported`，不牵连同屏其它行。

### 9.3 目录缓存

`TransitClient` 的目录缓存从单槽 `(cachedCatalog, cachedCatalogBackend, catalogAt)` 改为 `Map<SiteId, Entry>`（键含 cityId——同后端不同城市的目录本就不同）。

### 9.4 实施记录（P2，2026-11-27）

落地时确定的几处接口形状：

1. **扇出是扩展函数，不是 `TransitClient` 成员**（`TransitClientFanout.kt`）。
   扇出是"组合单站点接口"的策略，不是新能力；放类里会让每加一种扇出都撑大接口
   （P1 已因 26 函数触发 detekt）。

2. **`Fanout<T>` 承载三件 `TransitOutcome` 说不清的事**：部分失败（`failures`）、
   未参与（`skipped`）、整体是否可用（`errorOrNull()` 仅在**毫无结果且有失败**时非空）。
   只要有一路成功，整体就是成功的。

3. **扇出内部必须保留"每条来自哪个站点"**。`Fanout<T>` 只有扁平 items，
   而跳详情需要来源，故内部用 `SiteFanout<T>(items: List<Pair<SiteId,T>>)`，
   对外经 `mapItems` 转成 `RouteHit`/`StopHit`。这是实现中最容易做错的一步。

4. **运行时 `Unsupported` 视为不参与而非失败**：后端声称支持却在运行时说不支持时，
   报错只会让用户看到无意义的红条。

5. **排序**：`searchRoutes`/`searchStops` 按覆盖命中优先（`origin` 落在该站点 bbox 内者在前）,
   组内保持后端原序（稳定排序）；`stopNearbyFanout` 按到 `origin` 的**全局距离**归并后截断
   （附近场景下"哪座城的站更近"才是用户关心的，按站点分组无意义），无坐标站点排最后而非丢弃。

6. **UI**：只在**多于一个站点**贡献结果时才显示来源标签（`SearchUiState.multiSource`）；
   部分失败给轻提示（`partialFailure`）而不是整屏错误。
   搜索结果的 LazyColumn key 必须含 site，否则不同后端的同 id 会撞 key。

7. **导航带 site（全量完成,2026-12 工单 02）**：`AppRoute.RouteDetail/StationDetail` 的`backendId`/`cityId` 由屏回调按**条目自带站点**填入（主页/收藏/历史/附近四条路径 + 搜索）；null = 旧深链 → `SiteResolution.Primary`（按主站点解析,显式状态而非漏参）。

8. **行池带 site（已完成,2026-12）**：行池键类型升级为 `SiteResolution`（Primary/Resolved 两个池不共享——旧行为保持）；主页/收藏/历史/附近都按条目站点建池（工单 14:附近详情与主页共用 `stopNearbyFanout` 后同一站同池）。

## 10. 持久化与导航（DB v5）

### 10.1 表结构

五张表加**两列**：`backendId TEXT`、`cityId TEXT`（都可 NULL = 旧行）。

| 表 | 变更 |
|---|---|
| `favorites` | + `backendId`、`cityId`；主键统一单格式 `<type>:<backendId\|"">:<cityId\|"">:<refId>` |
| `browse_history` | + 两列；`refStopId`/`refDirectionId` 语义不变 |
| `search_history` | + 两列 |
| `alert_rules` | + 两列 |
| `widget_pin` | + 两列 |
| `arrival_cache` | `stopKey` 变 `<backendId>:<cityId>:<stopId>:<routeId?>` |

- **主键统一单格式**（不用"新旧双格式查找"）：迁移一条 SQL 重写旧键 `'route:' || refId` → `'route:::' || refId`，避免双格式并存的隐蔽 bug。行键生成函数（`routeFavoriteKey(site, id)`）是唯一真相源。
- **旧行降级**：`backendId IS NULL` 的读数解析到**主 site**（用户选中后端；无选中则第一个可用）；读到时补写出归属（懒迁移），不阻塞启动。
- 迁移必须显式提供（`AllBusDatabase` 禁用 destructive fallback）——v4→v5 一条 `Migration`。

### 10.2 导航

```kotlin
@Serializable @SerialName("route")
data class RouteDetail(val backendId: String, val cityId: String? = null, val routeId: String) : AppRoute

@Serializable @SerialName("station")
data class StationDetail(
    val backendId: String,
    val stopId: String,
    val cityId: String? = null,
    val routeId: String? = null,
) : AppRoute
```

- 深链 `allbus://station/{stopId}?backendId=…&cityId=…&routeId=…`；`backendId` 缺省（旧链接/旧通知）→ 落到主 site（不变量 A 的延伸：外部入口也不该因缺字段而失效）。
- 通知 `PendingIntent`（`AppModule.kt:78` 附近）一并带 site。
- `HomePanelPreview` 的行键加 site 段（否则跨后端种子撞 key → 详情页首帧错行）。
- 行键函数：`historyRowKey(site, kind, refId)` / `favoriteRowKey(site, type, refId)` / `nearbyStopRowKey(site, stopId)`。

### 10.3 小组件

- `WidgetPinEntity` 带 site；`ArrivalCacheWorker` 用 site 取数、`stopKey` 带 site；
- `WidgetGraph` **补装配 GTFS 原生工厂**（`nativeFactories = listOf(GtfsBackendFactory(...))`），并读取与主进程同一份城市目录缓存。

### 10.4 实施记录（P3，2026-11-27）

1. **收藏主键统一为 `<type>:<siteToken>:<refId>`**，siteToken = `<backendId>/<cityId?>` 或空串。
   `favoriteKey()` 是**唯一**生成函数——主键相等性是收藏判定的唯一依据，多写一处就会让
   "同一收藏"在不同路径下算出不同 key（收藏状态漂移）。
   迁移用一条 SQL 把旧键 `<type>:<refId>` 重写为 `<type>::<refId>`，**不做双格式兼容查找**。

2. **`search_history`/`browse_history` 的 `replaceByRef` 改为按 (kind, refId, site) 定位**，
   用 `COALESCE(backendId,'')=COALESCE(:backendId,'')` 让 NULL 参与相等比较。
   否则跨站同 id 会互相覆盖——浏览一次上海的 71 路就把北京 71 路的历史行顶掉。

3. **`arrival_cache` 迁移时清空**：站点段进入 stopKey 后旧键无法映射到具体站点；
   它是纯缓存且无用户数据，清空让下次刷新重建，比伪造归属诚实。

4. **旧行（两列 NULL）不做一次性回填，读路径表达为显式状态**（2026-12 工单 01 重开本条:
   "null→主站点兜底"升级为 `SiteResolution.Primary`——「按主站点解析」是数据模型里的明确状态,
   不再是空值;旧行/旧深链/旧通知统一经它,行池 Primary/Resolved 两池不共享,行为与回填后一致。

5. **提醒规则与小组件钉选同样带 site**：`ArrivalAlertController` 用规则的 site 观测
   （旧规则回退主站点）；通知深链 `allbus://station/{stopId}?routeId=&backendId=&cityId=`
   一并携带，`AllBusNavHost` 解析后构造带 site 的 `StationDetail`。

6. **UI 回调签名同步**：`AlertConfigSheet.onConfirm` 与各屏 `onSaveAlertRule` 从
   `(StopId, RouteId, Int)` 扩为 `(StopId, RouteId, Int, SiteId?)`，`AlertTarget` 增 `site`。

7. **仍待 P4**：`@auto` 的城市解析尚不成立——聚合型后端在未确定城市时**不产出 site**，
   相关行走到"站点不可用"降级；P4 接 `CoverageResolver` 后才闭环。

## 11. 明确的边界（防过度承诺）

1. **公告只跟主后端**。多源公告 = k 路归并 + 去重 + 游标语义统一，在 Paging3 上代价远大于收益。首页/公告屏显式标注来源。
2. **自动选城依赖坐标**。城市目录无坐标的聚合型后端只能手选；GTFS/声明 bbox 的后端才能全自动。这是能力上限，不是缺陷。
3. **城市目录拉取失败保留上次快照**并继续可用（目录是极稳定数据，一次网络失败不该让用户失去选城能力）；从未成功过 → `Unavailable` → 选择器降级为文本输入框 + 说明。
4. **不做跨后端实体归并**（同名线路/相邻站点不合并）。
5. **不做地理编码**，城市名取后端自称。

## 12. 测试面（接口即测试面）

按不变量组织，重点守护用例加粗：

- `GeoBoundsSpec`：contains 边界、经纬颠倒 → 构造失败、areaDeg2 单调性。
- `PluginManifestParserSpec`：`scope` 解析（city/region/bounds 两种形式）；`city.param` 必须存在于 settings，否则 Parse。
- `GtfsSpecSpec`：`city` 字段在 GTFS 族被拒（`scope` 合法）; `CITY_DIRECTORY` 不派生。
- `CityDirectoryRepositorySpec`：op 无参数调用；解析 name/region/center；无坐标项 center=null；**失败保留上次快照**；`Unsupported` → 单城市模式；>5000 项 → Parse。
- `SiteHandleSpec`：单城市后端 `backendView === backend`；聚合型 `withConfig` 只覆盖指定键、其它配置与 SECRET 行为不变；**同 raw id 跨城市隔离**（`(chelaile,"034")` 与 `(chelaile,"010")` 的 `routeId="71"` → 两个独立池、两个 PollKey、收藏并存且各显示各的）。
  → 已落地为 `SiteIdentitySpec`（11 例）：跨城市详情各归各城、缓存不串、实时各归各城、`activeSites()` 物化、行 key/PollKey 含 site、无城市时不产出 site。
- `CoverageResolverSpec`：**未建**——§8.1 修正后没有并行路由层,覆盖判定分散在 `BackendRegistry.coverageOf`/`MultiBackendFanoutSpec.rankByCoverage`;后者已覆盖「声明 bbox 命中排序」语义。
- `MultiBackendClientSpec`：扇出部分失败仍出 Ok；`Unsupported` 静默跳过；每 site 目录缓存隔离；显式 ref 直达指定 site。
- **不变量 A 守护**：后端无覆盖/无定位时，收藏行实时流仍正常出数。
- `TransitRowRepositorySpec`：两后端同 raw id → 两独立池不串流；行键含 site。
- `SearchRepositorySpec`：`RouteHit/StopHit` 携带 site；排序稳定（覆盖命中优先）；不去重。
- DB：v4→v5 迁移保留全部六表数据、旧键重写、旧行解析到主 site。
- `AppRouteSpec`：新字段序列化向后兼容（旧 JSON 缺 `backendId` 仍 decode）。
- Widget：钉选站带 site 时命中正确后端（含 GTFS 工厂装配）。

`FakeBackend` 需要新增：`scope`/`CoverageReporter`/`CityDirectoryProvider` 三个可编程能力 + 可编程探测延迟。
（`FakeCityDirectory` 未建:`FakeBackend.cityDirectoryHandler` 已覆盖目录测试。）

## 13. 分期

每期独立可验收、独立过 detekt/ktlint/全量单测。

| 期 | 内容 | 行为变化 |
|---|---|---|
| **P0** | `GeoBounds`；`Scope.bounds` 解析；`CoverageReporter` + GTFS bbox 派生；`GtfsSpec` 解禁 `scope`；设置页展示覆盖来源 | 无（纯增量） |
| **P0.5** | `CITY_DIRECTORY` 能力 + `CityDirectoryProvider`；`city` 声明块 + `cityParam`；`CityDirectoryRepository`（缓存/TTL/降级）；设置页城市选择器 + `@auto` | 聚合型后端可列城市并选择 |
| **P1** | `SiteId`/`RouteRef`/`StopRef`/`RouteHit`/`StopHit`/`SiteHandle`；`PollKey` 带 site；`RouteDetailCache` 按城市分桶；`CityScopedBackend` 接缝；`TransitClient.activeSites()`/`primarySite()` + 显式 ref 接口；目录缓存改 Map；行池键/行 key 带 site | 编译驱动迁移；跨城市串数据缺陷修复 ✅ |
| **P2** | 搜索/附近多 site 扇出 + 部分失败 + 来源标签；`TransitRowRepository` 池键带 site | 多后端同时查询、跨后端行各自实时 ✅ |
| **P3** | DB v5（两列）+ 旧键重写/懒迁移；`AppRoute`/深链/通知/`HomePanelPreview`/行键带 site；`WidgetGraph` 补 GTFS 工厂 + site | 跨后端跳转/提醒/小组件 ✅ |
| **P4** | 自动选城闭环：`AutoCityResolver`（目录最近城市 + 120km + 60s 缓存 + `selectCity` 优先级）+ `CitySelector` 接线（主进程与小组件）+ 设置页显示自动结果 | 定位自动选城 ✅（口径按 §8.1 修正：单一真相源，不做并行路由层） |

依赖：P0 → P0.5 → P1 → P2/P3 → P4。P1 必须在 P3 前（持久化要写 site）；P0/P0.5 在 P4 前。

## 14. 风险与缓解

| 风险 | 缓解 |
|---|---|
| 城市目录上游不稳定/封禁 | 保留上次快照 + TTL 24h + 选择器降级为输入框；目录失败不阻塞其余能力 |
| 探测（`PROBED`）被上游限流 | 5km 网格 + TTL + 只在"无声明无目录"时启用 + 只对声明了 `STOP_NEARBY` 的后端 |
| QuickJS 同 runtime 跨城市复用引入状态污染 | 契约明文禁止模块级城市状态；`withConfig` 只改 config 视图；测试覆盖同 runtime 双城市交替调用 |
| DB v5 迁移失败 | 显式 Migration + 迁移测试 + 主键统一单格式减少查找分支；不破坏性降级 |
| 扇出放大流量 | 目标集只含"当前 site"+（可选）未知覆盖 site；`Unsupported` 早退；单 site 超时不阻塞 |
| 多后端同 raw id 串流（最隐蔽） | `PollKey`/行池键含 `SiteId`；专门守护用例（§12） |
