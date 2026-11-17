# 真实数据后端与后端管理（GTFS / GTFS-Realtime）设计

> 状态：2026-11-17 设计提案，待评审后实施。
> 关联：[architecture.md](architecture.md) §4/§7/§9、[transit-api-v1.md](transit-api-v1.md)、[plugin-authoring.md](plugin-authoring.md)、[manual-e2e-checklist.md](manual-e2e-checklist.md)。
> 设计语言沿用 codebase-design：module / interface / seam / adapter / depth / locality。

## 1. 摘要

在现有 `:tools:mockserver` 的位置上落地一个**AllBus Dev Server**：同一套 `allbus-transit-api v1` 合同，背后两个真实存在的适配器——

- `FixtureTransitApi`：现有 `:fixtures` 示例城市（离线、确定、合同基准）；
- `GtfsTransitApi`：拉取真实 GTFS 静态包 + GTFS-Realtime 推送流，在服务端归一并实时计算（真实数据）。

配套一个 `:tools:devserver` 内的**后端管理台**（`/admin` + `/__admin/*`）：数据源切换与探测、静态/实时手动刷新、故障注入、健康度/映射缺失统计、线路/到站/车辆的在线浏览。

关键结论：

1. **应用侧零业务改动**（仅 reference 插件两处小修：网络白名单放宽到私有网段、429 读取 `Retry-After` 头）：v1 JSON 合同不变，`io.allbus.reference` 插件把 endpoint 指向 Dev Server 即可显示真实数据。
2. **GTFS 解析放在服务端，不进 QuickJS 插件**：GTFS-RT 是 protobuf、静态包百万级 `stop_times`，且插件没有定时器——服务端是唯一合理位置。
3. **主推 MBTA（波士顿）作为零门槛真实源**：`cdn.mbta.com` 的 `.pb` 文件无需 API key、无公开硬配额。Metro Transit 与 TransLink 作为一等可配置源支持（前者 GTFS-RT 大概率免 key，后者需免费 key；均以实现期 probe 为准，见 §4）。
4. **一次 `routeDetail` 含全部方向**的既有不变量继续成立：方向来自 GTFS `direction_id`，方向内站点取该方向的**众数行程模式**（modal pattern），变体模式在实时映射时按 `stop_id` 投影并在管理台记「模式未命中」计数。

## 2. 目标与非目标

### 目标

- 用真实城市公交数据驱动 App 的全部 6 个能力：线路目录/详情、线路实时、站点到站、站点搜索、公告。
- 作为**测试后端**：可切换数据源、可注入延迟/错误/空/限流/无车/过期，可离线重放静态包，JVM 全部可测。
- 作为**数据展示后端**：管理台可浏览真实线路/方向/站点/车辆/到站/公告，并显示数据新鲜度与映射缺失。
- 与现有架构同构：深模块、域类型接缝、错误是值、时间归宿主（这里是服务端宿主）。

### 非目标

- 设备端直接解析 GTFS/GTFS-RT（App 仍只认 v1 JSON；QuickJS 不碰 protobuf）。
- 向 App 推送（SSE/WebSocket）；App 侧仍是 PollEngine 轮询。
- 多城市/多机构聚合、历史数据仓库、地图渲染、账号体系。
- 生产级 SLA、鉴权、水平扩展；这是开发/演示后端。

## 3. 现状与约束

- `:tools:mockserver`：Ktor 2.3.13 CIO，从 `:fixtures` 读 JSON，6 端点 + `?fault=` + `/__control`；合同测试用 `ProtocolCodec` 把服务器输出解码回领域模型。
- `:core:backend` 是 **JVM 模块**，`ProtocolCodec` 公开；`:core:model` 零依赖。工具模块可直接依赖二者。
- 应用侧：`io.allbus.reference` 插件声明 6 能力，`endpoint` 默认 `http://localhost:8080`；插件网络白名单为 `http://localhost:8080/*`、`http://10.0.2.2:8080/*`——**LAN IP 目前会被沙箱拒绝**（见 §10）。
- 本机网络：公网 HTTP 站点普遍不可达（`cdn.mbta.com` 返回 403、部分域 DNS 失败），**Maven Central 可达**。因此依赖可验证、源站可达性必须靠实现期 probe，且所有测试不得依赖公网。
- 工具链冻结：Kotlin 2.4.20 / JVM target 17 / Ktor 2.3.13 / kotlinx-serialization 1.7.3。

## 4. 数据源选型

### 4.1 选型标准

1. 有 **GTFS 静态包**与 **GTFS-Realtime**（至少 TripUpdates；理想再含 VehiclePositions + Alerts）；
2. 无硬性调用配额（或免费 key 且配额宽松），不需要商业合同；
3. 覆盖**公交**（本项目是 AllBus），城市尺度适中，数据质量可；
4. 允许缓存/转发展示（附归属声明），不要求 key 才能自测（key 可配置更好）；
5. 时区/夏令时真实存在（能检验时间处理），而非纯 UTC 玩具数据。

### 4.2 候选矩阵

| 源 | 静态 | Realtime | key | 配额 | 公交覆盖 | 置信度 |
|---|---|---|---|---|---|---|
| **MBTA**（波士顿） | `https://cdn.mbta.com/MBTA_GTFS.zip` | `https://cdn.mbta.com/realtime/VehiclePositions.pb`、`TripUpdates.pb`、`Alerts.pb` | **无** | 无公开硬配额；建议 ≥10–15s 轮询 | 公交+地铁+通勤铁路+渡轮，规模大 | 高（CDN 长期公开） |
| **Metro Transit**（明尼阿波利斯/圣保罗） | `https://www.metrotransit.org/importer/gtfs/google_transit.zip` | `https://svc.metrotransit.org/mtgtfs/{vehiclepositions,tripupdates,alerts}.pb` | GTFS-RT 据文档**免 key**；NextTrip v2 需免费订阅 key | 无公开硬配额 | 公交为主，规模适中 | 中（URL 以实现期 probe 为准） |
| **TransLink**（温哥华） | `https://gtfs.translink.ca/v2/gtfsstatic?apikey=…` | `https://gtfs.translink.ca/v2/gtfsrealtime?apikey=…`（**单一合并 feed**） | **需免费 key**（developer.translink.ca 注册） | 未公开硬配额，按门户条款 | 公交+天车+海上巴士 | 中高（key 必需确定；端点以 probe 为准） |
| TTC（多伦多） | 开放数据门户 | 存在 GTFS-RT（待 probe） | 待 probe | 待 probe | 公交+地铁 | 低（未验证） |
| MTA（纽约） | 需注册 key | `http://gtfsrt.prod.obanyc.com/{vehiclePositions,tripUpdates,alerts}` 免 key | 静态需 key | 无公开硬配额 | 以地铁为主，公交按公司分 feed | 中（不适合 AllBus 演示） |

结论：

- **默认真实源 = MBTA**：唯一「零注册、零 key、公交覆盖大」的高置信选项，符合「没有 API 调用限制」的首要诉求。
- **Metro Transit / TransLink 一等支持**：`sources.json` 数据化配置，key 从环境变量读取；TransLink 的合并 feed 形态（一个 `FeedMessage` 同时含三类实体）由解码器天然吸收。
- 用户若坚持 Metro Transit/TransLink 优先，只需切换 `--source`；代码不因默认源而分叉。
- **归属与再分发**：管理台页脚与 `/__admin/status` 输出 `attribution`；下载的静态包/RT 原文件只落 `build/devserver/`（gitignore），不入库、不再分发。

### 4.3 可达性验证（实现第一步，不做假设）

```bash
# 静态（HEAD 看 size/Last-Modified）
curl -sSI https://cdn.mbta.com/MBTA_GTFS.zip | head
# 实时（GET 前 16 字节即可确认 200 + application/octet-stream）
curl -sS -r 0-15 -D - -o /dev/null https://cdn.mbta.com/realtime/VehiclePositions.pb
```

Dev Server 启动时对当前源做一次 `probe`（见 §8.2），把 status/字节数/耗时/Content-Type 写进管理台；失败不崩，回落 `fixtures` 并给出可读原因。

## 5. 总体架构与接缝

```
                        ┌──────────────────────────── :tools:devserver ───────────────────────────┐
App/插件/curl ──/v1──▶  │ HttpShell(状态码/故障注入/JSON 编码)                                      │
                        │      │                                                                  │
                        │      ▼                                                                  │
                        │  TransitApi(接缝,6 方法,领域类型)                                        │
                        │      ├── FixtureTransitApi ── :fixtures(经 ProtocolCodec 解码校验)      │
                        │      └── GtfsTransitApi ── GtfsStaticIndex ⇄ GtfsRealtimeCache           │
                        │                                   ▲                  ▲                     │
                        │                                   │                  │                     │
                        │                         GtfsIngestor(zip/CSV)   RtDecoder(protobuf)      │
                        │                                                                          │
                        │  Admin: /admin(静态 SPA)  /__admin/*(SourceManager/Diagnostics/Faults)   │
                        └──────────────────────────────────────────────────────────────────────────┘
                                                     │
                                     GTFS 静态 zip / GTFS-RT .pb（上游，缓存到 build/devserver/）
```

### 5.1 接缝裁定

**`TransitApi` = v1 六个操作，参数/返回值全部是 `:core:model` 领域类型**，不出现 JSON：

```kotlin
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data object NotFound : ApiResult<Nothing>                       // → 404 → 客户端 empty
    data class Failed(val reason: String, val retryAfterMs: Long? = null) : ApiResult<Nothing> // → 503
    data class Corrupt(val reason: String) : ApiResult<Nothing>     // → 500(服务端/映射缺陷)
}

interface TransitApi {
    suspend fun routes(query: String?): ApiResult<List<RouteSummary>>                 // null=全量目录
    suspend fun route(routeId: String): ApiResult<RouteDetail>                        // 全部方向
    suspend fun realtime(routeId: String, directionId: String): ApiResult<RouteRealtime>
    suspend fun arrivals(stopId: String, routeId: String?, limit: Int?): ApiResult<StopArrivals>
    suspend fun stops(query: String?): ApiResult<List<StopSummary>>
    suspend fun notices(page: Int, pageSize: Int): ApiResult<Page<Notice>>
}
```

为什么是领域类型而不是 `JsonObject`（备选方案见 §14）：

- **深**：调用者（HTTP 壳、管理台、测试）只学 6 个方法；GTFS 解析、模式选择、时区、日历、RT 索引全部在接缝之后。
- **不变量免费**：`RouteDirection` 的 `seq == 下标`、`Eta.In > 0`、`RouteDetail` 至少一个方向由模型 `init` 保证；映射错误在构建时暴露。
- **测试面就是接缝**：契约测试从 HTTP 输出 → `ProtocolCodec` → 领域，再与接缝返回值比对（round-trip）。
- **两个适配器才立缝**：fixtures 与 GTFS 真实存在；未来原生内置后端可直接复用。

### 5.2 一个服务器，两个源

保留原 mockserver 的全部行为（fixtures、fault、`/__control`），把模块重命名为 `:tools:devserver`：

- `--source fixtures`（默认）= 与今天完全一致的离线行为；
- `--source mbta|metrotransit|translink` = 真实数据；
- 运行中经管理台切换源，原子替换运行时；切换失败保留上一个可用运行时。

不建议新开第二个服务器模块：HTTP 壳、故障注入、合同测试、管理台只应存在一份（locality）。

## 6. 深模块设计

### 6.1 静态侧：`GtfsIngestor` + `GtfsStaticIndex`

```kotlin
/** 一次性深模块:zip + CSV + 日历 + 模式选择 → 不可变索引。 */
class GtfsIngestor(private val csv: Csv = Csv(), private val log: DiagLog) {
    fun ingest(zip: Path, zoneOverride: ZoneId? = null): GtfsStaticIndex
}

class GtfsStaticIndex internal constructor(
    val agency: AgencyInfo,                     // name, timezone, feedVersion, feedStart/End
    val routeDetails: Map<String, RouteDetail>, // 预构建:目录+全部方向+有序站点
    val stopSummaries: Map<String, StopSummary>,
    private val trips: Map<String, TripMeta>,   // tripId → route/direction/pattern/service/headsign/gtfsSeqs
    private val patterns: Map<PatternId, Pattern>,
    private val stopTrips: Map<String, IntArray>, // stopId → trip 下标(用于时刻表回退)
) {
    fun route(id: String): RouteDetail?
    fun searchRoutes(query: String?): List<RouteSummary>
    fun searchStops(query: String?): List<StopSummary>
    fun trip(tripId: String): TripMeta?
    fun stopIndexInTripPattern(trip: TripMeta, stopId: String): Int?
    fun stopIndexInModalPattern(trip: TripMeta, stopId: String): Int?   // 实时 atStopSeq 用
    fun scheduledTime(trip: TripMeta, patternIndex: Int): Int?          // 服务日秒数,可 >86400
    fun scheduleHorizon(stopId: String, now: Instant, horizon: Duration): List<ScheduledDeparture>
}
```

**摄入算法**（单次顺序读 zip，内存紧凑）：

1. `agency.txt` → `agency_timezone`（多机构不一致则告警取第一个；`--tz` 可覆盖）、`feed_info.txt` → feed_version。
2. `trips.txt` → `TripMeta`（route_id、direction_id、service_id、trip_headsign）。`direction_id` 缺失时按 headsign 分组并分配 0/1。
3. `stop_times.txt` 按 `trip_id` 分组流式处理（规范要求按 trip 排序；检测到 trip 非连续时回退全量分组并告警）：**pattern 指纹 = 有序 `stop_id` 序列**（不含 `stop_sequence`，避免不同 trip 的编号差异把同一物理路径碎片化）；每个 trip 保存 `patternId + 对齐的 gtfsSeqs IntArray + 时间 IntArray(各站到/发秒数)`。唯一 pattern 通常只有数百个。
4. `routing`：对每个 `(route_id, direction_id)` 选 **trip 数最多的 pattern** 作为 `RouteDetail.directions[].stops`；`direction.name/headsign` 取该方向 trip 的最常见非空 headsign。
5. `stops.txt`：`location_type ∈ {0, 空, 4}` 且出现在某 pattern 中才入站表；`stop_name`、可选 `stop_lat/lon`。
6. `calendar.txt` + `calendar_dates.txt` → `ServiceCalendar`（周掩码 + 日期范围 + 例外集合），按需计算某日是否运营（而非展开无限日历）。
7. `firstBus/lastBus`：方向众数 pattern 首站的 min/max 秒数；`≥24h` 归一到 `HH:mm`（例 `25:10 → 01:10`）。
8. 丢弃无 trip 的线路、无有效站点的方向（`RouteDetail` 要求至少一个方向且站点非空）；route_id 跨机构重复则启动失败并给出可读错误。
9. `frequencies.txt` 存在时打标：这些线路的时刻表回退是近似值（管理台显示提示）。

**内存预算**（MBTA 级：数千站、数百线路、百万级 stop_times）：每 trip 的 `IntArray` ≈ 每站 4B；总计约 10–30MB，加索引目标 < 200MB；`applicationDefaultJvmArgs = ["-Xmx1g"]`。可选 `--routes`/`--route-type` 过滤进一步收敛。

**CSV**：自研 RFC4180 子集解析器（引号、逗号、CRLF、BOM、字段内换行），不引入依赖；独立单测覆盖。

### 6.2 实时侧：`GtfsRealtimeCache`

```kotlin
class GtfsRealtimeCache(
    private val index: GtfsStaticIndex,
    private val client: HttpClient,          // CIO + followRedirects + ContentEncoding
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val config: RtConfig,            // pollSeconds, staleAfter, per-feed timeout
    private val log: DiagLog,
) {
    fun snapshot(): RtSnapshot?              // null = 从未成功轮询
    fun health(): List<FeedHealth>
    fun start()
    fun stop()
}

data class RtSnapshot(
    val fetchedAt: Instant,
    val vehiclesByRoute: Map<RouteDirectionKey, List<RtVehicle>>,
    val vehiclesByTrip: Map<String, RtVehicle>,
    val tripUpdatesByTrip: Map<String, RtTripUpdate>,
    val predictionsByStop: Map<String, List<RtPrediction>>,
    val alerts: List<RtAlert>,
    val stats: RtStats,                      // unknownTrips / patternMisses / staleVehicles / skipped
)
```

行为（深在内部）：

- 每 `pollSeconds`（默认 15s，下限 10s）并发拉取该源的所有 feed；**单 feed 失败不拖垮其他 feed**；一条 feed 失败时保留其上一份数据与其 age，健康度标红。
- 支持 `ETag`/`If-Modified-Since`；304 → 复用上一份解码结果。cache 内部按 feed 保存上一份成功结果，快照由各 feed 的最新成功结果合成（一个 feed 失败/304 不影响其他 feed 的新数据）。
- 解码 `FeedMessage`（`org.mobilitydata:gtfs-realtime-bindings:0.2.0`，已验证 Maven Central 可达，含 GTFS-RT v2 字段），把三类实体归一为紧凑记录；**一次刷新只构建一次索引，原子替换快照**，读请求永不阻塞。
- `timestamp` 超过 10 分钟的车辆不计入（`staleVehicles++`）；feed 整体超过 `staleAfter = max(3×poll, 90s)` 时快照标记为过期（线路实时 API 返回 503；到站降级为时刻表，见 §7.5）。
- 停止：取消轮询协程；静态包重载时整体重建 cache（trip_id 必须与新静态包一致）。
- 已知限制：`ADDED`/重复行程若无静态 trip 则跳过（计数进 `unknownTrips`）；频率制线路时刻表回退为模板时间。

### 6.3 适配器：`GtfsTransitApi`

六方法把索引/快照翻译为领域类型。核心职责与边界：

- **目录/详情/搜索**：纯静态，O(1)/O(n) 内存查询；详情预构建，避免每次排序。
- **线路实时**：快照按 `(route, direction)` 取车；`atStopSeq` = 该车 trip 的 `current_stop_sequence` 对应 stop 在**众数 pattern** 的下标（变体 pattern 用 `stop_id` 投影；投影不到则跳过 + `patternMisses++`）。**环线重复站**：投影时取与该 trip 自身 pattern 下标最接近的那次出现，不取首次出现。
- **站点到站**：优先 TripUpdates 预测（精确到站）；零预测时回退静态时刻表（`scheduledAt`）；未知站 → NotFound；无任何当日在班次 → NotFound（「已收班」）。
- **公告**：Alerts → Notice（过滤过期、按严重度置顶、分页）；无 alerts feed → 200 空页。
- **映射失败**：适配器不向 HTTP 壳抛异常；上游形状异常（缺 trip/pattern 等）按 §7 规则跳过并计数，领域不变量破坏 → `Corrupt`（500）。
- **过期/未就绪**：线路实时在快照为 null 或超 `staleAfter` 时 → `Failed`（HTTP 503 + `Retry-After: 30`），让 App 进入可重试 Error 而非显示假数据；**到站不 503**，降级为时刻表（离线静态模式仍可用）；缺失通知源不是错误，返回空页。

### 6.4 Fixture 适配器（重构后）

```kotlin
class FixtureTransitApi(private val fixtures: FixtureStore, private val codec: ProtocolCodec) : TransitApi
```

- 读 fixture JSON → 包一层 `{v:1, ok:true, data:…}` → `ProtocolCodec` 解码为领域类型。**fixtures 每次使用都经过生产解码器校验**（fixture 损坏立刻以 Parse 暴露）。
- 查询过滤/`routeId`/`limit` 在领域层做（与今天 mockserver 行为一致）。
- 缺失 fixture：目录 → `Corrupt`（500，编程错误）；具体资源 → `NotFound`（404）。

### 6.5 管理模块

```kotlin
interface SourceManager {
    fun status(): SourceStatus
    fun api(): TransitApi                 // 稳定门面:内部原子读当前运行时,切换对调用者不可见
    suspend fun switchTo(sourceId: String): Result<Unit>
    suspend fun reloadStatic(): Result<Unit>
    suspend fun refreshRealtime(): Result<Unit>
    suspend fun probe(sourceId: String): ProbeReport
}

sealed interface SourceStatus {
    data class Loading(val sourceId: String, val phase: String) : SourceStatus
    data class Ready(
        val sourceId: String, val static: StaticStats, val rt: RtStatus, val since: Instant,
        val pendingSource: String? = null,      // 后台正在 prepare 的候选源(当前源继续服务)
        val lastSwitchError: String? = null,    // 最近一次切换失败的提示
    ) : SourceStatus
    data class Failed(val sourceId: String, val error: String,
                      val lastReady: String?) : SourceStatus   // 失败时仍可服务上一个运行时
}
```

- `SourceManager` 同时管理「当前用于服务的运行时」与「候选源的加载」；切换是 **prepare → swap**，失败不破坏现有服务。
- 启动时同步加载初始源（终端打印进度），保证 `/v1` 从第一次响应起就是完整数据；运行中切换异步进行，`/v1` 始终读旧运行时直到原子替换完成。
- `Diagnostics`：`DiagLog` 环形缓冲（最近 500 条）+ `Metrics`（各端点计数/错误/最近耗时）+ 映射统计 + JVM heap。
- `Faults`：延续 `MockState` 的 `/__control`，新增 `zero`（200 空集合，测「暂无」）与 `stale`（503，测过期错误）。

## 7. GTFS → v1 映射规范

### 7.1 静态

| GTFS | v1 / 领域 | 规则 |
|---|---|---|
| `routes.route_id` | `RouteSummary.id` | 原样字符串；跨机构重复 → 启动失败 |
| `route_short_name` / `route_long_name` | `name` / `longName` | name 取 short（空则 long，再空则 id）；long 与 name 相同则省略 |
| `trips.direction_id` | `RouteDirection.id` | **不透明** `"<routeId>:<dir>"`，内部用映射表，不解析字符串 |
| `trip_headsign` | `headsign` / `name` | 方向内最常见非空 headsign；name 兜底「方向 1/2」 |
| 方向众数 pattern 的 `stop_times` | `stops[]` | 按 `stop_sequence` 排序，`seq = 下标 0..n-1` |
| `stops.stop_id/name/lat/lon` | `StopSummary` | 仅收录出现在 pattern 的 `location_type∈{0,4}` 站 |
| `stop_name` / `stop_code` | 站点搜索 | 大小写不敏感子串，最多 50 条；空查询返回空 |
| `calendar` + `calendar_dates` | 运营日判定 | 周掩码 + 范围 + 例外；按日期惰性判定 |
| `stop_times` 首站时间 | `firstBus` / `lastBus` | min/max；≥24h 归一为 `HH:mm` |
| `fare_attributes` / `fare_rules` | — | 省略（GTFS 票价是结构化规则，v1 `fare` 是文案；不强行拼） |

### 7.2 车辆（VehiclePositions → `route_realtime`）

| GTFS-RT | 领域 / wire | 规则 |
|---|---|---|
| `trip.route_id` + `trip.direction_id` | 分组键 | 缺 trip/route → 跳过 + 计数 |
| `current_stop_sequence` | `atStopSeq` | 在该 trip 的 `gtfsSeqs` 中定位下标 → 对应 pattern `stop_id` → 投影到众数 pattern 下标 |
| `current_status` | `status` | `STOPPED_AT → AT_STOP`；`INCOMING_AT/IN_TRANSIT_TO → MOVING`；缺失 → `MOVING` |
| `occupancy_status` | `occupancy` | `EMPTY→empty`；`MANY_SEATS_AVAILABLE→few`；`FEW_SEATS_AVAILABLE/STANDING_ROOM_ONLY→many`；`CRUSHED_STANDING_ROOM_ONLY/FULL→full`；`NO_DATA/NOT_BOARDABLE/NOT_ACCEPTING→省略` |
| `vehicle.label` / `vehicle.id` | `label` / `VehicleId` | label 优先；id 缺失用 `trip_id` 兜底 |
| TripUpdates 中该 trip 下一站预测 | `eta` | 分钟向上取整，0 → wire `etaMinutes: 0`（AtStop）；无预测 → 省略（App 显示「N 站外」） |
| `timestamp` | 新鲜度 | 超过 10 分钟视为过期车辆，不计入 |

### 7.3 到站（TripUpdates → `stop_arrivals`）

- 对每个 `stop_time_update.stop_id == 请求站`（缺 `stop_id` 时用该 trip 的 pattern 按 `stop_sequence` 解析）：
  - `trip.schedule_relationship = CANCELED` 或 `stop_time_update.schedule_relationship = SKIPPED` → 跳过；
  - 预测时刻 = `arrival.time` 或 `departure.time`；缺绝对时间则用静态时刻 + `stop_time_update.delay` 或 trip 级 `delay`；
  - `etaMinutes = ceil((predictedAt − now)/60)`，钳到 ≥0；0 → `AtStop`；
  - `stopsAway` = 该预测在该 **trip 自身 pattern** 的下标 − 车辆当前下标（VP join 可得时）；不可得则省略；
  - `vehicleId/label/occupancy` 从 VP 按 `trip_id` 或 `vehicle.id` join。
- 按 `(route, direction)` 分组，组内按预测时刻升序；`limit` 缺省时每组最多 6 条。
- **回退**：该站 RT 预测为 0 条时，用静态时刻表给出 horizon（默认 180 分钟）内的下一班，`scheduledAt` 输出；仍为 0 → `NotFound`（已收班）。
- 去重：同一 trip 同一站只保留最早预测。

### 7.4 公告（Alerts → `notices`）

| GTFS-RT | 领域 |
|---|---|
| `header_text` / `description_text` | `title` / `body`（取首个 translation，优先 `en`；去 HTML 标签、压缩空白） |
| `active_period[0].start` | `publishedAt`（缺失则 header timestamp；再缺省略） |
| `severity_level == SEVERE` | `pinned = true`（wire 字段 `isPinned`） |
| `active_period` | 过滤：已过期的不返回；开始时间在最近 7 天内的仍返回 |
| 分页 | pageSize 20；排序 pinned 优先 → publishedAt 倒序 → id；`hasMore` |

### 7.5 空/错误语义矩阵（与 v1 对齐）

| 场景 | HTTP | wire | App 状态 |
|---|---|---|---|
| 未知线路/站点/方向 | 404 | — | `empty` → 已收班/不存在 |
| 站存在、此刻无车但当日仍有班次 | 200 | 空 `arrivals` | `Ready([])` 暂无 |
| 站存在、当日已无班次且无 RT | 404 | — | `empty` 已收班 |
| 线路存在、方向当前无车 | 200 | `vehicles: []` | `Ready([])` |
| 线路实时：RT 快照未就绪/过期 | 503 + `Retry-After: 30` | — | 可重试 Network |
| 到站：RT 快照未就绪/过期 | 200 时刻表回退 / 404 | `scheduledAt` 或空 | `Ready([])` / 已收班 |
| 上游 429 | 503 + 上游 `Retry-After` | — | 可重试 Network（尊重退避） |
| 上游 5xx / 传输失败 | 503 | — | 可重试 Network |
| 映射 bug / 不变量破坏 | 500 | 文本 | Parse（不可重试） |
| 故障注入 `zero` | 200 | 空集合 | `Ready([])` |
| 故障注入 `empty` | 404/410 | — | `empty` 已收班 |
| 故障注入 `stale` | 503 | — | 可重试 Network |

`zero` 只对集合类端点（目录/实时/到站/搜索/公告）生效；线路详情返回正常数据（`RouteDetail` 不变量不允许空方向）。

### 7.6 时间与时区

- 时区来自 `agency.txt`（`--tz` 可覆盖）；所有 GTFS `HH:mm:ss` 视为**服务日当地时间**。
- 服务日 D 的 `25:10` = `D+1 01:10`；时刻表回退扫描 D−1/D/D+1 以覆盖跨夜班。
- RT 绝对时间（`time`、`timestamp`）直接为 epoch 秒，不经时区换算。
- wire `scheduledAt/publishedAt` 输出带源时区偏移的 ISO-8601；`firstBus/lastBus` 输出 `HH:mm`。
- 日历/夏令时用 `ZoneId` 计算，不硬编码偏移。

## 8. 后端管理台（Backend Admin）

### 8.1 页面（`/admin`，单页静态资源，零构建）

| Tab | 内容 | 数据来源 |
|---|---|---|
| 概览 | 当前源/状态、静态包版本与规模、各 RT feed 健康度（状态/字节/实体数/年龄）、请求计数、JVM heap、归属声明 | `/__admin/status` |
| 浏览 | 线路搜索 → 线路详情（方向切换 + 有序站点 + 实时车辆）→ 点站看到站；原始 JSON 折叠面板 | `/v1/*`（自吃狗粮） |
| 数据源 | 源卡片、probe 按钮、切换、刷新静态/实时、导入本地 zip、key 掩码显示 | `/__admin/sources`、`/__admin/probe` 等 |
| 故障 | fault 类型/概率/延迟；一键恢复；`zero/stale` 说明 | `/__admin/faults` |
| 诊断 | 最近日志（级别过滤）、映射统计（unknownTrips/patternMisses/staleVehicles）、RT 实体抽样 | `/__admin/logs`、`/__admin/rt/entities` |

实现约束：原生 HTML/CSS/JS + fetch，无 CDN、无框架、无构建链；中文界面；时间/数字本地化；深色/浅色跟随系统（CSS `prefers-color-scheme`）。

### 8.2 管理 API（`/__admin/*`）

| 方法/路径 | 作用 |
|---|---|
| `GET /health` | `{status: ready\|loading\|failed, source, since}`（供脚本/探活） |
| `GET /__admin/status` | 全量状态：source、static stats、feed health、rt stats、metrics、faults、attribution |
| `GET /__admin/sources` | 源列表（不含明文 key） |
| `POST /__admin/source` | `{"id":"mbta"}` 切换源（加载中返回 409；失败保留旧运行时） |
| `POST /__admin/static/refresh` | 条件请求重拉静态包并重建索引 |
| `POST /__admin/static/import` | 上传本地 zip（multipart）作为当前源静态包（离线演练） |
| `POST /__admin/realtime/refresh` | 立即轮询一次 RT |
| `POST /__admin/probe` | `{"id":"mbta"}` 只探测不发车（status/bytes/ms/contentType），结果进日志 |
| `POST /__admin/faults` | `{"fault":"none\|latency\|error\|empty\|rate_limit\|zero\|stale","rate":1.0}` |
| `GET /__admin/logs?level=&limit=` | 环形日志 |
| `GET /__admin/rt/entities?type=vehicle\|trip_update\|alert&limit=100` | 解码后的 RT 实体抽样（调试映射） |

### 8.3 安全与礼貌

- 默认 `--host 127.0.0.1`；需要真机联调时 `--host 0.0.0.0`。
- `/admin` 与 `/__admin/*` **默认仅回环地址可访问**；`--admin-public` 才放开（管理台顶部显示醒目警告）。
- 变更类 POST 要求 `Content-Type: application/json`（拒绝表单 CSRF；multipart 导入例外），并校验 `Origin`（若存在）为同源。
- 兼容保留原 `POST /__control`（与 `/__admin/faults` 等价），现有脚本/清单不破坏。
- 上游 key 只从环境变量/本地 `sources.local.json` 读取；状态/日志一律掩码（`apikey=***`）。
- 轮询下限 10s；单进程单客户端；带 `User-Agent: AllBus-DevServer/0.1 (+local testing)`；支持条件请求。
- 管理台自身的浏览请求带 `X-AllBus-NoFault: 1`，避免注入中的故障把管理台也打挂；该头不改变 `/v1` 对 App/curl 的语义。
- 静态包/RT 原文件只落 `build/devserver/`（已有 `build/` gitignore），不提交。

## 9. 配置与运行

### 9.1 模块与依赖

- `:tools:mockserver` → **`:tools:devserver`**（包名 `io.allbus.tools.devserver`；`git mv` + settings/docs 同步）。
- 依赖：`:core:model`、`:core:backend`（fixture 解码 + 合同测试）、`:fixtures`、Ktor server CIO/core、Ktor client CIO、kotlinx-serialization-json、`org.mobilitydata:gtfs-realtime-bindings:0.2.0`（传递 protobuf-java 4.34.0）、slf4j-simple。
- `applicationDefaultJvmArgs = ["-Xmx1g"]`。

### 9.2 CLI

```bash
./gradlew :tools:devserver:run --args="--source fixtures"
./gradlew :tools:devserver:run --args="--source mbta --host 0.0.0.0 --port 8080"
./gradlew :tools:devserver:run --args="--source metrotransit --poll-seconds 15"
# 离线：跳过静态下载，直接吃本地 zip；RT 仍尝试（不可达则仅静态浏览/时刻表回退）
./gradlew :tools:devserver:run --args="--source mbta --static-file build/mbta-gtfs.zip"
```

| 参数 | 默认 | 说明 |
|---|---|---|
| `--source` | `fixtures` | `fixtures \| mbta \| metrotransit \| translink` |
| `--host` / `--port` | `127.0.0.1` / `8080` | 真机联调需 `0.0.0.0` |
| `--data-dir` | `build/devserver` | 静态包/RT 缓存、本地源覆盖、日志 |
| `--poll-seconds` | `15` | RT 轮询；下限 10 |
| `--static-max-age-hours` | `24` | 缓存静态包复用时长 |
| `--refresh-static` | false | 启动时强制重拉静态包（忽略缓存年龄） |
| `--static-file` | — | 直接使用本地 zip（跳过下载） |
| `--tz` | 取自 agency | 覆盖时区（调试用） |
| `--routes` / `--route-type` | 全部 | 只摄入指定线路/类型（降内存/提速） |
| `--arrivals-horizon-min` | `180` | 时刻表回退 horizon |
| `--admin-public` | false | 放开管理台到非回环 |
| `--latency` | `3000` | `fault=latency` 的延迟毫秒 |

### 9.3 `sources.json`（资源内默认 + 本地覆盖）

```json
{
  "sources": [
    {
      "id": "mbta", "name": "MBTA 波士顿", "timezone": "America/New_York",
      "attribution": "Data: MassDOT / MBTA",
      "static": { "url": "https://cdn.mbta.com/MBTA_GTFS.zip" },
      "realtime": [
        { "type": "vehicle_positions", "url": "https://cdn.mbta.com/realtime/VehiclePositions.pb" },
        { "type": "trip_updates",      "url": "https://cdn.mbta.com/realtime/TripUpdates.pb" },
        { "type": "alerts",            "url": "https://cdn.mbta.com/realtime/Alerts.pb" }
      ]
    },
    {
      "id": "metrotransit", "name": "Metro Transit 双子城", "timezone": "America/Chicago",
      "attribution": "Data: Metropolitan Council / Metro Transit",
      "static": { "url": "https://www.metrotransit.org/importer/gtfs/google_transit.zip" },
      "realtime": [
        { "type": "vehicle_positions", "url": "https://svc.metrotransit.org/mtgtfs/vehiclepositions.pb" },
        { "type": "trip_updates",      "url": "https://svc.metrotransit.org/mtgtfs/tripupdates.pb" },
        { "type": "alerts",            "url": "https://svc.metrotransit.org/mtgtfs/alerts.pb" }
      ]
    },
    {
      "id": "translink", "name": "TransLink 温哥华", "timezone": "America/Vancouver",
      "attribution": "Data: TransLink Open Data",
      "static": { "url": "https://gtfs.translink.ca/v2/gtfsstatic", "apiKeyParam": "apikey",
                  "apiKeyEnv": "ALLBUS_TRANSLINK_KEY" },
      "realtime": [
        { "type": "all", "url": "https://gtfs.translink.ca/v2/gtfsrealtime", "apiKeyParam": "apikey",
          "apiKeyEnv": "ALLBUS_TRANSLINK_KEY" }
      ]
    }
  ]
}
```

- `type: all` 表示单个合并 `FeedMessage`（TransLink 形态）：解码后按实体类型归类。
- URL 的准确性以实现期 probe 为准；配置是数据，不需要改代码。
- 本地覆盖：`<data-dir>/sources.local.json` 同结构、按 id 覆盖（含 URL/key），不入库。

## 10. 应用侧接线（最小改动）

1. **放宽 reference 插件网络白名单**（`plugins/reference/.../plugin.json` 与 `main.js` 内联 manifest 同步）：

   ```json
   "net": [
     "http://localhost:*/*", "http://127.0.0.1:*/*", "http://10.0.2.2:*/*",
     "http://192.168.*", "http://10.*", "http://172.*"
   ]
   ```

   原因：白名单是静态 manifest，物理设备用 LAN IP 目前会被 `PLUGIN_ERROR:allowlist` 拒绝。只放行回环/私有网段（glob 无法表达精确的 172.16–31 区间，`http://172.*` 为近似），不放行任意公网。

2. **参考插件 429 分支读头**：把硬编码的 `retryAfterMs: 30 * 1000` 改为 `Number(r.headers["retry-after"] ?? 30) * 1000`，与 v1 §1「尊重 Retry-After 秒」对齐（一行改动）。

3. **使用方式**：Settings → 启用并激活 `io.allbus.reference` → endpoint 填：
   - 模拟器：`http://10.0.2.2:8080`
   - 真机：`http://<主机 LAN IP>:8080`（管理台概览页显示可复制的地址）
   - 默认值 `http://localhost:8080` 已由 manifest 提供，桌面/同机场景零配置。

4. **其余零改动**：v1 合同、`ProtocolCodec`、插件其余 JS、App 各屏均不需要改；真实数据与 fixtures 走同一条接缝。

5. 文档同步：`manual-e2e-checklist.md` 增加「真实源」章节（线路覆盖/英文站名预期/收班语义/降级横幅）。

## 11. 测试策略（全部 JVM 本地）

| 模块/测试 | 覆盖 |
|---|---|
| `CsvReaderSpec` | 引号/逗号/CRLF/BOM/字段内换行 |
| `GtfsTimeSpec` | `HH:mm:ss`、`25:10` 跨日、非法值 |
| `GtfsCalendarSpec` | 周掩码/范围/例外增删、跨 DST 日期（America/New_York） |
| `GtfsIngestorSpec` | 迷你 feed：众数 pattern、方向/headsign、`seq==下标`、first/last（含跨夜）、无 trip 线路剔除、重复 id 报错 |
| `PatternProjectionSpec` | 变体 trip → 众数 pattern 投影；投影失败计数 |
| `RtDecoderSpec` | VP 状态/占用映射、TU 绝对时间与 delay、Alerts 文本/过滤/置顶 |
| `GtfsTransitApiSpec` | 6 方法 happy path 与 NotFound；§7.5 空/错误矩阵；limit/query；RT 未就绪/过期 |
| `RtCacheSpec` | 虚拟时间轮询、单 feed 失败隔离、304、原子替换、取消、过期判定 |
| `WireSpec` | 领域 → v1 JSON：Eta 五形态、占用/状态小写、ISO 偏移、可选字段省略 |
| `ContractSpec` | `testApplication` 起 GTFS 适配器（迷你 feed）→ HTTP → `ProtocolCodec` → 领域 == 接缝返回值；fixtures 适配器同 |
| `AdminApiSpec` | status/sources/switch/probe/faults/logs；切换失败保留旧运行时；非回环 403；非 JSON POST 415 |
| `FaultSpec` | `none/latency/error/empty/rate_limit/zero/stale` 七态 |
| `SourceManagerSpec` | prepare→swap、并发切换 409、静态重载重建 RT cache |

数据装置：

- `src/test/resources/mini-gtfs/*.txt`：自造 2 线路/3 方向/约 12 站/跨夜班/日历例外；测试内 zip 打包，不引入二进制。
- RT 用 bindings 的 Builder **程序化构造** `FeedMessage`，不存 `.pb` 文件。
- 可选网络冒烟：`-DrunNetworkTests=true` 才跑的真实源 probe（CI 默认跳过）。
- 性能基准（手动）：MBTA 静态摄入 < 15s、RT 单轮解码 < 300ms、heap < 1GB。

## 12. 实施阶段

| 阶段 | 内容 | 验收 |
|---|---|---|
| **G0 接缝与迁移** | `:tools:mockserver` → `:tools:devserver`；`TransitApi` 接缝；`FixtureTransitApi`（经 ProtocolCodec）；HTTP 壳/故障/合同测试全保留；`/health` + 管理台空壳 | 现有 mockserver 测试全绿；`--source fixtures` 行为逐端点一致 |
| **G1 静态真实数据** | `CsvReader`、`GtfsIngestor`、`GtfsStaticIndex`、`GtfsTransitApi` 的目录/详情/搜索/时刻表回退到站/空公告；迷你 feed 单测 | 静态端点（含时刻表回退到站）对真实静态包可用；`GtfsIngestorSpec` 全绿；合同测试绿 |
| **G2 真实实时** | bindings 依赖；`RtDecoder`、`GtfsRealtimeCache`、线路实时、到站预测、公告；过期/清空语义 | `RtCacheSpec`/`GtfsTransitApiSpec` 全绿；真实源在线可见车辆与到站 |
| **G3 管理台** | `/admin` 五 Tab；`/__admin/*` 全量；回环限制/掩码/CSRF 校验；日志与映射统计 | `AdminApiSpec` 全绿；浏览器完成「切换源→浏览线路→看到站→注入故障→恢复」闭环 |
| **G4 真实源接入** | `sources.json` 三源；probe 实测与 URL 修正；静态缓存/条件请求；`--static-file`；文档 + e2e 清单 | MBTA 全流程通过；Metro Transit/TransLink 至少 probe 与静态摄入通过（有 key 时全流程） |
| **G5 打磨（可选）** | 离线 RT 录制/重放、`--routes` 过滤、性能基准、管理台复制地址/归属页 | 录制回放无网可演示；基准达标 |

每阶段保持「`./gradlew build` 全绿 + 本机 JVM 测试全绿」；App 侧改动仅限 reference 插件白名单/429 读头两处。

## 13. 风险与缓解

| 风险 | 缓解 |
|---|---|
| 公网源在本机/用户网络不可达或政策变化 | 启动 probe + 管理台显式报错；`--static-file` 离线静态；fixtures 永远可用；不把源可达性写死为测试前提 |
| TransLink 需 key、Metro Transit URL 变更 | 源配置数据化；key 环境变量；probe 结果驱动修正；MBTA 作为零门槛默认 |
| 静态/RT 版本错位导致 trip 映射缺失 | 每日静态刷新 + 管理台 `unknownTrips/patternMisses` 率；超阈值提示手动刷新 |
| 大 feed 内存/解析时间 | 紧凑 `IntArray` + 单遍历；`-Xmx1g`；`--routes/--route-type` 过滤 |
| 变体 pattern（短班/绕行）投影失败 | 按 `stop_id` 投影 + 计数跳过；不阻塞其他车辆；管理台可见 |
| 频率制线路时刻表回退不准 | 摄入时打标；仅作无 RT 时的兜底；文档写明 |
| 时区/夏令时/跨夜时间错误 | 全部走 `ZoneId`；虚拟时钟单测覆盖跨夜与 DST |
| protobuf 绑定版本兼容 | 已核实 0.2.0 + protobuf-java 4.34（Maven Central 可达）；未知字段由 protobuf 忽略；先加一个解码冒烟测试 |
| 管理台在 LAN 暴露 | 默认回环绑定；`--admin-public` 显式开启且页面告警；变更请求仅 JSON |
| 上游限流/被封 | 轮询 ≥10s、条件请求、单客户端、User-Agent 标识、可配置降频 |
| 数据许可 | 页脚/状态输出归属；原文件只落 build/；不复分发 |

## 14. 决策记录与备选方案

- **D1 服务端解析 GTFS**（不写 JS 插件）：GTFS-RT 是 protobuf、静态包百万级行、插件无定时器且 QuickJS 解析大流量数据成本高。插件继续只做「v1 HTTP → 领域」的近直通。
- **D2 领域类型接缝**（非 `JsonObject`）：换来不变量、测试面与管理台复用。备选「原始 JSON 接缝」实现更少，但把 schema 知识散落到 GTFS 映射与管理台，删除测试（deletion test）显示它会重新出现在每个调用者。**否决**。
- **D3 一个服务器多数据源**（非两个服务器）：HTTP 壳/故障/合同/管理台只有一份。**否决**「再建 `:tools:gtfs-server`」。
- **D4 v1 合同不变**：真实与 fixture 同合同；App/插件零业务改动（仅白名单与 429 读头两处小修）。**否决**「另立 v2」。
- **D5 管理台 = 静态 SPA**：零构建、无 CDN、可离线；**否决** Compose Web/KMP 管理台（对开发工具过重）。
- **D6 默认真实源 MBTA**：唯一高置信「免 key、公交覆盖大」；Metro Transit/TransLink 一等可配。

## 15. 明确不做（后续项）

- 设备端 GTFS/GTFS-RT 摄入（未来若要「无服务器真机演示」，再评估原生后端适配器）。
- SSE/WebSocket 推送与 `host.io`（属 minHostApi 2 路线）。
- 多机构合并、跨城聚合、历史归档/分析。
- v1 鉴权、多用户、管理台 RBAC。
- 地图/轨迹渲染、车辆位置图层（域模型当前不含车辆坐标）。
- 生产部署（容器化、反代、TLS、监控）——这是本地开发/演示后端。