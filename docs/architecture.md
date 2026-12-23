# AllBus Android 架构设计说明

> 状态：权威设计文档（2026-11-16 计划批准；2026-12-08 对账修订:能力 8 个/op 8 个/TransitBackend 7 方法/SettingKind 增 PASSWORD/ProviderConfig 增 configSecrets/FILE 源为 zip/依赖图补 :core:backend-runtime 与 :core:gtfs/持久化键名以代码为准/删 alertArmed 键与 DirectionSwitcher/arrival_cache 归小组件专用——修订以代码为准,正文直改不留「已改」双写）。配套文档：[transit-api-v1.md](transit-api-v1.md)、[plugin-authoring.md](plugin-authoring.md)、[manual-e2e-checklist.md](manual-e2e-checklist.md)、[gtfs-native.md](gtfs-native.md)（原生协议族 allbus.gtfs/1）、[quality.md](quality.md)（Detekt/ktlint 质量门禁）。
> 设计语言沿用 codebase-design 术语：module（模块）/ interface（接口=调用者必须知道的一切）/ seam（接缝）/ adapter（适配器）/ depth（接口处的杠杆）/ locality（变更局部性）。

## 0. 背景与目标

原应用无分层：ViewModel 直接调 `ApiService` 单例，领域概念直接绑定 json.cn 生成 wire bean，实时刷新是 Composable 内 `while(true)+delay` 轮询，状态范式混杂，持久化被注释，无测试。旧后端为逆向产物且服务器已关停。

目标：严格 Clean Architecture + Google 架构规范；领域语义与 JSON bean 解耦；**进程内 QuickJS 跑 JS 插件**接入任意后端（原生内置适配器并存，WASM 引擎留作未来适配器）；Koin DI（面向 KMP）；自研参考 API + mock 测试服务器；全量功能（含小组件与到站提前 N 分钟后台通知）；全部屏重画；TDD。

环境约束：本机为禁嵌套虚拟化的 VM——**核心测试必须 JVM 本地可跑**；instrumented 测试写好但在他机执行。工具链冻结：AGP 9.4.1 / Kotlin 2.4.20 / Gradle 9.7.1 / Ktor 2.3.13 / kotlinx-serialization 1.7.3。

## 1. 设计总原则

- **深模块优先**：小接口藏大行为。轮询引擎、能力协商、错误统一、沙箱策略都藏在接缝之后。
- **接缝两侧只说领域语言**：Route / Direction（方向，取代 Segment）/ Stop（站点，取代 Station）/ Arrival（到站）/ Vehicle / Notice。
- **双适配器才立缝**：`TransitBackend` 缝上真实存在 JS 插件适配器、FakeBackend（测试）、未来原生内置适配器；`PluginEngine` 缝上 QuickJS 适配器与 FakeEngine（测试）。
- **错误是值不是异常**：`TransitOutcome` / `Realtime` 贯穿到 UI，不 throw 穿层。
- **时间属于宿主**：轮询引擎（data 层）拥有全部定时与退避；后端（含插件）只产出快照、无定时器、可取消。

## 2. 架构总览与依赖规则

```
UI 层: :feature:* + :widget + :app(装配/导航)   ← 只见 core:model + core:data 的 Flow/Outcome;
        │                                          :widget 另消费 :core:alerting 的到站缓存仓库(工单 13 归属)
        │                    ▲
:core:data (TransitClient/PollEngine/Orchestrator) ← :core:backend-runtime(装配:插件发现/协商/装载/选城) ← :app 与 :widget 组合根
        │                                    ← :core:alerting(消费者: WorkManager/前台Service)
        │
:core:backend(接缝: SPI+协商+ProtocolCodec+CapabilityResolver+TokenSession+DirectionAssembler)
        ├─ :core:gtfs(纯核心: 解析/索引/RT) ← :core:plugin-engine(GTFS 壳)
        ├─ :core:plugin-engine(QuickJS) ← :plugins:reference / :plugins:demo / :plugins:gtfs-elk
        └─ 未来原生内置后端（FakeBackend 同形）
:core:model(纯Kotlin;仅 id 值类带序列化注解——导航路由强类型需要,见 docs/navigation-refactor.md §4.2) ← 被所有层依赖
横切: :core:database / :core:datastore / :core:designsystem / :core:testing
:fixtures(纯资源) ← mockserver/插件直测/codec测试/预览 共用
```

依赖规则：feature → data/model/designsystem(设置页另依赖 :core:alerting 的领域仓库,不碰 database);alerting → data/database/datastore；plugin-engine → backend/gtfs/model；backend-runtime → data/plugin-engine/datastore；data → backend/model；**model 除 id 值类的序列化注解外零依赖**；:app 只做 Koin 装配与导航。

## 3. 领域模型 `:core:model`（纯 Kotlin；id 值类带 `@Serializable`，其余零序列化）

```kotlin
@JvmInline value class RouteId(val raw: String)
@JvmInline value class StopId(val raw: String)
@JvmInline value class DirectionId(val raw: String)   // 不透明：segment id / 子线路 id / "0" / "1"
@JvmInline value class VehicleId(val raw: String)
data class GeoPoint(val lat: Double, val lon: Double)

data class RouteSummary(val id: RouteId, val name: String, val longName: String? = null)
data class RouteDetail(val route: RouteSummary, val directions: List<RouteDirection>)  // 不变量：一次含全部方向
data class RouteDirection(val id: DirectionId, val name: String, val headsign: String? = null,
    val firstBus: LocalTime? = null, val lastBus: LocalTime? = null, val fare: String? = null,
    val stops: List<StopOnRoute>)                    // 不变量：stops[i].seq == i，严格递增
data class StopOnRoute(val stopId: StopId, val name: String, val seq: Int, val position: GeoPoint? = null)
data class StopSummary(val id: StopId, val name: String, val position: GeoPoint? = null,
    val routeIds: List<RouteId> = emptyList())

sealed interface Eta {
    data class In(val minutes: Int) : Eta            // 实时倒计时 →「4 分钟」+ 动画
    data object AtStop : Eta                         // 「即将进站」
    data class Scheduled(val time: Instant) : Eta    // 时刻表
    data class Text(val raw: String) : Eta           // 厂商文案原样显示
    data object Unknown : Eta                        // 推导无 eta →「N 站外」
}
enum class Occupancy { EMPTY, FEW, MANY, FULL }
data class Arrival(val vehicleId: VehicleId? = null, val vehicleLabel: String? = null,
    val eta: Eta, val stopsAway: Int? = null, val occupancy: Occupancy? = null)
data class RouteArrivals(val route: RouteSummary, val directionId: DirectionId?, val arrivals: List<Arrival>)
data class StopArrivals(val stop: StopSummary, val routes: List<RouteArrivals>)

enum class VehicleStatus { MOVING, AT_STOP, OFFLINE }
data class BusOnRoute(val vehicleId: VehicleId, val label: String? = null, val atStopSeq: Int,
    val status: VehicleStatus, val occupancy: Occupancy? = null, val eta: Eta? = null)
data class RouteRealtime(val routeId: RouteId, val directionId: DirectionId, val vehicles: List<BusOnRoute>)

data class Notice(val id: String, val title: String, val body: String,
    val publishedAt: Instant? = null, val pinned: Boolean = false)
data class Page<T>(val items: List<T>, val nextCursor: Int? = null)
```

状态与错误（同属 `:core:model`）：

```kotlin
sealed interface TransitOutcome<out T> {         // fold/map/flatMap 扩展
    data class Ok<T>(val value: T) : TransitOutcome<T>
    data class Err(val error: TransitError) : TransitOutcome<Nothing>
}
sealed interface TransitError { val message: String?; val retryAfterMs: Long?
    data class Auth(msg)                                   // 不可重试：凭据被拒
    data class Network(override val retryAfterMs: Long?)   // 可重试
    data class Parse(detail: String?)                      // 不可重试：schema 违例
    data object Empty                                      // 不可重试：「已收班」级空
    data class Unsupported(val capability: Capability)     // 不可重试：能力缺失
    data class Backend(val code: String, retryAfterMs)     // 可重试：插件自定义码
}
sealed interface Realtime<out T> {               // 只由 PollEngine/Orchestrator 产生
    data object Loading
    data class Ready<T>(val data: T, val fetchedAtMs: Long, val refreshing: Boolean = false)
    data object Empty                            // error code = empty →「已收班」
    data class Error<T>(val error: TransitError, val last: T?)   // last = 最近一次 Ready 数据
}
enum class Capability { ROUTE_CATALOG, ROUTE_DETAIL, ROUTE_REALTIME, STOP_ARRIVALS, STOP_SEARCH, STOP_NEARBY, NOTICES, CITY_DIRECTORY }
data class RefreshPolicy(val intervalMs: Long = 15_000, val initialBackoffMs: Long = 30_000,
    val maxBackoffMs: Long = 300_000, val timeoutMs: Long = 10_000, val jitterMs: Long = 1_500)
```

语义约定：`Ok(空列表)` =「此刻暂无」→ `Ready([])`；`Err(Empty)` =「收班/不存在」→ `Realtime.Empty`。

## 4. 后端接缝 `:core:backend`

```kotlin
interface TransitBackend {
    val manifest: BackendManifest
    suspend fun routeCatalog(query: String?): TransitOutcome<List<RouteSummary>>  // null=全量目录
    suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail>        // 全部方向+有序站点
    suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime>
    suspend fun stopArrivals(stopId: StopId, routeId: RouteId?): TransitOutcome<StopArrivals>
    suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>>
    suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>>
}
abstract class AbstractBackend(manifest) : TransitBackend
// 7 方法默认 Err(Unsupported(cap))；fake / 插件包装只覆写已声明能力

// 推送升级（第一天就在缝上；Orchestrator 优先用，缺失则回退宿主轮询）
interface StopArrivalsStreaming  { fun observeStopArrivals(q: StopArrivalsQuery): Flow<TransitOutcome<StopArrivals>> }
interface RouteRealtimeStreaming { fun observeRouteRealtime(routeId: RouteId, d: DirectionId): Flow<TransitOutcome<RouteRealtime>> }

data class BackendManifest(val id: BackendId, val name: String, val version: String,
    val protocol: String,                        // "allbus.transit/1"，major 钉死
    val engine: EngineKind,                      // NATIVE | QUICKJS
    val capabilities: Set<Capability>,
    val pollHintSeconds: Map<Capability, Int> = emptyMap(),
    val netAllowlist: List<String> = emptyList(),// NATIVE 后端不经 allowlist（自管）
    val settings: List<SettingSpec> = emptyList(),
    val scope: Scope = Scope(null), val minHostApi: Int = 1)
enum class SettingKind { TEXT, SECRET, PASSWORD, ENDPOINT, TOGGLE }
data class SettingSpec(val key: String, val title: String, val kind: SettingKind,
    val required: Boolean = false, val default: String? = null)
data class ProviderConfig(val values: Map<String, String>, val secrets: Map<String, String>,
    val configSecrets: Map<String, String> = emptyMap())
```

- **协商**（manifest 即协商，无握手）：`BackendRegistry.negotiate(manifest)` = manifest ∩ host 能力集；协议族 + major 双匹配（`allbus.transit`/`allbus.gtfs` 族表，未知族 → Disabled，**永不执行**）。UI 经 `client.backendStates()` 感知（协商状态带 granted 能力集）。
- **原生协议族（allbus.gtfs/1）**：GTFS/GTFS-RT 作为宿主原生支持的类型——插件包 = 仅 manifest 的 zip（零 JS 或仅请求修饰钩子），解析/映射由 `:core:gtfs` 纯核心完成，经 `NativeBackendFactory` SPI 装配为普通 `TransitBackend`（今天两个适配器：GTFS 工厂 + 测试 Fake）。完整设计见 [gtfs-native.md](gtfs-native.md)。
- **CapabilityResolver（异构实时形态的宿主侧推导）**：`stopArrivals` = 直接 op → 推导（`routeRealtime` + routeDetail 缓存：该方向内 `atStopSeq > stop.seq` 且 MOVING 的车按序 → `Arrival(eta = vehicle.eta ?: Unknown, stopsAway = atStopSeq − stop.seq)`）→ Unsupported；`routeRealtime` = 直接 op → Unsupported（stop_arrivals 不可反推）。
- **TokenSession（自愈式会话）**：`withToken(block)`：有效 token 直用；无/失效 → 互斥重取一次 → 重试 block 一次；再失败 → `Auth`（不循环自愈）。插件侧等价模式见 plugin-authoring.md。
- **DirectionAssembler（方向归一化支点）**：逐方向传输的适配器复用——方向目录 → 并行拉各方向站点 → 合成一个 RouteDetail；任一失败归一 Network/Parse；上游把上/下行建模为两条独立线路时在适配器内按名归并（DirectionId 映射上游 routeId）。
- **ProtocolCodec**：每 op schema（必填/类型/封闭枚举）+ `ignoreUnknownKeys` + 未知枚举→null；`ok:false` 信封→TransitError；`v` 不匹配→Parse。`@Serializable` 协议 DTO 与注解**只**存在于本模块。

## 5. 插件引擎 `:core:plugin-engine`

```kotlin
interface PluginEngine {
    suspend fun load(source: PluginSource, manifest: BackendManifest, host: HostFunctions): LoadedPlugin
}
interface LoadedPlugin {
    suspend fun call(op: String, params: JsonObject): JsonObject   // 信封进、信封出，绝不外抛
    fun close()
}
interface HostFunctions {                                          // 插件唯一 I/O 面
    suspend fun httpRequest(spec: HostHttpRequest): HostHttpResponse
    //  allowlist(glob) 强制；默认 timeout 可被 spec 覆盖；4xx/5xx 不抛（返回 status 让插件判 auth）；
    //  仅传输失败 / 取消 / 白名单违规抛
    fun log(level: HostLogLevel, message: String)                  // 自动前缀插件 id
    suspend fun hmacSha256(secretName: String, data: ByteArray): ByteArray  // 密钥宿主侧解析，永不进 JS 堆
    fun now(): Long
}
```

QuickJsEngine 要点：quickjs-kt 绑定；**每个插件一个 runtime + 单线程 dispatcher 封闭**（QuickJS 非线程安全）；`host` 全局对象由 HostFunctions 绑定；JS 异常 / 超时 / 非 JSON → 归一为信封 `{ok:false, error:{code:"parse"|"network"}}`；协程取消在 host.http 边界检查并传播；`close()` 释放 runtime。PluginSource：ASSET（内置插件，经 SyncPluginAssetsTask 拷入）/ FILE（SAF 安装的 zip 包，PluginZipInstaller 落盘 files/plugins/）。

## 6. 插件协议 allbus.transit/1

完整规范见 [plugin-authoring.md](plugin-authoring.md)。要点：manifest（id/name/version/protocol/capabilities/pollHintSeconds/net/settings/entry/minHostApi）+ `allbus.plugin({manifest, ops})`；每能力一个同名 op；信封 `{v, ok, data|error}`；错误码封闭集 `auth|network|parse|empty|unsupported|backend`；major 内只加可选字段，破坏性 = 新 major；minHostApi 2 预留 `host.io`（推送）与 `host.kv`（插件持久化）。

三种后端形态范例（插件指南附完整 JS）：① 全量快照（模块级缓存一次取数供两个 op）；② 定期到站（仅 stop_arrivals，route 视图靠 Resolver 降级）；③ 登录+token（惰性登录、401 自愈一次）。方向两形态：合并传输→直通拆包；逐方向→assemble；上/下行分立线路→按名归并。

## 7. 数据层 `:core:data`

```kotlin
sealed interface PollKey { data class Arrivals(stopId, routeId?); data class Realtime(routeId, directionId) }

class PollEngine(private val clock: Clock, maxConcurrentFetches: Int = 4) {
    fun <T> observe(policy: RefreshPolicy, key: PollKey, fetch: suspend () -> TransitOutcome<T>): Flow<Realtime<T>>
    fun refresh(key: PollKey)   // conflated 信号
    // 语义（虚拟时间可测）：收集即立即首拉；成功 → Ready(fetchedAt=now) → interval(+jitter) 下一拉；
    // 可重试失败 → Error(error, last=最近 Ready 数据) → retryAfterMs ?: 指数退避(initial..max)；
    // 不可重试 → 发出 Error 后暂停（不再自动拉）；refresh(key) → 立即单次拉（取数中收到 → 完成后立即再拉，不并发堆积）；
    // Ready 期 refresh → Ready(旧, refreshing=true)；Ok([]) → Ready([])；Err(Empty) → Realtime.Empty；
    // 收集停止 → 轮询停止；Error.last 保留旧数据供 UI 横幅；
    // 取数并发受 maxConcurrentFetches 闸门限制（弱网下多行同取排队不齐射；排队只推迟该键本次取数及其后的间隔起点）
}

class RealtimeOrchestrator {   // 推拉统一
    fun stopArrivals(stopId, routeId?, policy): Flow<Realtime<StopArrivals>>
    // streaming 能力可用 → 订阅冷流（取消即断连）；否则 → resolver 经 PollEngine 轮询
}

class TransitClient(registry, selector, orchestrator, resolver) {
    suspend fun routeCatalog(query?): TransitOutcome<List<RouteSummary>>   // 目录内存缓存(TTL)+过滤
    suspend fun route(routeId): TransitOutcome<RouteDetail>
    suspend fun stopSearch(query): TransitOutcome<List<StopSummary>>
    suspend fun notices(cursor, pageSize): TransitOutcome<Page<Notice>>
    fun observeStopArrivals(stopId, routeId? = null, policy = 默认): Flow<Realtime<StopArrivals>>
    fun observeRouteRealtime(routeId, directionId, policy = 默认): Flow<Realtime<RouteRealtime>>
    fun refresh(key: PollKey)
    fun supports(cap: Capability): Boolean
    val backends: List<BackendState>   // Active(manifest) / Disabled(reason)，供设置页
}
```

Repository：Search（目录缓存+过滤）/ Stop / Notice（PagingSource 5 行）/ History / Favorite（Room）/ BackendManager（安装/启停/校验）。

**手动刷新语义矩阵**：Ready 期刷新 → `Ready(旧, refreshing=true)` → 成功 `Ready(新)` / 失败 `Error(err, last=旧)`；可重试 Error 重试 → 立即取数+重置退避；不可重试 Error → 单次取数；弱网超时前 UI 保持 `Ready(旧)` 不闪白；回前台冷流立即首拉（WhileSubscribed 生命周期免费获得）。

## 8. 实时引擎归属与消费者

实时引擎是应用内 data 层模块，以注入的 `CoroutineScope` 驱动。消费者三种：UI 屏（viewModelScope + WhileSubscribed）、小组件（WorkManager 周期/expedited）、到站提醒（:core:alerting 前台 Service 细轮询）。三者共用同一条缝；插件只产出快照，不拥有时间。

## 9. 参考后端与测试服务器

- `docs/transit-api-v1.md`：自研 API 合同（6 端点、错误码映射）。
- `:fixtures`：示例城市数据集（4 线路/约 20 站/eta 四形态/公告 2 页），服务器、插件直测、codec 测试、UI 预览的唯一事实来源。
- `:tools:mockserver`：JVM Ktor 2.3.13(CIO)；`gradlew :tools:mockserver:run [--args:"--port 8080 --host 0.0.0.0"]`；端点级 `?fault=latency|error|empty`；`POST /__control {fault, rate}` 全局旋钮。

## 10. 到站提醒 `:core:alerting` 与小组件 `:widget`

`AlertRule(stopId, routeId?, leadMinutes, enabled)` 存 Room。
- 规则机（纯函数，JVM 虚拟时间测试）：`armed(busId)` → 观测 `observeStopArrivals(stop, route)` → 某车 `eta <= lead` 且 id≠已通知 → 发通知（「X路 预计 N 分钟到站·站点」+ 打开详情/停止提醒）→ `notified(busId)` → 该车到站或过窗 → re-arm；armed 持久化防重启重复提醒；多规则独立。
- 自适应节流（纯策略函数）：无车在窗 → 粗轮询 2–5 分钟（WorkManager 周期）；某车 eta≤15 分钟窗口 → 前台 Service（type=dataSync）30–60 秒细轮询；到站/过窗 → 停服务回粗轮询。不用精确闹钟。
- 权限：`POST_NOTIFICATIONS`(13+)、`FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`；渠道 `arrival_alerts`。
- `:widget`：Glance 钉选站到站卡片；WorkManager 15 分钟周期 + expedited 刷新按钮写 Room 缓存；「N 秒前更新」标注；点击深链。诚实限制：小部件不做 30 秒级新鲜度（系统约束），秒级体验在详情页/通知。

## 11. 持久化

- `:core:database`（Room 2.8.5+KSP）：`search_history`、`browse_history(kind,refId,name,ts,refStopId?,refDirectionId?)`（v4：线路详情退出时记录当前方向/选中站，供历史行实时到站参照；旧行 NULL 优雅降级）、`favorites(type,refId,name,ts,refStopId?,refDirectionId?)`（v3：收藏线路时记录页面所在站点/方向，供主页实时到站参照；旧行 NULL 优雅降级）、`widget_pin`、`alert_rules`、`arrival_cache(stopKey,json,fetchedAt)`（小组件专用;stopKey 含站点段,提醒侧从不读它);五张业务表 v5 起带 backendId?/cityId?(站点归属,旧行 NULL=按主站点解析)。
- `:core:datastore`（键名以 SettingsStore 代码为准）：`active_backend`、`plugin_enabled.<id>`、`backend_config.<id>.<key>`（SECRET/PASSWORD 明文 DataStore，Keystore 加密为 hardening 后续项）、`refresh_interval_override`、`city_directory.<id>`(+`_at` 时间戳)。防重复通知不走 datastore——用 alert_rules 表的 lastNotifiedVehicleId 字段。

## 12. UI 语义重设计

语义组件（:core:designsystem）：`ArrivalBadge(eta)`、`StopTimeline(stops, realtimeBySeq, onStopClick)`、`ArrivalCard(arrival, routeLabel)`、`RealtimeStateView(state)`（Error 带 last → 旧数据+「数据过期·原因」横幅+重试；Empty →「已收班」）、`EmptyState/ErrorState`、`BackendCard(manifest)`。

每屏一个 UiState + StateFlow + WhileSubscribed(5s)；ViewModel 禁 Toast（Snackbar 事件流）。屏与交互：

| 屏 | UiState | 交互 |
|---|---|---|
| Search | catalog/query/results/history | 防抖过滤；点击→详情+写历史 |
| RouteDetail | detail: Outcome / direction / realtime: Realtime / selectedStop | RouteMetaBar 方向切换→flatMapLatest 换键（免费取消）；下拉=refresh；StopTimeline+角标；收藏记录当前站点/方向 |
| StationDetail | stop / arrivals: Realtime / favorite | 收藏切换；下拉刷新 |
| Home | history/favorites/nearby | 三个纵向面板预览（附近/收藏/历史，各≤5 条）+ 折叠顶栏；行数据 = `TransitRowRepository` 拆分的静态流（线路详情 + 提醒规则）+ 实时流（参照站到站 → `RowRealtime`），主页预览与详情页渲染同一个 `RouteListItem`（静态信息与网络状态无关，loading 表现归各列表；实时尾槽为状态提升 Composable，State 在槽作用域内读取 → 实时刷新只重组徽标；行池按语义键去重共享上游：滚出 3s 内重挂续流零网络，60s 内重挂 stale-while-revalidate 先发缓存快照 refreshing=true，超 TTL 诚实回 Loading；提醒规则 DAO Flow 单飞共享；行首帧由条目静态信息打底不闪骨架）；历史行参照站/方向来自线路详情退出时的记录（v4），收藏行来自收藏时记录；主页行不显示到站提醒按钮（详情页才显示）；附近每站一卡（与附近详情共用同一 `NearbyStopCard`，完整线路行，标题行→站点页；候选 = 后端 `stop_nearby` 能力：定位点 → 距离升序站点，ACCESS_COARSE_LOCATION 授权后获取，拒绝/无定位或后端未声明该能力 → 空态+授权引导）；「更多」路由跳转收藏/历史/附近详情页 |
| 面板详情（History/Favorite/Nearby） | PagingSource（DAO LIMIT/OFFSET / 后端候选） | 混合历史分页；收藏「全部收藏」头；附近候选分页；分页未就绪前先渲染主页预览种子 `HomePanelPreview`（同 key `pagedRows` + `animateItem` 插值/删除），行 = 主页预览同一渲染 + 16dp 内边距（与标题/附近卡一致，过渡纯水平位移），铃铛拉上车提醒弹层（落 `alert_rules`），点击行进线路/站点详情 |
| Notices | Paging3 | PagingSource→client.notices |
| Settings | backends: List<BackendState>/activeId/configs | 启停切换；SAF 安装 .js；SettingSpec 表单校验；提醒规则管理 |
| About | aboutlibraries | — |

导航：`MochiNavHost`（依赖取自本地 fork `mochi-compose` 的 `dev-custom` 分支）+ Navigation 3 typed key（`AppRoute : NavKey` 序列化键，`rememberNavBackStack(AppRoute.Main)` 持有并保存返回栈，`entryProvider` 按具体类型注册条目；`AppRoute.Weather` 实现 `MochiNavKey`，键上 `mochiSource` 承载首页天气卡来源变形）。根路由承载 4 个 Tab（首页/公告/设置/搜索，不压栈；各 Tab 用 SaveableStateHolder 保存状态，返回键在非首页 Tab 上先回首页），详情页 `stack.add/removeLast` 走 Mochi 的 iOS 侧推 / 预测性返回转场；`allbus://station/{stopId}?routeId=…` 由 MainActivity 解析并在 `onNewIntent` 续接。每个条目一份 ViewModelStore（`rememberViewModelStoreNavEntryDecorator`，条目离开返回栈后清空），线路/站点详情的路由参数经 Koin `parametersOf` 注入。宿主 `AllBusNavHost` 即入口、**不包 Scaffold**：Scaffold 由各屏自持（首页为自带折叠大标题的 Mochi 骨架，公告/设置/搜索用各屏顶栏），线路/站点/三面板详情/关于也渲染屏内自己的顶栏；浮动玻璃 dock 由宿主持有并 Overlay 在来源层之外（自处理导航栏 insets）。详情页仍保留主页预览种子打底（首帧同源同布局）。文案全资源化（默认 zh-CN + values-en）+ contentDescription + testTag（`search/input`、`route/timeline`、`arrival/badge`、`home/panel-*`、`home/row-*`、`home/nearby-*`…）。

## 13. TDD 纪律与测试清单

栈：JUnit4 + kotlinx-coroutines-test（虚拟时间）+ Turbine + Ktor MockEngine(客户端)/testApplication(服务器) + koin-test + workmanager-testing。本机无模拟器（禁嵌套虚拟化的 VM）：测试须 JVM 本地可跑——Robolectric 允许用于 JVM 功能测试与截图底座（Roborazzi），唯一边界是不涉及模拟器；androidTest（Compose UI/Room DAO/Glance）写好、他机执行。截图回归三件套（Paparazzi/Roborazzi/Preview Screenshot Testing，JVM 免设备）用法见 docs/screenshot-testing.md。

逐模块清单：
- model：EtaSpec、StopOnRouteSpec（seq 严格递增）、TransitErrorSpec（可重试分类）、RealtimeSpec。
- backend：OutcomeSpec；NegotiationSpec（∩host / major 不匹配→Disabled / 未知能力剔除）；CodecSpec（8 op × 有效 fixture→领域 / 缺必填→Parse(报 op 名) / 未知字段容忍 / 未知枚举→null / 错误信封→typed / v 不匹配→Parse）；ResolverSpec（直取 / 推导正确性（seq 数学、eta 透传、无 eta→Unknown、无 detail 缓存→Unsupported）/ 反向 Unsupported）；TokenSessionSpec（首取 / 过期自愈一次 / 失败→Auth / 并发单次刷新）；DirectionAssemblerSpec（合并直通 / 逐方向并行合成 / 失败归一 / 分立归并）。
- mockserver：6 端点 × fixtures；fault 三态；429+Retry-After；`/__control`；合同测试（服务器实际输出→Codec→领域）。
- data：PollEngineSpec（虚拟时间全场景）、OrchestratorSpec（push 优先 / pull 回退 / push 错→Error）、ClientSpec（协商 / 目录 TTL / 刷新入口）、RepositorySpec。
- plugin-engine：EngineSpec（加载 / 调用 / host.http 经 MockEngine 桥 / 白名单违规 / 超时 / 取消 / JS 异常→归一信封 / close 释放）；LoaderSpec（manifest 校验 / minHostApi 拒载）；SecretSpec；IntegrationSpec（reference 经引擎+codec == 直连 codec）；登录+token 范例；方向两形态。
- alerting：AlertRuleSpec（阈值穿越 / 去重 / 到站 re-arm / armed 恢复 / 多规则独立）；SchedulerPolicySpec；通知文案纯函数。
- database/datastore：JVM 可测部分 + DAO androidTest（他机）。
- feature：每 ViewModel Spec（FakeBackend + FakeClock + Turbine；RouteDetail 用 Turbine 证明 flatMapLatest 取消旧轮询）。
- androidTest（他机）：核心屏 Compose 测试（testTag）、Room DAO、Glance 渲染。

## 14. 执行阶段

| 阶段 | 内容 | 验收 |
|---|---|---|
| P0 | docs 三篇；build-logic 约定插件；全部模块创建+依赖；旧 app 保持可构建 | 全模块编译过；旧 UI 可运行 |
| P1 | :core:model + :fixtures + API 规范 | model 测试绿 |
| P2 | :core:backend 全量 | backend 清单全绿 |
| P3 | :tools:mockserver + 合同测试 | 冒烟 curl + 合同绿 |
| P4 | :core:data 全量 | data 清单全绿 |
| P5 | :core:plugin-engine + reference/demo 插件 | 引擎/集成/登录范例/方向两形态绿 |
| P6 | :core:designsystem | 组件测试绿 |
| P7 | feature 六屏 + database/datastore + :app 切换 | 各 VM 测试绿；demo 后端全屏逻辑通 |
| P8 | :core:alerting + :widget + 权限/渠道 | alert 规则机/节流策略绿 |
| P9 | 清理 + androidTest 补全 + 他机清单 | build 绿；删除清单完成 |

## 15. 明确不做（后续项）

`host.io` 推送与 `host.kv`（minHostApi 2）、WASM 引擎、KMP 迁移、Keystore 加密 SECRET、验证码/OTP 登录、目录服务端分页。（附近站点已于 2026-11-19 落地：粗略定位+回退，见 §12 Home 行。）GTFS 侧后续项（实体映射钩子/混合后端/`host.gtfs.*` 宿主函数，均已有预设计形状）见 [gtfs-native.md](gtfs-native.md) §14。

多城市/多后端（城市目录、覆盖路由、跨后端并发查询与收藏）见 [multi-backend.md](multi-backend.md)——身份单位升级为 `Site=(backendId, cityId?)`，`TransitBackend` 接缝与既有 op 零破坏性变更，新能力以可选接口（`CityDirectoryProvider`/`CoverageReporter`）增量接入。

## 16. 风险与缓解

quickjs-kt × AGP9.4.1/compileSdk37 兼容性 → 引擎缝已隔离，回退 Zipline/换绑定库；无模拟器 → JVM 状态测试+组件纯函数测试前置覆盖，视觉他机验证；FGS dataSync Play 政策 → 个人/学习用途，文档说明；KSP 2.3.14（2026-11-13）已含 Kotlin 2.4.x 模块名兼容修复。
