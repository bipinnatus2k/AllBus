# GTFS / GTFS-Realtime 原生协议族（allbus.gtfs/1）设计

> 状态：2026-11-18 设计批准（经三方并行设计对比 + 鉴权/钩子两轮裁定）。配套：[architecture.md](architecture.md)、[plugin-authoring.md](plugin-authoring.md)、[transit-api-v1.md](transit-api-v1.md)、real-data-backend 分支的 `real-data-backend.md`（§11 关系说明）。
> 设计语言沿用 codebase-design：module / interface / seam / adapter / depth / locality。领域语言：Route / Direction / Stop / Arrival / Vehicle / Notice。

## 1. 摘要

GTFS/GTFS-RT 成为宿主**原生支持的协议族**：插件包 = 一个只有 `plugin.json` 的 zip（零 JS 或仅一个请求修饰钩子脚本），解析与映射由宿主原生 Kotlin 完成——插件作者**不写解析代码，也不必经服务器适配**。

关键结论：

1. **新协议族 `allbus.gtfs/1`**：作者合同最小化（5 个必填字段起步），capabilities/pollHintSeconds 等**由宿主从声明派生**（声明即真相，manifest 无法说谎）；不支持的字段出现即 Parse 并报「此字段不生效」。
2. **新纯 Kotlin 模块 `:core:gtfs`**（仅依赖 `:core:model`，零第三方依赖）：RFC4180 CSV 子集、zip 流式、手写最小 protobuf wire 解码、服务日历、众数 pattern、紧凑内存索引、`GtfsQueryEngine`（六 op 语义唯一所在）。设备与 devserver 两个宿主共用。
3. **设备壳在 `:core:plugin-engine`**：`GtfsBackend` + 静态/实时两个 Store + feed 抓取端口。`:core:backend` 新增 `NativeBackendFactory` SPI（今天两个适配器：GTFS 工厂 + 测试 Fake）。
4. **两处诚实化**（修复现存漏洞）：Negotiation 改「协议族 + major 双匹配」（`"allbus.gtfs/1"` 不再溜进 QuickJS 装载路径）；`PluginManifestParser` 不再硬编码 `EngineKind.QUICKJS`，engine 由协议族派生，未知族 → NATIVE → 协商 Disabled（**永不执行任何东西**）。
5. **静态数据形态**：紧凑内存索引 + 版本化磁盘快照（快照即内存映像，冷启动 <1s）；否决 Room 导入与逐查询流式扫描；zip ≤200MB / 索引 ≤150MB 守卫，超限确定性 Parse 失败。性能设计（字典 arena/字节级 CSV/过滤下推/服务日 bitset/按 PollKey 取 feed）见 §17。
6. **准备态 UX**：`BackendPreparation`（下载百分比/解析/就绪统计/刷新/失败）经 `PreparationReporter` 上设置页进度卡片；重试 = 既有 `reloadBackends()`，零新网关 API。
7. **鉴权**：逐 URL 静态 auth（顶层缺省 + `static.auth`/`feeds[].auth` 覆盖）；401/403 分层语义（静态 → `Err(Auth)`，RT → 实时 `Err(Auth)`、到站静默降级时刻表）；重定向同 origin 重发 auth、跨 origin 剥离 auth；key 掩码清单。
8. **请求修饰钩子进 v1**：gtfs 包可选 `entry` 提供 `allbus.gtfsAuth({ request })`——动态鉴权（登录换 token / HMAC 签名）机构的一等支持；origin 不可变保住「声明即白名单」；401 由宿主按 TokenSession「自愈一次」语义重入。
9. **devserver 降级为共享核心的薄适配器**：分支文档计划的私有 GTFS 解析（GtfsIngestor/RtDecoder/CsvReader/映射 + `gtfs-realtime-bindings` 依赖）作废，改用 `:core:gtfs`。

## 2. 目标与非目标

### 目标

- 插件作者以 **1 个 JSON 文件**接入任意 GTFS/GTFS-RT 机构，获得全部 6 能力 + 完整降级语义（时刻表回退、过期横幅、已收班）。
- 动态鉴权机构（token 交换、HMAC 签名）经请求修饰钩子一等支持；密钥原值永不进 JS 堆。
- 设备端直接消费真实数据，devserver 从「必经转换层」降级为「离线重放/调试/合同测试工具」。
- 全部解析/映射决策单点化（`:core:gtfs`），两宿主（设备 / devserver）行为一致并有一致性测试钉住。
- 与现有架构同构：一切落在 `TransitBackend` 缝后，UI/`:core:data`/`CapabilityResolver` 语义零改动。

### 非目标

- Room 导入、静态差量更新、索引磁盘快照以外的磁盘缓存层级。
- 推送（GTFS-RT 是拉取协议；不实现 `StopArrivalsStreaming`/`RouteRealtimeStreaming`，Orchestrator 自动回退 PollEngine）。
- 实体映射钩子（`mapRealtime`）、混合后端（JS op 覆盖原生能力）、`host.gtfs.*` 宿主函数（见 §14 后续项，均已有预设计形状）。
- 多机构聚合、车辆坐标/地图渲染（领域模型无坐标字段）、历史数据。
- 生产级 SLA/多用户（devserver 侧同前）。

## 3. 现状与约束

- **接缝事实**：`TransitBackend` 6 typed 方法 + `TransitOutcome`（`core/backend/TransitBackend.kt`）；`BackendRegistry(nativeBackends=emptyList(), pluginProvider)`（`core/data/BackendRegistry.kt`）——原生后端今天没有装载路径。
- **两个现存漏洞**（本设计修复）：
  1. `Negotiation.negotiate` 只比对协议 major 数字（`substringAfterLast('/')`），`"allbus.gtfs/1"` 会通过协商并被装进 QuickJS；
  2. `PluginManifestParser` 硬编码 `engine = EngineKind.QUICKJS`、`entry` 强制校验为 .js——`EngineKind.NATIVE` 是死枚举；`PluginPackages.read` 无条件要求 `manifest.entry` 存在于包内（`PluginPackage.kt`），只有 plugin.json 的 zip 会被拒。
- **沙箱事实**：QuickJS 无 zip/protobuf/CSV/定时器；`host.http` 返回 String body——JS 插件物理上不可能自行解析 GTFS。GTFS 机构的动态鉴权也因此**没有 JS 插件退路**，这是钩子进 v1 的根本理由。
- **规模事实**：GTFS 静态包 5–50MB zip（中等城市）到 100MB+（MBTA，约 400 万行 `stop_times`）；GTFS-RT .pb 每 feed 1–10MB、按 10–15s 轮询；有的机构合并三类实体进单一 FeedMessage（TransLink），有的要 key（header 或 query 参数；MTA 形态 = 静态 keyed、RT 免 key）。
- **纪律**：错误是值；时间归宿主（后端只产快照、无定时器、协程取消可传播）；测试 JVM-only（禁模拟器/公网，`:fixtures` 唯一事实源；本机无模拟器，须 JVM 本地可跑）；工具链冻结（Kotlin 2.4.20 / JVM 17 / Ktor 2.3.13 / minSdk 24 + desugar）；Android 端零新增第三方依赖（手写 wire 解码，不引 protobuf-java）。
- **服务端已定映射决策延续**（分支文档 §6/§7）：方向来自 `direction_id`；routeDetail 站点 = 众数 trip pattern；RT 过期 → 线路实时报错、到站降级时刻表。

## 4. 总体架构与接缝

```
plugin.json（声明 static/feeds/auth[/entry 钩子]）
     │  SAF 安装 / 内置 asset（复用插件分发机制）
     ▼
PluginManifestParser（engine 由协议族派生；declaration 原文捕获；entry 按 engine 校验）
     │                                    Negotiation（族+major 双匹配 → Active/Disabled）
     ▼
PluginLoader 分派 ── QUICKJS → 现行路径（零改动）
     │
     └─ NATIVE → NativeBackendFactory.validate（纯校验，peek 时也跑 → 错误前移设置页）
                   │  entry 存在 → engine.load 钩子脚本 → RequestHook 桥（origin 强制在宿主）
                   ▼
              GtfsBackend（AbstractBackend + PreparationReporter + AutoCloseable）
                   │
     ┌─────────────┴──────────────┐
     ▼                            ▼
GtfsStaticStore                GtfsRealtimeStore            ── 设备壳（:core:plugin-engine）
（zip 下载/条件请求/摄入/快照）  （TTL 单飞/stale 判定/feed 健康）
     │                            │
     └──────── GtfsQueryEngine ───┘  ← :core:gtfs 纯核心（六 op 语义唯一所在）
                     ▲
              RtSource 注入点（设备=TTL 缓存 / devserver=主动轮询 / 测试=脚本序列）
                     │
        devserver：GtfsTransitApi = QueryEngine 薄适配器（Outcome→ApiResult）
```

### 接缝裁定

- **一切落在 `TransitBackend` 缝后**：GTFS 后端就是普通 `TransitBackend`；`CapabilityResolver` 的推导路径用不上但无害（直接 op 恒优先）；`PollEngine`/`RealtimeOrchestrator`/UI 零感知。
- **GTFS 语义分层**（2026-12 对账）：RT 类 op（routeRealtime/stopArrivals/notices）由 `GtfsQueryEngine` 独占（投影/去重/降级规则集中一处）；**静态类 op（目录/详情/搜索/就近）由壳直读 `GtfsStaticIndex`**——引擎的三个直通包装已删（工单 18：包一层没有信息增量）。错误矩阵仍以本文 §12 为准。
- **`RtSource` 是真缝**：三个适配器（设备 TTL 缓存、devserver 主动轮询、测试脚本序列）真实存在。
- **feed 抓取是一个端口**：静态（低频大文件，要进度/条件请求）与 RT（高频小文件，要 TTL/去抖）的**差异在生命周期不在 HTTP 动作**——生命周期归两个 Store 所有者，端口只有一个 `GtfsFeedFetcher`（带条件请求与进度回调）。适配器：`KtorFeedFetcher`（生产）+ `FakeGtfsFeedFetcher`/MockEngine（测试）。
- **静态数据集生命周期归 :core:gtfs**（工单 11）：`GtfsStaticDataset`（读快照→复用缓存 zip→全量下载→摄入→快照落盘;条件重验;失败惰性单飞）。抓取端口 `GtfsFeedFetcher` 定义在 :core:gtfs（生产实现 KtorFeedFetcher 在壳层）。此前设计的 `FileSnapshotStore`/`MemorySnapshotStore` 类**不建**——直接文件快照已满足需求,抽接口无第二个实现。
- **`NativeBackendFactory` 是真缝**：今天两个适配器（GtfsBackendFactory + 测试 Fake）。完整 Driver SPI（refine/hooks/hybrid）不立——单一 GTFS 驱动撑不起，见 §14。

## 5. 作者合同：plugin.json（allbus.gtfs/1）

### 5.1 必填与可选字段

```jsonc
{
  "id": "city.changsha.gtfs",
  "name": "长沙公交",
  "version": "1.0.0",
  "protocol": "allbus.gtfs/1",

  "static": {                       // 必填：GTFS 静态 zip
    "url": "https://opendata.example.cn/bus/gtfs.zip",
    "cacheHours": 24,               // 可选：静态包复用时长（条件请求重验），默认 24
    "auth": { "in": "header", "name": "x-api-key", "setting": "apiKey" }   // 可选：覆盖顶层 auth
  },
  "feeds": [                        // 可选：GTFS-RT .pb 列表；缺省 = 纯静态
    { "url": "https://rt.example.cn/VehiclePositions.pb", "kind": "vehicle_positions" },
    { "url": "https://rt.example.cn/Alerts.pb",           "kind": "alerts" }
  ],
  "auth": { "in": "query", "name": "apikey", "setting": "apiKey" },  // 可选：全部 URL 的缺省鉴权
  "attribution": "数据来源：长沙市交通运输局",       // 可选：设置页卡片页脚（数据许可署名）
  "include": { "routeTypes": [3] }, // 可选：route_types 过滤（MBTA 级 feed 的内存逃生口）

  "entry": "auth.js",               // 可选：请求修饰钩子脚本（见 §10）；缺失 = 纯声明式
  "net": ["https://login.agency.example/*"],  // 仅在 entry 存在时有意义：钩子内 host.http 白名单
  "settings": [
    { "key": "apiKey", "title": "API Key", "kind": "SECRET", "required": true }
  ]
}
```

| 字段 | 必填 | 存在理由 |
|---|---|---|
| id/name/version/protocol | 是 | 包身份与版本合同（与 transit/1 同形） |
| static.url | 是 | 静态包唯一入口；声明即白名单 |
| static.cacheHours / cacheHours 默认 24 | 否 | 静态新鲜度（激活时机会式条件重验；进程内不自动重拉） |
| feeds[].url / feeds[].kind | 否 | RT 数据源。**kind 可选枚举** `vehicle_positions\|trip_updates\|alerts\|all`，缺省 = `all`；解码器始终按字段存在分类实体（合并/分立 feed 同构），kind 仅用于能力派生精确化与健康标注 |
| auth / static.auth / feeds[].auth | 否 | `{in: header\|query, name, setting}`；`setting` 必须指向本 manifest 的 SECRET；逐 URL 覆盖支持 MTA 形态（静态 keyed、RT 免 key） |
| attribution | 否 | 数据许可合规 |
| include.routeTypes | 否 | 内存预算逃生口（MBTA 全 feed 含地铁/渡轮，公交应用可过滤约半） |
| entry / net | 否 | 请求修饰钩子（§10）；net 仅约束钩子内 host.http，默认拒绝 |
| settings | 否 | **仅允许 SECRET**（无登录表单消费者，TEXT/PASSWORD/TOGGLE → Parse 并报原因） |

### 5.2 派生（作者不写、宿主计算）

- **capabilities**：`{ROUTE_CATALOG, ROUTE_DETAIL, STOP_ARRIVALS, STOP_SEARCH, STOP_NEARBY}` 恒有（静态可达，到站为时刻表回退形态；就近站点由静态索引坐标计算距离）；存在 `kind ∈ {vehicle_positions, all, 未声明}` 的 feed → `+ROUTE_REALTIME`；`kind ∈ {alerts, all, 未声明}` → `+NOTICES`（`trip_updates` 只是到站质量增强，不新增能力）。
- **pollHintSeconds**：宿主默认 `{ROUTE_REALTIME: 15, STOP_ARRIVALS: 15, NOTICES: 300}`；作者不可声明（v1 固定，将来 minor 以可选字段回填不破坏）。
- **engine**：`allbus.gtfs` → `NATIVE`（由协议族派生）。

### 5.3 禁止字段（出现即 Parse，报「此字段不生效」）

`capabilities`、`pollHintSeconds`、`minHostApi`、`city`；`net` 在无 `entry` 时；`entry` 非 .js 时。**未知字段忽略**（major 内前向兼容）。注意：`scope` **合法**（multi-backend.md §6.3 由 PluginManifestParser 解析,作者显式声明优先于派生）。`entry` 出现时 `net` 合法（仅钩子语义）。

### 5.4 三个真实形态示例

```jsonc
// ① MBTA：零 key、三分 feed、大 feed 过滤
{ "id": "io.allbus.gtfs.mbta", "name": "MBTA 波士顿", "version": "1.0.0", "protocol": "allbus.gtfs/1",
  "static": { "url": "https://cdn.mbta.com/MBTA_GTFS.zip" },
  "feeds": [
    { "url": "https://cdn.mbta.com/realtime/VehiclePositions.pb", "kind": "vehicle_positions" },
    { "url": "https://cdn.mbta.com/realtime/TripUpdates.pb",      "kind": "trip_updates" },
    { "url": "https://cdn.mbta.com/realtime/Alerts.pb",           "kind": "alerts" }
  ],
  "include": { "routeTypes": [3] }, "attribution": "Data: Massachusetts DOT" }

// ② TransLink：单一合并 feed、query 注入 key
{ "id": "io.allbus.gtfs.translink", "name": "TransLink 温哥华", "version": "1.0.0", "protocol": "allbus.gtfs/1",
  "static": { "url": "https://gtfs.translink.ca/v2/gtfsstatic" },
  "feeds": [ { "url": "https://gtfs.translink.ca/v2/gtfsrealtime" } ],
  "auth": { "in": "query", "name": "apikey", "setting": "apiKey" },
  "settings": [ { "key": "apiKey", "title": "TransLink API Key", "kind": "SECRET", "required": true } ] }

// ③ MTA 形态：静态 keyed（header）、RT 免 key —— 逐 URL 覆盖
{ "id": "io.allbus.gtfs.mta", "protocol": "allbus.gtfs/1", …,
  "static": { "url": "…", "auth": { "in": "header", "name": "x-api-key", "setting": "mtaKey" } },
  "feeds": [ { "url": "http://gtfsrt.prod.obanyc.com/vehiclePositions" } ],
  "settings": [ { "key": "mtaKey", "kind": "SECRET", "required": true } ] }
```

**作者计数**：1 个文件 / 0 行代码（无钩子时）/ 4–5 个必填字段 / 1 次打包。**用户计数**：安装 zip（2 次点击）→ 激活（1 次点击）→ 等待进度卡片；要 key 的机构多填 1 个掩码输入框（既有 SettingSpec 表单渲染，零新 UI 机制）。

## 6. 宿主接缝改动（`:core:backend` + `:core:plugin-engine`）

### 6.1 `:core:backend` 新增类型（全部 additive）

```kotlin
/** 原生协议族工厂 SPI。今天两个适配器：GtfsBackendFactory（:core:plugin-engine）+ 测试 Fake。 */
interface NativeBackendFactory {
    /** 服务的协议族，如 "allbus.gtfs"（不含 /major）。 */
    val protocolFamily: String

    /** 纯校验：声明块/能力派生/交叉校验（auth.setting→SECRET、能力↔feed 一致）。不碰网络。
     *  peekManifest 与 load 共用 → gtfs 块错误在设置页以 Disabled 原因出现，而不是 Active 却装不上。 */
    fun validate(manifest: BackendManifest): TransitOutcome<Unit>

    /** 构造后端。快速返回、不抛；重活（下载/摄入）由后端在注入的 scope 上做。 */
    suspend fun create(
        manifest: BackendManifest,
        config: ProviderConfig,       // SECRET 宿主持有，按 auth.setting 注入
        hook: RequestHook?,           // entry 提供的请求修饰钩子（无 entry = null）
    ): TransitOutcome<TransitBackend>
}

/** 请求修饰钩子桥（gtfs 包 entry 提供；JSON 进出，宿主强制 origin 不可变，见 §10）。 */
interface RequestHook {
    /** req = {url, method, headers}；返回同形（可增改 headers；url 限同 origin 下改 path/query）。
     *  authFailed=true 表示上次 fetch 401/403，钩子应刷新凭据（TokenSession「自愈一次」）。 */
    suspend fun modifyRequest(request: JsonObject): JsonObject
}

/** 运行时准备状态（GTFS 摄入/下载）；null = 就绪或不适用。设置页渲染。 */
sealed interface BackendPreparation {
    data class Downloading(val bytesSoFar: Long, val bytesTotal: Long?) : BackendPreparation
    data class Parsing(val phase: String) : BackendPreparation
    data class Ready(val stats: String) : BackendPreparation            // "1,234 线路 · 5,678 站 · feed v2026-11-01"
    data class Refreshing(val oldStats: String?) : BackendPreparation   // 旧索引继续服务，后台更新
    data class Failed(val reason: String, val retryable: Boolean) : BackendPreparation
}
interface PreparationReporter { fun preparation(): BackendPreparation? }
```

`BackendManifest` 两处字段变化（additive，既有构造点不破）：

```kotlin
data class BackendManifest(
    …,
    /** 协议族声明块原文（完整 plugin.json 对象；仅 native 族填充）。core 不解读，由工厂解读。 */
    val declaration: JsonObject? = null,
    /** 入口：QUICKJS = 必填 .js（现状默认 "main.js"）；NATIVE = 可空（纯声明式）或钩子脚本 .js。 */
    val entry: String? = "main.js",
    …
)
```

`BackendState.Active` 增加可选字段 `val preparation: BackendPreparation? = null`。

### 6.2 诚实化改造（逐文件）

1. **Negotiation.kt**：族 + major 双匹配。`HOST_PROTOCOLS: Map<String, Int> = mapOf("allbus.transit" to 1, "allbus.gtfs" to 1)`；族不在表 → `Disabled("协议族 <prefix> 不受支持")`；major 不等 → `Disabled("协议版本不受支持")`；其余（∩hostCaps、minHostApi）照旧。**NATIVE 族 manifest 的 capabilities 可为空**（宿主从声明派生）：空集不判 Disabled；作者显式声明但与宿主无交集仍 Disabled；QUICKJS 仍要求非空。
2. **PluginManifestParser.kt**：engine 由族派生（`allbus.transit`→QUICKJS、`allbus.gtfs`→NATIVE、**未知族→NATIVE**——绝不进 QuickJS 路径，协商必然 Disabled）；`declaration` = 原始 plugin.json 对象（仅 native 族）；entry 校验按 engine：QUICKJS 维持现行规则（缺省 main.js + .js 相对路径校验），NATIVE 可空、出现时必须 .js；其余字段校验不动。
3. **PluginLoader.kt**（:core:plugin-engine）：构造参数新增 `nativeFactories: List<NativeBackendFactory> = emptyList()`（缺省空 = 现行为，既有测试零改动）。`load()` 分派：QUICKJS → 现行路径逐字节不动；NATIVE → 按族找工厂（找不到 → `Err(Parse("协议 <family> 无可用原生驱动"))`，纵深防御）→ `validate` → entry 存在则 `engine.load` 钩子脚本并包成 `RequestHook` 桥 → `factory.create` → `PluginInstall(manifest, backend) { (backend as? AutoCloseable)?.close() }`。App 组合根在 `peekManifest` 后对 native 族另跑一次工厂 `validate`，错误包成 `ManifestOnlyBackend(manifest, disabledReason)`，以具体原因上设置页 Disabled。
4. **PluginPackages.kt**：`files.containsKey(manifest.entry)` 检查改为 `manifest.entry?.let { … }`——纯声明式 GTFS 包（只含 plugin.json）放行；js/json/txt 白名单与 1MB 文本上限照旧（GTFS 包天然兼容，feed 是运行期拉取的，不进包）。
5. **BackendRegistry.kt**（:core:data）：协商时透传准备态——`Negotiation.negotiate(it.manifest, preparation = (it as? PreparationReporter)?.preparation())`；`ManifestOnlyBackend.disabledReason` 非空时优先展示该原因（原生声明校验失败比泛化能力错误可读）。UI/`:core:data` 其余零改动，不出现「GTFS」字样。
6. **:feature:settings**：`BackendCard` 渲染 `preparation`（Downloading 百分比 / Parsing / Ready(stats) / Refreshing / Failed(retryable) + 「重试」按钮 = `reloadBackends()`（幂等 kick））+ `attribution` 页脚。表单机制不变。

### 6.3 不变量

- **I1 沙箱隔离**：纯声明式 gtfs 包的装载路径上 QuickJS runtime **不被创建**（测试以 FakeEngine 调用计数=0 钉死）；带 entry 的 gtfs 包仅创建钩子脚本 runtime，**无 op 派发**。
- **I2 声明即白名单**：宿主对 GTFS 包只 fetch manifest 声明的 static/feeds URL（+ auth 注入参数）；钩子可改 path/query/headers 但 **origin（scheme+host+port）不可变**（宿主强制）；钩子内 host.http 受 `net` 白名单约束。
- **I3 时间归宿主**：壳内无周期定时器；RT 拉取由 PollEngine 的调用驱动（TTL/去抖仅为礼貌下限）；准备任务是一次性的、跑在注入 scope 上、`close()` 取消。
- **I4 领域不变量**：一次 routeDetail = 全部方向、`stops[i].seq == i`；`DirectionId` = GTFS `direction_id` 原值（"0"/"1"；缺失时按 headsign 分组派生 0/1）；RouteId/StopId = GTFS id 原样字符串。
- **I5 密钥**：SECRET 只在宿主侧解析注入；不进 JS 堆（无钩子时连执行环境都不存在）、不进日志（掩码）、不进缓存文件名与 URL 替换。

## 7. 纯核心 `:core:gtfs`

仅依赖 `:core:model`；零第三方依赖；设备与 devserver 共用；全部纯函数/不可变结构，JVM 直测。

```kotlin
// csv/ —— RFC4180 子集：引号/逗号/CRLF/BOM/字段内换行；流式逐行消费；坏行计数
class CsvReader { fun rows(input: InputStream, consume: (List<String>) -> Unit) }

// 时间与日历
object GtfsTime {
    fun seconds(hhmmss: String): Int?                       // 可 >86400（跨夜）；非法 → null
    fun instant(serviceDay: LocalDate, seconds: Int, zone: ZoneId): Instant  // 25:10 = D+1 01:10，DST 走 ZoneId
}
class ServiceCalendar { fun operates(date: LocalDate): Boolean }  // 周掩码+范围+calendar_dates 例外，惰性判定

// 摄入 → 不可变紧凑索引（zip 已落磁盘缓存：ZipFile 中央目录随机访问，按依赖序+过滤下推解析；§17）
class GtfsIngestor(private val limits: IngestLimits) {
    fun ingest(zip: ZipFile, zoneOverride: ZoneId? = null): TransitOutcome<GtfsStaticIndex>
}
class IngestLimits(val maxZipBytes: Long, val maxIndexBytes: Long)   // 默认 200MB / 150MB

class GtfsStaticIndex internal constructor(/* trips/patterns/calendar/倒排, IntArray 紧凑 */) {
    val feedInfo: GtfsFeedInfo                             // 机构名/时区/feed 版本/统计
    fun routes(query: String?): List<RouteSummary>         // null=全量；大小写不敏感子串
    fun routeDetail(id: RouteId): RouteDetail?             // 预构建：全部方向 + 众数 pattern 有序站点
    fun stops(query: String?): List<StopSummary>           // ≤50 条
    fun routesServing(stopId: StopId): List<RouteDirectionKey>
    fun scheduledDepartures(stopId: StopId, day: LocalDate, horizon: Duration): List<ScheduledDeparture>
    // 快照编解码（internal）：writeTo(DataOutput) / readFrom(DataInput)；magic+schemaVersion+校验和
}

// RT 解码 —— 手写最小 protobuf wire（varint/64-bit/length-delimited；未知字段跳过；gzip 魔数嗅探）
object GtfsRtDecoder { fun decode(body: ByteArray): TransitOutcome<GtfsRtFeed> }
class GtfsRtFeed(                                        // 原始记录（枚举存 wire int），映射决策不在此
    val headerTimestampMs: Long?,
    val vehicles: List<RtVehicle>, val tripUpdates: List<RtTripUpdate>, val alerts: List<RtAlert>,
)

// RT 快照注入点 —— 设备=TTL 缓存 / devserver=主动轮询 / 测试=脚本序列；null=未就绪
fun interface RtSource { suspend fun snapshot(): GtfsRtSnapshot? }
class GtfsRtSnapshot(vehicles, tripUpdates, alerts, fetchedAtMs, stale: Boolean)

// 六 op 语义唯一所在（含全部错误矩阵）
class GtfsQueryEngine(
    private val index: GtfsStaticIndex,
    private val rt: RtSource,
    private val clock: Clock,
    private val arrivalsHorizon: Duration = Duration.ofMinutes(180),
) {
    fun routeCatalog(query: String?): TransitOutcome<List<RouteSummary>>
    fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail>
    fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime>
    fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals>
    fun stopSearch(query: String): TransitOutcome<List<StopSummary>>
    fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>>
}
```

### 7.1 摄入与索引决策（全部继承服务端文档 §6/§7）

- agency/feed_info → trips（`direction_id` 缺失按 headsign 分组派生 0/1；两者都缺失时按众数 pattern 首末站走向推断双向）→ stop_times 按 trip 分组流式（trip 非连续回退全量分组）→ **pattern 指纹 = 有序 stop_id 序列** → 每 (route, direction) 选**众数 pattern** → `RouteDetail.directions[].stops`（`seq == 下标`）；方向名 = 方向内最常见非空 headsign（兜底「方向 1/2」）。
- 变体 pattern 按 `stop_id` 投影到众数 pattern（**环线取距 trip 自身下标最近的出现**），投影失败跳过并计数；`stopsAway` 由投影所得。
- 站点收录 `location_type ∈ {0, 空, 4}` 且出现在某 pattern；stop→(pattern,pos) 倒排 `IntArray`（MBTA 约 28MB，计入预算）。
- firstBus/lastBus = 众数 pattern 首站 min/max 服务日秒，≥24h 归一 "HH:mm"；frequencies.txt 解析为窗口/headway 紧凑记录，方向级 min/max 摘要挂在 `RouteDirection.frequency`；时刻表回退按 `windowStart + k*headway + 站相对首站偏移` 展开（end 独占，模板 stop_time 不再单列）。
- 守卫：坏行跳过计数、单文件跳过率超阈值 → Parse；跨机构重复 route_id → Parse；无 trip 线路剔除；zip 条目解压尺寸上限（防 zip bomb）。
- **性能定案（§17 P0，ingest 内部表示）**：字典驻留 + UTF-8 字节竞技场（id/名称单份存储、引用全 Int）；字节级 CSV 切列（ASCII 快路径、不逐行建 String、stop_times 五列剪枝）；文件级跳过（shapes/transfers 整个不解析）+ `include.routeTypes` 过滤下推到 trips/stop_times 解析期；**票价表（Fares v1/v2 共 13 张，均为可选小表）单独解析并挂到索引**（v1 → `RouteDirection.fareInfo`/旧 `fare` 字符串；v2 → `FareEngine` 起终点试算）；服务日 bitset（每 service_id 有效期预计算 + 例外并入，`operates(date)` O(1)）；routes/stops 小写搜索键 ingest 时预计算。
- **规模预算（优化后）**：中等城市（5–50MB zip）索引 3–15MB、摄入 **2–6s**；MBTA 级索引 25–40MB（`include.routeTypes=[3]` 下推后处理量约减半）、摄入 **8–20s**（一次性）；快照冷启动 **<1s**（内存映像加载，磁盘读取为主）；超 150MB → 确定性 Parse（detail 说明哪张表超了并建议 include 过滤）。RT 单 feed 解码 <300ms、瞬时内存 ≤3× feed 字节。条件触发优化与触发条款见 §17。

### 7.2 RT→领域映射（含错误矩阵）

VP→`BusOnRoute`：`current_status` 映射 MOVING/AT_STOP/OFFLINE；occupancy 四档映射、未知→null；`timestamp` 超 10 分钟车辆剔除；label 优先 vehicle.label，缺失用 trip_id 兜底；`current_stop_sequence` 经众数 pattern 投影为 `atStopSeq`。
TU→`Arrival`：CANCELED/SKIPPED 跳过；预测缺绝对时间用静态时刻+delay（服务日取 `TripDescriptor.start_date`，缺省回退今天）；`ceil((t−now)/60)` 钳 ≥0，0 → `Eta.AtStop`；同 trip 同站去重取最早（**start_time/start_date 不同的频率实例分别保留**）；每组默认 limit 6。
Alerts→`Notice`：TranslatedString 取首个 translation（zh 优先 → en → 首个）、去 HTML/压空白；解码完整 `informed_entity`（agency/route/route_type/trip/stop/direction）为 `NoticeScope`，cause/effect/severity 域化，url/image（首个 localized_image）/image_alt/tts_header/tts_description 富内容透传；**保留全部** active/communication/impact periods，active_period 任一段覆盖 now 即有效（无 active_period → 保留）；SEVERE 置顶；pinned→publishedAt 倒序→id 稳定排序；cursor 内存分页。
TripModifications→`TripModification`：`selected_trips` 解析到静态行程后按线路/方向过滤；selectors → `replacedStopIds`（仅 stop_sequence 时按行程行反查 stop_id），`replacement_stops` 以 `StopOnRoute(seq=顺序)` 映射，`service_alert_id` 关联 feed 内 Alert 的标题/描述，`last_modified_time` → `startsAt`；空实体不产生横幅。
时刻表回退：服务日 D−1/D/D+1 扫描（跨夜 >24h 归一）、horizon 180min、`Eta.Scheduled`；频率制行程按 frequencies.txt 窗口展开并携带 `FrequencyInfo`。

**错误矩阵**（六 op 固定语义；HTTP 语义平移为 TransitError）：

| 场景 | 静态类 op（catalog/detail/search） | routeRealtime | stopArrivals | notices |
|---|---|---|---|---|
| 静态未就绪（下载/摄入中） | `Network(retryAfter≈2s)` | `Network(2s)` | `Network(2s)` | `Network(2s)`（实际: notices 不依赖静态索引,直接查 RT;此处为历史列,以实现为准） |
| 静态下载失败（传输层） | `Network` | 同 | 同 | 同 |
| **静态 401/403** | **`Auth`**（不可自动重试；卡片 Failed + 去设置） | `Auth` | `Auth` | `Auth` |
| zip 损坏/超预算/重复 id | `Parse(detail)` 终态 | 同 | 同 | 同 |
| 未知 route/stop/方向 | `Empty` | `Empty` | `Empty`（该线路不经此站 = 合法空 `Ok`，与 Resolver 语义一致） | — |
| RT 未就绪/过期（stale = 超 max(3×TTL, 90s)） | — | `Network(30s)`（宁可报错不放假数据） | **降级时刻表** | 用最新已解码快照，过期 alert 过滤 |
| **RT 401/403** | — | `Auth`（无自愈对象：GTFS 无登录流；钩子路径例外，见 §10） | **静默降级时刻表**（不惩罚） | 同上 |
| 当日无班次且无预测 | — | — | `Empty`（已收班） | — |
| 有班次、此刻无车 | — | — | `Ok(空)`（暂无 → `Ready([])`） | — |
| 无 alerts feed / 0 条有效 | — | — | — | `Ok(空页)` |
| 无 feeds 声明 | — | 能力未授予（UI 隐藏角标） | 时刻表 | 能力未授予 |

## 8. 设备壳（`:core:plugin-engine` 的 gtfs 包）

```kotlin
class GtfsBackendFactory(
    private val fetcher: GtfsFeedFetcher,
    private val dataDirs: GtfsDataDirs,        // fun dirFor(backendId): File；生产 filesDir/gtfs/<id>；测试临时目录
    private val scope: CoroutineScope,         // 注入：SupervisorJob + IO；只跑一次性准备任务，绝不排周期任务
    private val clock: Clock,
) : NativeBackendFactory { /* protocolFamily="allbus.gtfs"; validate→GtfsSpec; create→GtfsBackend */ }

class GtfsBackend internal constructor(
    manifest: BackendManifest,                 // 派生 capabilities 后的副本
    private val spec: GtfsSpec,                // validate 产物：URL/auth/feed 集/include/attribution
    private val staticStore: GtfsStaticStore,
    private val rtStore: GtfsRealtimeStore,
    private val engine: GtfsQueryEngine,
    private val hook: RequestHook?,            // 可空；fetch 前修饰 + authFailed 重入
) : AbstractBackend(manifest), PreparationReporter, AutoCloseable

class GtfsStaticStore(…) {
    val preparation: StateFlow<BackendPreparation?>
    suspend fun index(): GtfsStaticIndex?      // 内存缓存；null=未就绪
    fun ensureFresh()                          // 幂等 kick：快照缺/超 cacheHours → 条件 GET → 摄入 → 落盘 → 原子替换
}
class GtfsRealtimeStore(…) {
    suspend fun latest(): GtfsRtSnapshot?      // TTL 单飞（去抖下限 10s）；304 复用；单 feed 失败隔离（保留上一份+age）
    fun health(): List<FeedHealth>             // 每 feed: url(掩码)/lastOkAtMs/lastError —— 设置页健康行
}
```

- **静态生命周期**：`create` 即 `ensureFresh()` kick → 下载（进度回调 → `Downloading`）→ 摄入（→ `Parsing`）→ 写快照（临时文件+原子 rename）→ `Ready(stats)`。快照存在且未超 cacheHours → 直接读快照（MBTA 2–4s / 中等城市 <2s）；超期 → 条件请求，304/失败回落缓存，后台 `Refreshing`（旧索引继续服务）；新包摄入失败保留旧索引 + 日志。快照损坏/版本不符 → 从缓存 zip 重摄入。
- **RT 生命周期**：**按 PollKey 需求取 feed（§17 L8）**——`stopArrivals` 只拉 TripUpdates、`routeRealtime` 拉 VehiclePositions、`notices` 拉 Alerts、`kind: all` 合并 feed 恒拉（站点页网络减半，后台提醒只拉 TU）；并发 key 共享一次下载（单飞）；每 feed 独立失败隔离（保留上一份+age）；`staleAfter = max(3×pollHint, 90s)`；快照原子替换，读永不阻塞。
- **关闭语义**：`close()` 取消准备任务并释放索引引用；后续调用 → `Err(Network("后端已停用"))`。`Registry.invalidate` → close 传播。
- **钩子应用点**：壳在每次 fetch（静态与 RT）前把 `FeedRequest` 序列化为 `{url, method, headers}` 调 `hook.modifyRequest`（壳已先行注入声明式 auth，钩子可覆盖）；401/403 → 带 `authFailed:true` 重调钩子一次重试，再失败 → `Err(Auth)`。

### 8.1 feed 抓取端口（一个端口，两种生命周期用法）

```kotlin
interface GtfsFeedFetcher {
    suspend fun fetch(
        request: FeedRequest,
        onProgress: ((bytesSoFar: Long, bytesTotal: Long?) -> Unit)? = null,   // 静态下载进度卡片
    ): FeedResponse
}
data class FeedRequest(val url: String, val headers: Map<String, String>,
                       val authHeader: Pair<String, String>? = null, val authQuery: Pair<String, String>? = null,
                       val etag: String? = null, val timeoutMs: Long = 15_000)
data class FeedResponse(val status: Int, val etag: String?, val lastModified: String?, val bytes: ByteArray)
```

4xx/5xx 不抛（status 由壳映射错误）；仅传输失败/取消抛（CancellationException 传播）。

**重定向策略**（原生后端「自管」的明文化；沿用 JS 沙箱 `followRedirects=false` 防 3xx 绕白名单的精神）：不自动跟随；收到 3xx → 同 origin 重定向重发（含 auth）；跨 origin → 跟随但**剥离鉴权**（header 与 query 注入的 auth 都剥；钩子脚本注入的头同样剥离,只留 Accept-Language/UA 白名单,2026-12 工单 11 修复）；剥离后 401/403 → `Err(Auth)`（不静默换源）；跳数上限 3。

**生产适配器 `KtorFeedFetcher`**：复用既有 Ktor 2.3.13 HttpClient；条件请求（ETag/If-Modified-Since）；UA `AllBus-Android/<ver> (+GTFS)`。**测试适配器**：`FakeGtfsFeedFetcher`（内存字节表，脚本化 304/失败/延迟/401）+ Ktor MockEngine（断言 auth 注入、重定向剥离）。

## 9. 鉴权（服务端方案的设备端平移）

| 服务端机制（real-data-backend.md §8.3/§9.2） | 设备端对应 | 裁定 |
|---|---|---|
| key 只从环境变量/`sources.local.json` 读取 | SECRET SettingSpec → DataStore（既有 `backend.<id>.config.<key>` 通道） | 既有机制，零新增 |
| `apiKeyParam: "apikey"` 注入位置 | `auth: {in: header\|query, name, setting}` + 逐 URL 覆盖（顶层缺省 / `static.auth` / `feeds[].auth`） | 支持三类真实形态：MBTA 无 key、TransLink 同 key 双端点、MTA 静态 keyed RT 免 key |
| 日志一律掩码 `apikey=***` | fetcher 统一实现：日志/诊断/健康行/`Failed.reason` 中含 auth 注入参数的 URL 一律掩码；SECRET 不进缓存文件名；zip/快照按 backend-id 落目录 | §8 fetcher 合同 |
| 启动 probe | 首次摄入即 probe（preparation 卡片）；devserver 保留管理台 probe | — |
| 401 语义 | 分层：静态 401/403 → `Err(Auth)` + `Failed("认证失败", retryable=false)`（retryable 指系统侧不自动重试；用户改 key 后 `reloadBackends()` 即愈——密钥变更走既有 invalidate→重建，新 backend 读新 config）；RT 401 → `Err(Auth)` + feed 标红，到站静默降级 | §7.2 矩阵 |
| TokenSession「自愈一次」 | GTFS 无登录流 → 静态 auth 无自愈对象；钩子路径由宿主实现（`authFailed:true` 重入一次） | §10 |
| v1 接口鉴权（devserver /v1） | 非目标不变（默认回环 + 管理台门控） | 分支文档原裁定 |

## 10. 请求修饰钩子（v1，`entry` + `allbus.gtfsAuth`）

**动机**：静态 `auth` 只能表达常量注入；登录换 token / HMAC 签名机构没有 JS 插件退路（沙箱无法解析 zip/protobuf）——钩子是动态鉴权的一等通道，且与既有件完全同构（§6.3 模块级 token 缓存、`host.crypto.hmacSha256` 按名签名、TokenSession 自愈语义）。

**合同**：

```js
// auth.js —— 唯一合法导出。宿主在每次 fetch（静态/RT）前调用
allbus.gtfsAuth({
  request: async (req) => {
    // req = { url, method, headers, authFailed? }
    if (!token || host.now() > token.exp) {                       // 模块级 token 缓存
      const r = await host.http.request({ url: LOGIN, method: "POST", … });   // 受 manifest.net 白名单约束
      if (r.status !== 200) throw { code: "auth", message: "login failed " + r.status };
      token = { v: JSON.parse(r.body).token, exp: host.now() + 3600e3 };
    }
    return { headers: { ...req.headers, authorization: "Bearer " + token.v } };
  },
});
```

- **能力边界**：可增改 `headers` 与 `url` 的 path/query；**origin 不可变**（宿主强制，违规 → 该请求失败并计日志）；`authFailed: true` 表示上次 401/403，钩子应刷新凭据；宿主重入一次后仍 401 → `Err(Auth)`。
- **签名类机构**：`host.crypto.hmacSha256("secretName", data)`——密钥宿主侧解析，原值不进 JS 堆（既有函数，零新增）。
- **manifest 联动**：`entry` 存在 → `net` 合法（仅约束钩子内 host.http，默认拒绝）；无 `entry` → `net` 出现即 Parse。
- **不变量**：钩子脚本 runtime 无 op 派发（I1 的放宽形态：FakeEngine 断言改为「无 op 派发、仅钩子调用」）；声明式 auth 与钩子并存时钩子后注入（可覆盖）。
- **测试**：钩子桥 JSON 往返、origin 违规拒绝、401 一次重入、签名路径掩码、钩子超时/异常归一为 `Err(Parse)`（不崩壳）。

## 11. devserver 与双宿主关系（real-data-backend 分支文档的修订点）

分支文档（`docs/real-data-backend`）中以下计划**作废**，改为依赖 `:core:gtfs`：

- 私有 `GtfsIngestor`/`RtDecoder`/`CsvReader`/映射代码与 `org.mobilitydata:gtfs-realtime-bindings:0.2.0`（传递 protobuf-java）依赖 → 删除；
- `GtfsTransitApi` 变薄：`GtfsQueryEngine`（eager RtSource = 服务端主动轮询循环，服务端拥有时间）+ `Outcome→ApiResult` 一层 fold（Ok→200 / Empty→404 / Network→503+Retry-After / Parse→500 / Auth→503 带「上游认证失败」原因）；
- `sources.json` 的 `apiKeyParam/apiKeyEnv` 语义与设备端 `auth` 块同构（§9 对应表），保留；
- fixtures 源、故障注入、`/admin` 管理台、合同测试全部保留不动。

**双宿主一致性**：`DualHostConsistencySpec`——同一 mini feed，设备路径（ingest→GtfsBackend 六方法）与 devserver 路径（TransitApi 六方法）结果必须一致；映射 bug 只能修一处。

## 12. 模块布局与依赖方向

```
:core:model          不动
:core:gtfs           新增，纯 Kotlin JVM；api(":core:model")；零第三方依赖
                     csv/ · time/ · calendar/ · ingest/ · index/(+快照编解码) · rt/(wire 解码+原始记录)
                     query/(GtfsQueryEngine+RtSource+GtfsRtSnapshot)
:core:backend        增量：NativeBackendFactory.kt / RequestHook.kt / BackendPreparation.kt /
                     Manifest(declaration, entry 可空) / Negotiation(族+major) /
                     PluginManifestParser(engine 派生+declaration 捕获)          ← 无新依赖
:core:plugin-engine  增量：gtfs/ 包（GtfsBackendFactory/GtfsBackend/GtfsStaticStore/GtfsRealtimeStore/
                     GtfsSpec 校验/GtfsFeedFetcher 端口+KtorFeedFetcher/gtfsAuth 钩子桥）+
                     PluginLoader 分派 + PluginPackages entry 门控；api += :core:gtfs
:core:data           两行 additive（negotiate 透传 preparation）；不认识 GTFS
:feature:settings    BackendCard 渲染 preparation/attribution + 重试；表单机制不变
:app                 装配：GtfsDataDirs(filesDir/gtfs) + appScope + GtfsBackendFactory 注册进 PluginLoader（≈10 行）
:fixtures            + gtfs/mini/*.txt（2 线路/3 方向/约 12 站/跨夜班/日历例外/环线）——三方共用唯一事实源；
                     zip 由测试程序打包，.pb 字节由测试侧微型 wire 编码器构造（兼作解码器交叉验证），不存二进制 fixture
:plugins:gtfs-elk    内置真实示例：仅 src/main/resources/plugin/gtfs-elk/plugin.json（零 JS）；
                     由 :app 的 syncPluginAssets 拷入 assets/plugins/gtfs-elk/（§18）
:tools:devserver     （分支落地时）依赖 :core:gtfs；删除私有解析与 bindings 依赖（§11）
```

依赖方向：`gtfs → model`；`backend → model`；`plugin-engine → backend + gtfs`；`data → backend`；`devserver → gtfs + backend`。无环。`:core:gtfs` 不依赖 Ktor/Android/QuickJS/kotlinx-serialization 任何一方（KMP 门保持敞开）。

## 13. 测试面（接口即测试面；JUnit4 + coroutines-test 虚拟时间 + Turbine + Ktor MockEngine；禁公网，JVM 本地可跑）

| 测试 | 钉子 |
|---|---|
| `NegotiationSpec` 扩展 | **回归钉死「只比 major」洞**：`allbus.gtfs/1` → 族匹配 Active（有工厂）/未知族 Disabled；`allbus.gtfs/2` → major Disabled；`allbus.transit/1` 行为逐位不变 |
| `PluginManifestParserSpec` 扩展 | gtfs 协议→NATIVE+declaration 捕获；未知族→NATIVE；NATIVE entry 校验（可空/必须 .js）；gtfs 禁止字段 → Parse 报「不生效」；settings 非 SECRET → Parse；auth.setting 未声明为 SECRET → Parse |
| `PluginPackagesSpec` 扩展 | 仅含 plugin.json 的 zip 放行；带 entry 的 gtfs 包要求 entry 在包内 |
| `PluginLoaderSpec` 扩展 | gtfs 包分派到工厂且**纯声明式路径 FakeEngine 调用数=0**（I1）；无工厂→Parse；validate Err→Disabled 原因上设置页；QUICKJS 路径全量回归 |
| `CsvReaderSpec` / `GtfsTimeSpec` / `ServiceCalendarSpec` | 引号/逗号/CRLF/BOM/字段内换行；`25:10` 跨夜；America/New_York DST；周掩码+例外增删 |
| `GtfsIngestorSpec` | mini feed：众数 pattern、direction_id 缺失派生、seq==下标、first/last 跨夜、无 trip 线路剔除、重复 route_id→Parse、location_type 过滤、坏行阈值、zip bomb 守卫、超限中止→Parse（detail 建议include） |
| `SnapshotStoreSpec` | 编解码 roundtrip 等价；版本不符/损坏 → 从缓存 zip 重摄入；原子写 |
| `GtfsRtDecoderSpec` | 程序化字节→三类实体；合并 feed 按字段存在分类；未知字段/实体跳过计数；gzip 魔数；varint 边界 |
| `GtfsQueryEngineSpec` | 六 op × 错误矩阵全表（§7.2）；投影/环线最近出现/未命中计数；去重/limit/分页；时刻表回退（D−1/D/D+1、horizon） |
| `GtfsBackendSpec`（FakeFetcher+虚拟时钟） | 「安装→下载(进度)→摄入→查询」闭环；未就绪→Network(2s)；stale→realtime Network(30s)/arrivals 时刻表；单 feed 失败隔离；304；close 停用；准备态状态机全转移 |
| `AuthSpec` | MockEngine 断言 query/header 注入；静态/RT 401→Auth 分层；跨 origin 重定向剥离 auth；掩码断言；逐 URL 覆盖（MTA 形态） |
| `HookSpec` | gtfsAuth 桥往返；origin 违规拒绝；authFailed 一次重入；hmac 签名路径（SECRET 不进 JS）；钩子异常→Err(Parse) |
| `SettingsPreparationSpec` | preparation→UI 映射（Downloading 百分比/Failed 有无重试）；重试=reloadBackends 幂等；attribution 上卡片 |
| `RegistrySpec` 回归 | 注入 preparation 后 transit 插件行为逐位不变 |
| `DualHostConsistencySpec`（N3，devserver 落地时） | 同一 mini feed，设备路径与 devserver 路径六方法结果一致 |
| 手动基准（他机） | MBTA 摄入 <20s（P0 后预算 §17）、快照加载 <1s、RT 解码 <300ms、heap 峰值 < 预算+RT 瞬时 |
| JMH 基准（条件触发 §17 L10） | ingest 吞吐 / 六 op 延迟 / RT 解码回归基准；CI 尺寸缩放断言（宽松防抖动） |

## 14. 明确不做与后续项

**v1 不做**（形状已预设计，均为无损 additive）：实体映射钩子（`mapRealtime`，B 方案）、混合后端（JS op 覆盖原生能力，B 方案）、`host.gtfs.*` 宿主函数（挂 minHostApi 2 批次，与 host.io/host.kv 同批）、静态 URL 用户覆写、多机构聚合、推送、KMP 迁移。

**砍掉清单**（经论证删除，记录理由）：列别名/`{key}` URL 模板/timezone 覆写（GTFS 列名稳定、SECRET 不进 URL、agency.txt 是时区权威）；Room 导入（第二套数据表示 + 模式选择/日历在 SQL 表达不了 + JVM 测试纪律下只能他机跑）；逐查询流式扫描（百万行 × 10–15s 轮询不可行）；Driver 全量 SPI（refine/hooks/hybrid 今天零真实调用者，违反「单适配器=假想缝」；`NativeBackendFactory` 上的 GTFS+测试 Fake 已是真缝）；声明式 token 交换（token 流程千奇百怪，声明式会滑坡成配置语言——JS 钩子是正确形状）。

**失败时刻 UX 汇总**：下载失败 → 卡片红行 + 重试（=reloadBackends）；超大包/超预算 → 「超出设备解析上限」**无重试**（工单 11:超限归 Parse 不可重试,修复了曾把它归 Network 可重试的回归）+ 建议桌面端 devserver 浏览；静态 401 → 「认证失败」+ 去设置（SECRET 掩码表单）；RT 401 → 实时区 Auth 横幅 + 去设置，到站静默降级；单 feed 持续失败 → 该 feed 标红、其余继续；快照损坏 → 自动重摄入自愈。

## 14.5 实施评审遗留(2026-11-18 评审后修复情况)

评审(两轴)已修复:SECRET 不进钩子可见面(声明式 auth 于钩子后注入)、origin 违规 → 请求失败+日志、钩子异常 → Parse、静态未就绪 notices 拦截已删(公告只依赖 RT,工单 11)、CANCELED 行程跳过、VP label trip_id 兜底、告警文案去 HTML/压空白、环线最近出现投影、stop_sequence 原值列(rowSeq,1 基/非连续安全)、stopArrivals 以 stop_id 严格匹配、快照 CRC 校验和 + 原子 rename 修正、staleAfter=max(3×pollHint,90s)、UA/下载期上限、peek 期原生 validate → Disabled 展示、mapError/topAuth 等死代码清理。

**有意遗留(记录为后续项)**:attribution 页脚与 feed 健康行 UI 未接线(spec/health() 已备);Imported If-Modified-Since 条件请求未做(ETag 已够);环线 mini fixture 未加;SettingsPreparationSpec/RegistrySpec 回归测试待补;parseTable 全表物化(P0 字节级流式未落地——mini 规模无影响,MBTA 预算实现期验证)。frequencies.txt 已于 2026-12-08 增强中实现(见 §19)。

## 15. 实施阶段

| 阶段 | 内容 | 验收 |
|---|---|---|
| N0 | 接缝诚实化：Negotiation 族表、parser engine 派生+declaration、entry 可空、PluginPackages 门控、SPI+RequestHook+Preparation 类型、loader 分派（无工厂→Parse） | 既有全套测试绿 + NegotiationSpec/ParserSpec/LoaderSpec 新钉子绿 |
| N1 | `:core:gtfs` 纯核心：csv/time/calendar/ingest/index/快照/rt 解码/QueryEngine + mini fixtures（**含 §17 P0 性能定案**：字典 arena、字节级 CSV、文件跳过+过滤下推、服务日 bitset、内存映像快照、ZipFile 依赖序解析） | §13 前 9 项 spec 全绿 |
| N2 | 设备壳：两 Store/fetcher/工厂/钩子桥 + settings 卡片 + :app 装配 | §13 后 4 项 spec 全绿；mini feed 端到端（安装→激活→六屏）走通 |
| N3 | devserver 迁移（分支落地时）：QueryEngine 适配 + DualHostConsistency + 分支文档修订 | 合同测试绿 + 一致性 spec 绿 |
| N4 | 真实源验收（他机/真机，沙箱外）：MBTA 全流程、TransLink key 流程、Metro Transit probe | manual-e2e-checklist 增补后通过 |

## 16. 风险与缓解

- **MBTA 级规模**：include 过滤 + 双守卫（zip/索引）确定性失败 + 快照冷启动；首次摄入期间全 op 可重试 Network 自愈（PollEngine 节奏）。
- **钩子引入 QuickJS 到 GTFS 路径**：仅钩子脚本、无 op 派发；origin 强制 + net 白名单 + 超时/异常归一；纯声明式路径保持零 runtime。
- **跨 origin 剥离 auth 后的 401 误报**：`Err(Auth)` 文案说明「重定向目标不接受凭据」，卡片给源站 URL 诊断。
- **quickjs-kt 钩子桥稳定性**：桥接面只有 `{url, method, headers}` JSON，与既有 SandboxHostFunctions 同栈；引擎缝已隔离，可回退。
- **重定向策略与机构 CDN 兼容性**：N4 probe 实测；必要时白名单化「同注册域跨子域重发 auth」为 minor 扩展。
- **时钟/DST 边界**：ServiceCalendar/GtfsTime 纯函数虚拟时间全覆盖（America/New_York 真实时区钉住）。

## 17. 性能优化设计（2026-11-18 增补，参照 MobilityData/awesome-transit 生态标杆裁定）

三条热路径：**摄入**（下载→inflate→CSV→索引）、**RT 轮询**（每 10–15s：下载→wire 解码→映射）、**冷启动**（快照加载）。优化全部落在接缝之后——六 op 接口、manifest、`:core:gtfs` 对外面零改动（快照格式与 ingest 内部表示本就是 internal seam）。预算汇总：MBTA 摄入 30–90s → **8–20s**；中等城市 5–15s → **2–6s**；冷启动 2–4s → **<1s**；站点页 RT 轮询网络量**减半**；索引内存持平或更低。

### 17.1 P0 定案（设计期定案，返工代价大）

| # | 杠杆 | 内容 | 收益 | 生态参照 |
|---|---|---|---|---|
| L1 | 字典驻留 + UTF-8 字节竞技场 | 全部 id/名称单份 UTF-8 存于单个大 `ByteArray`（arena+offset），引用一律 `Int`；行解析字节→字典 Int，不 materialize String；stop_id 数百万次重复 → Int 索引 | 字符串开销 −60–70%，比较走 Int | CGTFS（C 纯内存索引）、MOTIS（low memory 大时刻表） |
| L2 | 字节级 CSV + 列剪枝 | inflate 后字节上直接切字段（ASCII 快路径）；stop_times 只读 trip_id/stop_id/stop_sequence/arrival_time/departure_time 五列，其余列跳边界 | 解析吞吐 3–10× | just_gtfs（C++ fast reading） |
| L3 | 文件级跳过 + 过滤下推 | `shapes.txt`（常为第二大文件，域模型无坐标）/transfers 整个不解析；`include.routeTypes` 下推到解析期——ZipFile 按依赖序先解析 routes→trips→stops 小表建过滤集，stop_times 解析时按 trip 字典直接跳行；票价表虽解析但都是小表，不进入 stop_times 热路径 | MBTA bus-only 处理量约减半；比摄入后过滤强一个量级 | gtfstidy/partridge 的按需读取取向 |
| L4 | 快照 = 内存映像（format-first） | 磁盘格式扁平分节：`[header][字典 arena][routes][trips][patterns][按 trip 分段 stop_times][日历 bitset][预构建 detail]`；加载 = 整读 `ByteArray` + 视图化，不做对象图反序列化 | 冷启动 2–4s → <1s（瓶颈变磁盘读取） | CGTFS 存储布局、MOTIS 二进制时刻表 |
| L5 | 服务日 bitset | 每 `service_id` ingest 时预计算有效期内每日 bitset（一年 ≈ 6 long/service）+ calendar_dates 例外并入；`operates(date)` 由周掩码+例外惰性判定变 O(1) 位与 | 时刻表回退每轮询必碰，查询 O(1) | RRRR/RAPTOR 生态标准技巧 |
| L8 | 按 PollKey 取 feed | RT Store 按当前查询需求拉：`stopArrivals`→仅 TU、`routeRealtime`→仅 VP、`notices`→仅 Alerts、`kind: all` 合并 feed 恒拉 | 站点页网络减半；后台提醒只拉 TU（电量） | OneBusAway 实际负载形态 |
| — | ZipFile 随机访问 | ingest 从 `ZipInputStream` 改 `ZipFile`（中央目录）——依赖序解析、过滤下推、进度按条目计的前提；zip 已落磁盘缓存，无额外 I/O | L3/条件层的前置 | CGTFS |
| — | 搜索键预计算 | routes/stops 小写规范化键 ingest 时建好；查询免逐键 lowercase 分配 | 目录/搜索零分配热路径 | — |

### 17.2 条件触发层（预算实测不达标才做；触发条款）

- **L6 stop_times 分块并行解析**：zip 顺序 inflate（DEFLATE ~200MB/s，非瓶颈）按换行边界切块 → N 个解析协程并行切列 → 计数排序 O(n) 归并回 trip 分段。**触发**：P0 落地后 MBTA 实测仍 >20s。复杂度局限在 `GtfsIngestor` 内部。
- **L7 RT 解码缓冲复用**：wire 解码器复用可变缓冲，原始记录存 primitive 紧凑行（`[tripRef, stopSeq, status, occ, …]`）而非每实体 data class。**触发**：profiler 证明每 10–15s 轮询的 GC 压力（瞬时 ~50MB/s 分配）干扰帧率。
- **L10 JMH 基准模块**：`:core:gtfs` 纯 JVM 可挂 JMH——ingest 吞吐/六 op 延迟/RT 解码回归基准 + CI 尺寸缩放断言（宽松防抖动）。**触发**：N1 验收时建立基线，此后防性能回归。

### 17.3 明确不做（生态反向裁定）

| 参照（awesome-transit） | 取向 | 裁定 |
|---|---|---|
| Conveyal gtfs-lib | 磁盘背页存储、任意规模 | 否——目标规模靠 L3 过滤+双守卫已覆盖；移动端磁盘随机读慢于内存映像 |
| Node-GTFS | SQLite 存储查询 | 否——查询全是进程内 join（trip/pattern/stop 索引），无关系型需求 |
| OTP / R5 / RRRR | RAPTOR 行程规划 | 不适用——不做 journey planning；仅借服务日 bitset（L5） |
| gtfs-realtime-bindings | protobuf-java 全量绑定 | 保持手写 wire 解码（依赖裁定不变），GC 问题由 L7 条件解决 |

## 18. 内置真实示例与真实 feed 兼容性修订（2026-11-18）

为验证「声明即用」并非纸面能力，仓库内置一个真实城市的可运行示例：

- 位置：`plugins/gtfs-elk/src/main/resources/plugin/gtfs-elk/plugin.json`（**一个文件，零 JS**）。
- 城市/机构：波兰埃乌克（Ełk），MZK Ełk 公交。
- 数据源：静态 `https://mkuran.pl/gtfs/elk.zip`，GTFS-RT（车辆位置 + 行程更新合并 feed）`https://mkuran.pl/gtfs/elk.pb`；由 mkuran.pl 从运营方数据生成，**CC0 1.0**。
- 装配：`:plugins:gtfs-elk` 资源 → `:app` 的 `syncPluginAssets` → `assets/plugins/gtfs-elk/` → `BUNDLED_PLUGINS` 列出，设置页可直接启用；默认后端仍是离线 demo。
- 实测（2026-11-18）：静态包 575KB，摄入 ~270ms → 16 线路 / 296 站 / 2,083 班次；RT 单次 18 车 / 18 条行程更新；到站可产出真实分钟级预测，线路实时可列出车辆（变体 pattern 投影不中的车按设计跳过）。

真实 feed 暴露并修复的兼容性问题（全部有 JVM 回归测试钉住）：

1. **GTFS-RT wire 字段号以官方 proto 为准**（原先多处偏移）：`TripDescriptor{route_id=5, direction_id=6, schedule_relationship=4}`；`VehiclePosition{timestamp=5, vehicle=8, occupancy_status=9}`；`TripUpdate{timestamp=4, delay=5}`；`StopTimeUpdate{stop_id=4, arrival=2, departure=3, schedule_relationship=5}`；`Alert{header_text=10, description_text=11, severity_level=14}`。测试侧微型编码器同步修正，避免「编码器与解码器同错」自洽假绿。
2. **只有 `calendar_dates.txt` 的静态包**：加开日期即服务运行日（Ełk 形态），`ServiceCalendar` 不再丢弃无 `calendar.txt` 的服务。
3. **TripDescriptor 可选字段**：仅给 `trip_id` 的 RT（Ełk/Gdańsk/Warsaw 常见）按静态 trip 回退解析 route/direction，不再整条丢弃。
4. **仅给 `stop_sequence` 的 TripUpdate**：无 `stop_id` 时按行程行（`rowSeq` 原值，1 基/非连续安全）映射到站点；`current_status` 缺省按 proto 默认 `IN_TRANSIT_TO` → `MOVING`。
5. **无 `direction_id` 且无 `headsign`**：按众数 pattern 的首末站走向推断 0/1 双向（Ełk 线路详情由此得到去/回程），单一 pattern 的线路不会凭空多出方向。
6. 预测全落空的分组不再以空卡出现在到站列表；`KtorFeedFetcher` 补上机构礼貌 `User-Agent`（调用方可覆盖）。

**手工验收**：设置页启用「埃乌克公交（波兰）」→ 准备卡片到 `Ready(16 线路 · 296 站 · 2026-11-18)` → 搜索线路 → 双向站点表 → 站点详情出现实时分钟数；断网后保留上次数据。已加入 [manual-e2e-checklist.md](manual-e2e-checklist.md) §6.1。

## 19. 2026-12-08 增强：到站可信度 / 场景化公告 / 票价 / 站点层级

新增能力开关（`Capability`，wire 名与插件 op 同名）：`ARRIVAL_DETAILS`、`NOTICE_SCOPES`、`FARE_INFO`、`FARE_QUOTE`、`STATION_DETAIL`、`FREQUENCY_INFO`、`TRIP_MODIFICATIONS`。自定义后端在 manifest 声明后，宿主才展示对应增强区块；GTFS 后端按 feed 内容派生（票价/频率在摄入后动态并入 manifest，站点层级/到站增强在声明期派生）。

**静态**：
- `stops.txt` 解析全部 `location_type` 0..4，保留 `parent_station/platform_code/stop_code/wheelchair_boarding/level_id/zone_id/stop_desc/stop_url/tts_stop_name`；`pathways.txt`/`levels.txt` 解析并挂索引；`GtfsStaticIndex.stationDetail()` 把站台/出入口/上客点向上归并到车站，返回站台、出入口、路径、楼层。
- Fares v1（`fare_attributes`/`fare_rules`）→ `RouteDirection.fareInfo` + 旧 `fare` 文案；Fares v2（`fare_media/products/leg_rules/transfer_rules/leg_join_rules/areas/stop_areas/networks/route_networks/rider_categories/timeframes`）→ `FareEngine` 起终点试算 `fare_quote`。
- `frequencies.txt` → 频率制班次：`scheduledDepartures`/`hasDeparture` 按 `start + k*headway + 站内偏移` 展开，模板 stop_time 不再作为单班；`RouteDirection.frequency` 给出方向级 headway 摘要。
- 快照格式升级到 **v4**（站点层级/pathways/levels + 票价表 + 频率表）；旧版本拒收并从缓存 zip 重摄入。
- 搜索/就近返回扩展后的 `StopSummary`；线路详情 `StopOnRoute` 携带站台/编号/无障碍字段。

**GTFS-RT**：
- `StopTimeEvent.uncertainty/scheduled_time`、`StopTimeProperties`（assigned_stop_id/stop_headsign/pickup/drop_off）、`TripUpdate.vehicle`、`TripProperties`、`VehiclePosition.stop_id/position/congestion_level/occupancy_percentage/multi_carriage_details`、`VehicleDescriptor.license_plate/wheelchair_accessible`、`FeedHeader` 版本/增量信息、`FeedEntity.is_deleted` 全量解码；只给 `stop_id` 的车辆经静态索引投影到众数 pattern。
- `TripDescriptor.start_date/start_time` 参与服务日与实例键：同一 `trip_id` 的多个频率制实例不再合并；预测/静态时刻按 `start_date` 计算。
- `Alert.informed_entity`（agency/route/route_type/trip/stop/direction）、cause/effect、url、TTS、image、communication/impact periods、多 active_period 全量解码；公告按作用域过滤并展示富内容。
- `FeedEntity.trip_modifications` 解码为 `TripModification`，按 selected trips 的线路/方向过滤；线路实时与站点到站携带改道/替换站点，线路详情展示横幅。
- 站台码：`assigned_stop_id` 优先解析静态 `platform_code`，缺失回落原始 id。

**UI**：
- 到站卡/车辆卡按字段可选显示：置信区间、车牌、无障碍、拥挤百分比、路况、多车厢、站台、headsign、短名、延误、频率 headway；空字段不占布局。
- 线路详情：结构化票价摘要/明细、频率 pill、临时改道横幅；站点详情：车站/站台/出入口/楼层/路径区块；公告屏与线路/站点详情：严重度/原因/影响/作用域/图片/链接/TTS。
- 所有增强区块都遵循「字段缺失即隐藏」，且按后端已声明能力门控（7 个新 Capability：宿主只展示声明过的区块；GTFS 后端按 feed 内容派生）。
- 作用域公告语义 = GTFS-RT 原生：每个 informed_entity 独立成一个 `NoticeScope`，实体之间 OR（任一命中即相关）、实体内部维度 AND；`Notice.scope` 单数 wire 字段保留兼容（视为唯一实体）。
- 公告取数按显式站点（线路/站点详情各自的 site），不再跨后端串数据；改道横幅合并 `route_detail` 静态改道与 `route_realtime` 实时改道（按 id/行程去重）。

**已知边界**（记录而非隐藏）：
- Fares v2 未实现无 `rule_priority` 时的「排除已列 network/area」语义、`duration_limit_type` 的真实时间评估、`fare_leg_join_rules` 的 effective leg 合并；v1 的 zone 约束不参与线路级摘要。多腿链 type=2 规则按「逐对购买」累计（换乘产品逐对覆盖,不重复计已覆盖段）；换乘文案为结构化 `FareTransferInfo`（文案由 UI 拼资源,核心层不产用户可见文字）。
- TripModifications 的 `start_times/service_dates` 未参与实例级过滤，`propagated_modification_delay`/`shape_id` 未映射，替换区段只取首末 selector 的 stop_id，未展开中间站。改道与告警按 `Modification.service_alert_id` 逐条关联；无 id 的改道以 `trip:<trip_id>` 为稳定键且不挂告警文案。
- `frequencies.txt` 的 `exact_times` 忽略（按 headway 语义）；`end_time` 约束**首站发车实例**（`start + k·headway < end`），本站到达叠加站内偏移；方向 headway 摘要是全天 min/max，不区分时段；RT TripUpdate 预测无法从 `start_time` 还原 headway，`Arrival.frequency` 主要来自时刻表回退。
- 就近/搜索未按 parent_station 去重站台；`stop_access/stop_timezone` 已解析入快照但未进领域模型。
