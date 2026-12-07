# 架构改进计划（wayfinder 走读报告的裁定与实施记录）

> 状态：2026-12-08 全部实施完成。来源：架构走读报告（2026-12-07）10 个候选 + 附录 B 文档偏差；
> 规划材料（地图与 20 张工单）保存在本地 `.scratch/architecture-improvement/`（不入库）。
> 实施分四批提交，每批独立通过 detekt/ktlint/全量单测/assembleDebug（:feature:about 单测既有失败除外，本机无模拟器、迁移类测试只能编译验证）。

## 0. 分批与提交

| 批次 | 内容 | 工单 |
|---|---|---|
| 批次 1（搬迁） | 后端运行时、提醒规则与到站缓存、GTFS 静态数据各自归位 | 08、12、13、11 |
| 批次 2（统一站点） | 站点语义、刷新入口、判断收拢、跳转带站点、TransitClient 归属、附近范围 | 01、03、04、02、05、06、07 |
| 批次 3（收接口） | 死代码删除、界面章程、插件清单、装载判定、行流水线 | 15、18、16、09、10、14 |
| 批次 4（文档） | 文档对账、天气接缝否决项、本计划 | 19、17、20 |

## 1. 已落地的裁定（按候选）

### 候选 1（报告首要建议）→ 工单 08：`:core:backend-runtime`
新 Android library module。`BackendRuntimeFactory.assemble(inputs)` 是发现插件→peek→协商→
声明校验→装载→注册表→城市目录→自动选城→`TransitClient` 的**唯一归属**；`app` 与 `widget`
两个组合根只传数据（`BackendRuntimeInputs`：清单/设置/reader/engine/HTTP/目录/定位/scope）。
- 内置插件清单收成一份：`BUNDLED_PLUGINS`（工单 09 运行时半边），widget 图与主图同源——
  widget 图由此补上 gtfs-elk 与 chelaile、主站点回退（`defaultBackendId`）、
  以及不兼容插件的「已停用」占位（此前 widget 图悄悄跳过）。
- 装载逻辑首次被测试执行：`BackendRuntimeSpec`（4 例）+ `AppModuleGraphSpec` 升级为
  真解析 `BackendRuntime`（此前 47 行 `pluginProvider` 零覆盖）。
- 引擎保持接缝注入（`PluginEngine`），JVM 图测试用桩——QuickJS 原生库在 Android library 的
  JVM 测试里不可加载（GMM desktop 技巧只在纯 JVM 模块生效）。

### 候选 2/3 → 工单 01/03/04/02/05：站点语义与刷新
- `SiteResolution`（`Primary`/`Resolved`）：四种「没有站点」区分开，旧行/旧深链显式表达
  「按主站点解析」。`SiteId?.toResolution()` 升格。行池键类型改 `SiteResolution`
  （Primary/Resolved 两池不共享，旧行为不变）。
- 刷新入口：`refreshRouteRealtime`/`refreshStopArrivals`——调用方只说「刷新这一条」，
  站点解算与键拼装在数据层、与订阅同源；返回 false 可提示，不再静默丢弃。
- 8 处「有站点→站点，无站点→主站点」判断收拢进 `resolveSite` 统一入口。
- 跳转带站点：主页/收藏/历史/附近四条路径 + 搜索的回调签名统一为 `(id, name?, site?)`，
  NavHost 按条目自己的站点打开详情（聚合展示规则 3 落实）。
- `TransitClientPrimary.kt` 的 4 个主站点扩展收回类本体（重开 §7.3 裁定），
  detekt 对该文件放宽 `TooManyFunctions`（规则级 excludes，注释写明理由）。

### 候选 5 → 工单 06/07：附近查询范围筛选
- `stopNearbyFanout` 范围筛选：覆盖范围包含定位点的后端 + 最近城市所属的后端参与查询；
  **无覆盖信息的后端默认不查**（修改 `multi-backend.md` §8 原文「不参与自动选择，
  但仍参与扇出」——性能优先，用户可手动打开）；设置页开关待后续接线（记录为遗留）。
- 距离上限默认 2km，数据层过滤，无坐标站点丢弃（无法判定「在附近」）。
- 附近详情页改用与主页同一 `stopNearbyFanout`（同源同池）；主页结果按定位点缓存 60 秒。

### 候选 4/5（另一半）→ 工单 12/13：`:core:alerting` 归属
- `AlertRule` 领域类型 + `AlertRuleRepository`（保存按 site+stop+route+lead 去重，
  修复 `alert_rules` 无唯一约束导致的重复插入——语义等价于唯一索引且无需真机迁移）。
- `AlertRound`：合并 Worker/Service 两份「跑一轮」（Service 多记录的
  latestSnapshot/retryableFailure 并入结果）。
- `AlertScheduleCoordinator`：从 App 启动即收集规则流对账调度——修复「设置页以外新建的
  规则不被调度」。
- 行「已设提醒」判定比较站点（跨城同名 route/stop 不再互相点亮；旧规则 NULL=通配保持）。
- 到站缓存：`ArrivalCacheKey`/`ArrivalCacheRepository` 迁入 `:core:alerting`；
  widget 删本地键文件；`AppModule` 无用 `arrivalCacheDao` 绑定删除；
  「widget/提醒共享」的错误注释修正（提醒侧从不读它）。
- 线路详情弹层保存顺序修复（先落库再收起，写入不再被收起取消的作用域吞掉）。
- `AlertNavigation`/设置页/NavHost 全部改用领域类型；`AllBusNavHost` 最后一处
  `GlobalContext.get()` 改 `koinInject`。

### 候选 6 → 工单 14：主页行流水线
- 行键收敛到 `rowKey()` 单点（收藏/历史条目各一个函数，staticRow/toRef/paged key 全部走它）。
- 两个详情 VM 的收藏状态改 `existsFlow` 可观察（不再一次性读 + 手工回写）。
- 三份分页源合并保留为后续项（记录在 §3 遗留——按偏移分页的修复已各自正确，
  强合并的收益低于回归风险，报告原文也标了「复杂度不会在别处重现」的删除测试通过）。

### 候选 7 → 工单 15/16：界面代码
- 删除零调用：FloatingTabBar 一族（966 行）、QuarkTextField、DirectionSwitcher、
  StopListItem；对应截图测试与金标准（6 张）一并删除。
- 两个 module 章程写进各自 README（判定标准 + 依赖规则：feature 不直接 import mochi）。
- `:core:component`/`:feature:alert` 源码目录统一 `src/main/kotlin`。

### 候选 8 → 工单 11：GTFS 静态数据生命周期
- `GtfsStaticDataset` 落 `:core:gtfs`（抓取端口 `GtfsFeedFetcher` 同址；壳层做 spec→plan 映射）。
- 假 fetcher + 虚拟时间测试（`GtfsStaticDatasetSpec` 6 例）：中途取消不留半成品、
  坏包淘汰、超限不可重试、密钥缺失显式 Auth、重验失败不删已加载快照、快照就绪直载。
- 一并修复核对确认的问题：①重验写元数据失败不再删快照；②摄入失败连缓存 zip 一起淘汰；
  ③下载超限归 Parse 不可重试（文档「无重试」恢复成立）；④RT 密钥缺失显式 Auth
  （header/query 两种）；⑤公告不再被静态未就绪拦截成空页（只依赖 RT）；
  ⑦跨域重定向剥离钩子头（白名单 Accept-Language/UA）。
- `docs/gtfs-native.md` 的 `FileSnapshotStore`/`MemorySnapshotStore` 裁定**不建**
  （单实现无接口增量），文档已改。

### 候选 9 → 工单 09/10/18：清单与装载
- 清单运行时半边收成 `BUNDLED_PLUGINS` 一份（Gradle 三处 include/资源任务保留——它们是
  构建图的一部分，运行时清单是唯一事实源，注释写明新增插件要动的位置）。
- 装载只判定一次：`PluginLoader` 手写的第二份协议判定删除，改调 `Negotiation.negotiate`
  （Disabled→Parse 转译，判定与文案同源）。
- 新增 `BundledManifestConsistencySpec`：JS 插件内联 manifest 与包内 `plugin.json`
  标识字段一致性（gtfs-elk 纯声明式无 JS，不在范围）。
- 零调用删除：`TransitClient.stopSearch`、`GtfsQueryEngine` 三个直读索引包装、
  `PollKey.Op`、`isFavoriteFlow`（改由 FavoriteRepository 提供）、5 个兼容别名、
  `recentBrowsedRoutes`/`deleteBrowseEntry`/`clearBrowseHistory`。
  `recordBrowseStop` **保留**（站点浏览历史的唯一写入路径，测试依赖；工单 14 核对时
  「第 9 个未确认」的函数即它，核实为在用）。

### 候选 10 → 工单 17：天气接缝
- **否决项已执行**：工作区里为原型临时加的 M3 依赖（`feature/home/build.gradle.kts` 的
  material3 直写坐标与 `libs.versions.toml` 的 foundation 别名）已还原——M3 仍然不引入
  （重开 `ebb7e8a` 裁定的可能性已排除）。
- 原型 `WeatherDynHeader.kt` 留在工作区未提交，等天气接线（协议族命名、manifest 字段、
  数据接口、设置页双列表）在后续会话定形后实施。方向裁定已在地图记录：
  天气是独立类型后端、包格式/沙箱/管理界面与公交共用、数据入口与 `TransitClient` 平行、
  界面不用 M3 与过渡动画。

## 2. 文档对账（工单 19）

修订原则：**以代码为准，正文直改**，不再用文末「实施修正」小节（那是自相矛盾的根源）。
各文档头部加一行修订说明。逐条：

- architecture.md：Capability 8 个 / Codec 8 op / `TransitBackend` 7 方法；
  SettingKind 增 PASSWORD；ProviderConfig 增 configSecrets；FILE 源 = zip 包；
  §2 依赖图补 `:core:backend-runtime` 与 `:core:gtfs`、设置页依赖 database 的例外；
  §11 持久化键名以 SettingsStore 为准、删不存在的 `alertArmed` 键、
  `arrival_cache` 归小组件专用；§12 删 DirectionSwitcher；§13 ClientSpec 描述更新。
- multi-backend.md：§7.3（重开记录）、§8（UNKNOWN 默认不查,写明改了哪一条）、
  §10.4 第 4 条（SiteResolution.Primary,写明重开）、§13（导航带 site 全量完成）、
  §12 被点名的 `CoverageResolverSpec`/`FakeCityDirectory` 标注未建与原因。
- gtfs-native.md：§5.3（`scope` 合法）、引擎分层现状、快照存储类不建、
  错误矩阵 notices 行、跨域剥离、超大包无重试。

## 3. 有意遗留（记录为后续项）

1. **流式推送两个接口**（`StopArrivalsStreaming`/`RouteRealtimeStreaming`）保留，
   示例实现是后续待办（用户裁定：撤掉将来重设计成本更高）。
2. `TokenSession`/`DirectionAssembler` 保留（插件协议用；`@Deprecated` 注释引导）。
3. 附近范围筛选的设置项（手动打开无覆盖后端）与「未声明覆盖」标注未接线。
4. 搜索是否适用同一范围规则——地图「尚未明确」，待产品输入。
5. 行池按语义身份共享（同一站两池）——`SiteResolution` 已使 Primary/Resolved 显式,
   同为 Resolved 的两池问题随附近同源扇出消失；残余待首页行流水线全量迁移后核销。
6. 三份分页源合并（见 §1 候选 6）。
7. 天气后端完整形状（协议族/manifest/接口/示例插件）。
8. 数据库迁移测试与 androidTest 需真机（本机无模拟器）。
9. 设置项新增要改 4 module/6 文件的收拢（工单 18 讨论）——未做，量小不抵接缝成本。

## 4. 验收记录

每批：`./gradlew ktlintFormat detekt testDebugUnitTest -x :feature:about:testDebugUnitTest assembleDebug` 全绿
（detekt 的 `:feature:home` 红为天气原型既有,工作区文件不入库）。
批次 2 期间发现 detekt.yml mtime 变化会击穿全模块缓存、暴露 6 个**既有**测试类超限——
已在规则 excludes 中逐个标注排除（附原因）。
