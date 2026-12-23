# 导航栈重构结单（2026-12-23）

> 状态：已实施并验收（本地图终点）。对应地图 `.scratch/navigation-refactor/map.md`。
> 两仓改动均在工作区，提交见文末记录。

## 1. 裁定回顾（建图会话定版，不重开）

- **Tab 模型 = Nav3 多栈**：每 Tab 一条 `NavBackStack`，根条目分别为
  `HomeRoot/NoticesRoot/ProfileRoot/SearchRoot`；并行状态
  `rememberSaveable selectedTabKey` + `SaveableStateHolder` 整层删除。
- **重入主症状 = 同类页数据串台**（非历史重复记录、非 VM 双建）。
- **施工边界**：AllBusAndroid 与本地 mochi fork（`dev-custom`）都可动。
- **编码策略**：减少防御性编程；可预测错误 → 编译错误或 `require/check/error()`
  fail-fast；不可预测外部输入（深链 URI、系统设置）→ 唯一入口解析成强类型，
  入口外禁 `?:`/`takeIf`/try-catch 传播；编译期不变数据不加无谓 `remember`。

## 2. 串台链（工单 01 结论）

静态证据已核到库实现（Navigation3 1.2.0、lifecycle-viewmodel-navigation3 2.11.1、
koin-compose-viewmodel 4.1.0 源码）：

1. `NavEntry.contentKey` 默认 = `"$key:${key::class}"`；等值 key 两次入栈 =
   同一 contentKey。
2. `ViewModelStoreNavEntryDecorator.onPop = { provider.clearKey(contentKey) }`，
   按 contentKey 分仓；`onPop` 只在「末条出栈 **且** content 离开组合」触发。
   同 key 双实例时上层 pop 不清，下层 VMStore 被复用，`init` 不重跑、旧状态沿用。
3. 旧 `pushOnce` 只防栈顶同实例，`RouteDetail → StationDetail → RouteDetail`
   同 key 叠层可达。

**类型归属：两者皆是**——SaveableState 与 VMStore 都按 contentKey 共享。
**同 key 可达叠层点（旧宿主行号）**：RouteDetail 跳 StationDetail、同 RouteDetail
回跳、StationDetail 自跳、地图页回 RouteDetail、面板 openRoute/openStop、
搜索结果跳转、深链 station 落栈。本次以「可重复入栈路由自带 `instanceId` 破等值 +
每栈独立 decorator/Provider」根除，不再靠运行时互窥。

**限制说明**：本票结论来自源码级静态链 + 既有单测覆盖；未另做真机/instrumentation
复现。工单 01 的「可复现路径」验收以静态链成立 + 修复后同 key 双实例必然不再
同 contentKey 达成，证据等级在此如实登记。

## 3. 实施结构

### 3.1 四栈宿主（`AllBusNavHost.kt`）

- `AppTab` 枚举（HOME/NOTIFICATION/PROFILE/SEARCH）承载 Tab，字符串键与
  `DockTabKeys` 删除；`AllBusDockBar<T>` 泛型化。
- `rememberTabStates()` 常驻四栈：每栈 `rememberNavBackStack(根)` + 本栈
  SaveableStateHolder decorator + 本栈 `rememberViewModelStoreProvider(key = Tab 名)`
  的 VMStore decorator；装配后 `check` 根键不变式（进程重建恢复损坏即失败）。
- 每帧四栈 `rememberDecoratedNavEntries` 只建条目表；只把活动栈条目喂给
  `MochiNavEntriesHost`，非活动栈整帧不组合（防误判 pop 清状态）。
- 返回语义：栈内 pop → 栈根时非 HOME 切回 HOME → HOME 根交系统退出
  （`onCrossStackBack`）；切 Tab 不清栈。
- 深链唯一入口 `resolveDeepLink` → sealed `DeepLinkLanding`
  （FixedTab/CurrentTab/Ignored）：station→HOME、commute→PROFILE、alight→当前栈；
  Ignored 由调用方打显式日志，入口外无判空传播。

### 3.2 强类型（工单 09 清单落地）

- `AppRoute`：线路/站点/方向/车辆改值类 id；站点归属统一
  `site: SiteResolution`（缺省 Primary）；可重复入栈路由（详情/地图/公告详情/
  天气/面板详情/下车提醒/通勤列表与编辑）自带 `instanceId`，同站二次入栈必不同键。
- `BackendId/RouteId/StopId/DirectionId/VehicleId/SiteId/SiteResolution` 加
  `@Serializable`（`core:model`、`core:data` 补序列化插件与 json 依赖；
  `docs/architecture.md` 的 model 口径已同步修订）。
- `TransitClient` 新增 SiteResolution 重载（route/stationDetail/fareQuote/
  observe/notices/capabilities/supports），统一一次解算；`launchScopedNotices`
  改收 `SiteResolution`。
- 四 VM（RouteDetail/StationDetail/RouteMap/StationMap）构造收 `SiteResolution`；
  持久化身份走 `SiteResolution.persistedSite` 同步投影（Primary→null、
  Resolved→site）——**不**异步解算回填，保证收藏键/历史键恒定且与旧格式兼容。
  `AlightAlertArgs` 同改值类入参，落库身份用同一投影，不缓存异步结果。
- Koin 工厂改强类型 `parametersOf(RouteId, SiteResolution)` 等；
  `AlightAlertArgs` 直接传值类字段。
- 分派改密封子类型穷尽：`AppRoute.Secondary`（地图/公告/关于/天气）与
  `AppRoute.SettingsDomain`（设置/提醒/通勤）两组标记，子函数参数即子类型，
  `when` 无 `else`——新增路由漏接线编译期报错。跨界转发用 `checkNotNull`
  安全断言（分支内类型不符即接线错误，启动期失败）。
- `remember` 清理：转发 lambda 与 `rememberDockItems`、形状工厂包装删除；
  状态语义型（NavBackStack、decorator、高度实测、rememberUpdatedState、
  系统设置快照）保留。

### 3.3 fork（`MochiNavEntriesHost` 与同步）

- 新增 entries 模式宿主：活动栈快照 + 活动栈 + `onCrossStackBack`；
  引擎按 contentKey 同步，整栈替换（公共前缀为空）直接摘除旧条目不演退场。
- `MochiNavEngine.keyByContentKey` 双模式登记（backStack 模式由 loggedProvider
  写、entries 模式按「条目顺序 = 栈顺序」写）；`MochiNavSync` 三处建条目统一走
  `entryKey()` 同步 fail-fast，缺登记不再静默降级来源转场；`handlePush` 恢复
  「新页带 mochiSource 即冲掉 closing 页」的既有转场条件；同步末尾剪枝
  `entryLog/keyByContentKey` 只留序列内条目。
- 两宿主共用 `rememberMochiNavGeometry` / `rememberMochiNavSceneConfig` 装配，
  删除复制块；`MochiBackButton` 历史从已登记 key 取。

## 4. 启动期断言与玻璃契约

- 四栈根键不变式：`rememberTabStates` 装配后逐栈 `check`。
- entries 宿主：`require` 快照非空且与活动栈等长。
- 玻璃契约：App 宿主恒 `windowGlass=false`，并以 `check` 断言地图 WebView 页
  （RouteMap/StationMap/NearbyMap）与整页玻璃取样永不同时启用（按活动栈 key 判，
  `NavEntry.key` 私有不可读）。

## 5. 验收（2026-12-23 实测）

- `:app:assembleDebug` 通过；`:app:testDebugUnitTest` 通过。
- 受影响单测全过：`RouteDetailViewModelSpec`、`StationDetailViewModelSpec`、
  `MapViewModelsSpec`、`AlightAlertViewModelSpec`、`AppRouteSpec`。
  期间修复的真实回归：Primary 若异步解算回填会改变收藏键（`route::1` →
  带站点段），与旧格式不兼容——已由同步投影口径消除。
- `detekt` + `ktlintCheck` 全仓通过。
- fork `:mochi-compose:testDebugUnitTest` 通过（含 `MochiNavSyncTest`、
  `NavTransitionRenderingTest`）。
- 双轴 code-review（Standards/Spec）发现项已逐项修复：fork 来源转场条件与
  登记剪枝、同步键检查、宿主静默分支、深链未登记日志、提醒强类型与落库口径、
  Dock 命名、两宿主装配重复、model 文档口径。

## 6. 已知边界（不在本次范围）

- 旧进程 saved-state 的兼容：`SavedStateDecoder` 直读 Bundle，多余旧键忽略，
  缺失新字段走默认值（`site = Primary`），进程重建回到根栈语义可接受；
  详情栈细节不承诺与旧版本逐字一致。
- 真机转场手感、预测性返回、地图 WebView 玻璃安全需真机回归（库的成熟部分
  本次只恢复既有条件，不改视觉口径）；截图金标准见各 feature 既有门禁。
- `recordHistoryOnExit` 仍由详情屏 `DisposableEffect` 触发（覆盖/转场离开也会
  记录），未迁 entry onExit——属工单 07 生命周期契约的后续项，行为与重构前一致。

## 7. 工单去向

- 01：已结单（见 §2）。02：裁定为「应用侧 instanceId 定实例 + fork 侧 contentKey
  同步」双侧配合，已落地。03/04/05/06/09：已随本次实施收口（结构见 §3）。
  07：历史记录时机保留现状，余项归后续。08：分期收敛为单批实施 + 本文档验收清单。
- 地图 `.scratch/navigation-refactor/map.md` 的 Decisions 已回填索引。
