# 他机验证清单（manual E2E）

> 本机（禁嵌套虚拟化的 VM）只能跑 JVM 测试与构建；以下项必须在**真机或支持虚拟化的他机**上执行。
> 关联设计：[architecture.md](architecture.md) §11–§14、[transit-api-v1.md](transit-api-v1.md)、[plugin-authoring.md](plugin-authoring.md)。

## 0. 一次性准备

- 设备：Android 8.0（API 24）以上；API 33+ 才能验证通知权限弹窗。
- 主机：JDK 21、Android SDK 37、Gradle Wrapper（仓库自带）。
- 关闭「不保留活动」；把设备与主机接入同一 LAN（reference 后端需要）。
- 安装测试构建：`./gradlew :app:installDebug`。
- instrumented 测试：`./gradlew connectedDebugAndroidTest`（Compose 屏测试 / Room DAO / Glance 渲染）。

## 1. 离线 demo 后端（默认后端 `io.allbus.demo`）

不启动 mockserver，直接启动应用：

- [ ] Home 显示历史/收藏 Tab；「附近」为占位 EmptyState。
- [ ] Search 输入 `1`：约 200ms 防抖后出现结果；点击线路进入 RouteDetail。
- [ ] RouteDetail：顶栏为线路名；DirectionSwitcher 切换「去程/回程」后站点表立即换向，旧方向轮询停止（观察 Logcat 无旧方向请求）。
- [ ] 下拉/重试按钮触发刷新（Ready 时顶部短暂 LinearProgressIndicator）。
- [ ] StationDetail：到站卡片按 `Eta` 形态显示「N 分钟 / 即将进站 / 时刻表 / 原样文案 / N 站外」。
- [ ] Notices 分页滚动到第二页（`hasMore=false` 时停止）。
- [ ] Settings 列出 demo/reference/gtfs-elk 三个内置后端；demo 为默认 Active；能力/白名单展示正确。
- [ ] About 滚动显示开源库清单（aboutlibraries 生成的 `res/raw/aboutlibraries.json`）。

## 2. mockserver + reference 后端（合同与故障旋钮）

1. 主机运行：`./gradlew :tools:mockserver:run --args="--port 8080 --host 0.0.0.0"`。
2. 设备能访问主机 `http://<host-ip>:8080`；Settings → 激活 `io.allbus.reference`（插件内 baseUrl 指向该地址）。

端点冒烟（主机 curl）：

```bash
for p in "/v1/routes" "/v1/routes/r1" "/v1/routes/r1/realtime?direction=d0" \
         "/v1/stops/s1/arrivals?limit=5" "/v1/stops?query=中" "/v1/notices?page=0"; do
  curl -sS "http://127.0.0.1:8080$p" | head -c 200; echo
done
```

- [ ] 6 个端点均返回 200 与 `allbus.transit/1` 形状（见 transit-api-v1.md）。
- [ ] `?fault=empty` → `404/410` 语义：StopArrivals 进入「已收班」Empty 状态。
- [ ] `?fault=error` → `5xx`：Error 状态 +「数据可能已过期」横幅（若已有旧数据）。
- [ ] `?fault=latency` → 状态先 Loading/Ready(旧, refreshing)，超时前不闪白。
- [ ] `429 + Retry-After`：下一次请求按 retryAfterMs 推迟（观察服务器访问日志）。
- [ ] `POST /__control {"fault":"error","rate":1.0}` 全局旋钮生效；`{"fault":"none"}` 恢复。

## 3. 轮询状态机与刷新语义

- [ ] 可重试失败（Network）：指数退避（30s 起，×2，封顶 5min；Logcat 时间戳可见）。
- [ ] 不可重试失败（Auth/Parse/Unsupported）：发一次终态后**停止轮询**；点击重试/下拉只发一次请求。
- [ ] Ready 期下拉：先 `Ready(旧, refreshing=true)`，成功后新数据；失败保留旧数据。
- [ ] 切后台再回前台（冷流重新收集）：立即首拉，不等下一个间隔。
- [ ] 切换方向期间无并发堆积：快速来回切换，服务器日志中每个方向至多一个在途轮询。

## 4. 小组件

- [ ] 长按桌面 → 小组件 → 拖入 AllBus 小组件；未钉选时显示「暂无钉选站点」。
- [ ] StationDetail 顶栏「钉选到小组件」→ 小组件显示站名、线路与「N 秒/分钟前更新」；未添加组件时提示先添加。
- [ ] 小组件「刷新」按钮：立即触发（expedited）并更新相对时间。
- [ ] WorkManager 周期 15 分钟：等待/用 `adb shell cmd jobscheduler run -f io.allbus <jobId>` 强制触发。
- [ ] 点击小组件深链进入对应 StationDetail。
- [ ] 断网后：保留最后缓存并标注更新时间（不崩溃）。

## 5. 到站提醒与前台 Service

前置：API 33+ 首次开启提醒时授予 `POST_NOTIFICATIONS`。

- [ ] Settings/StationDetail 新建规则（站点 + 可选线路 + 提前 N 分钟）；
- [ ] 无车在窗：使用 WorkManager 粗轮询（平台最小 15 分钟），前台 Service 自行停止，无常驻通知。
- [ ] 某车 `eta ≤ 15 分钟`：启动 `ArrivalAlertService`（前台，`dataSync`，通知渠道 `arrival_alerts`），45s 细轮询。
- [ ] 车辆 `eta ≤ leadMinutes` 且未提醒过：收到「X路 预计 N 分钟到站·站点」通知；操作含「查看/停止提醒」。
- [ ] 同一车辆不重复通知（vehicleId 去重）；车辆到站/过窗后 re-arm。
- [ ] 重启设备/杀进程后：已提醒车辆不会重复通知（armed 状态持久化）。
- [ ] 通知「停止提醒」→ 规则停用，前台 Service 在无细窗口时停止（通知消失）。
- [ ] 锁屏/省电模式下仍能收到（厂商省电策略除外，需在系统设置放行）。

## 6. 后端插件安装与安全

- [ ] Settings 经 SAF 安装 `.zip` 插件包（plugin.json 在 zip 根）→ 列表出现并校验 manifest。
- [ ] 协议 major 不匹配 / `minHostApi` 过高 → Disabled 且显示原因，不崩溃。
- [ ] 插件 `host.http` 访问白名单外域名或空白名单 → 归一为 parse 错误（无真实请求发出）。
- [ ] `host.log` 前缀带插件 id；SECRET 只经 `host.crypto` 按名解析、不出现在 JS 堆；PASSWORD 登录值经 `p.config` 注入。

## 6.1 内置真实 GTFS 示例（埃乌克公交，`io.allbus.gtfs.elk`）

无需安装 zip；构建已内置 `assets/plugins/gtfs-elk/plugin.json`（纯声明式，零 JS）。

- [ ] Settings → 后端列表出现「埃乌克公交（波兰）」；启用后准备卡片依次出现下载百分比 → 解析 → `Ready(... 线路 · ... 站 · ...)`。
- [ ] 激活该后端；Home/Search 输入站名（波兰语，如 `Mrozy`）可搜到结果。
- [ ] RouteDetail：线路 1 等线性线路显示去/回程两个方向（feed 无 direction_id/headsign，由 pattern 走向推断），站点表 seq 连续。
- [ ] StationDetail：出现 `Eta.In` 实时分钟预测（GTFS-RT TripUpdate 仅给 stop_sequence 的形态）。
- [ ] RouteDetail 实时区：有车时显示车辆标签与「N 站外」；变体 pattern 无法投影的车被跳过属预期。
- [ ] Notices：feed 无 alerts → 空列表（不报错）。
- [ ] 飞行模式后重启应用：静态索引与上次 RT 快照保留，页面不崩溃；恢复网络后下一轮轮询自愈。
- [ ] Settings 卡片重启后重新命中快照（冷启动 <1s，不重复下载静态包）。

## 7. 验收产物

- [ ] `connectedDebugAndroidTest` 全绿：Search/RouteDetail/StationDetail Compose、Room DAO、Glance 渲染。
- [ ] Logcat 无未捕获异常；旋转屏幕/进程重建后状态可恢复（ViewModel/SavedState）。
- [ ] 记录设备型号、Android 版本、构建 commit 与上述每项结果。

## 已知限制（非缺陷）

- 小组件不做 30 秒级新鲜度（系统 15 分钟约束）；秒级实时在详情页与通知。
- FGS `dataSync` 在 Play 政策上受限；本项目为个人/学习用途，发布前需复核政策。
- 附近站点（定位）为后续项；`host.io`/`host.kv` 属 minHostApi 2；WASM 引擎/KMP 迁移不在本期。
- SECRET 目前明文 DataStore，Keystore 加密列为 hardening 后续项。