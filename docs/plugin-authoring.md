# AllBus 插件开发指南（allbus.transit/1）

> 一个 JS 插件 = 一个后端。插件运行在宿主 QuickJS 沙箱内，**不能**直接访问网络/文件/定时器；唯一 I/O 是宿主注入的 `host.*` 函数。本页即全部契约。
>
> **另一种后端：声明式 GTFS 包（`allbus.gtfs/1`）**——如果你的数据源是 GTFS 静态包 / GTFS-Realtime，不需要写任何 JS：一个只有 `plugin.json` 的 zip 即可（静态 URL、RT feed、鉴权、可选请求修饰钩子）。契约见 [gtfs-native.md](gtfs-native.md)。

## 1. 插件包结构

```
<backend-id>/
  plugin.json     # manifest
  main.js         # 代码（manifest.entry 指定）
```

SAF 安装包 = 把上述目录**内容**打成 zip（`plugin.json` 位于 zip 根），在设置页「安装插件(.zip)」选择；宿主校验 manifest/路径/入口后落盘到 `files/plugins/<id>/`。

### 1.1 声明式 GTFS 包（零 JS；内置真实示例）

GTFS/GTFS-RT 机构不需要写 JS：把下面这个文件打成 zip（或按内置方式放进 `assets/plugins/<ref>/plugin.json`）即可。仓库内置的 `plugins/gtfs-elk` 就是可运行的完整示例（波兰埃乌克 MZK Ełk，CC0 数据源）：

```json
{
  "id": "io.allbus.gtfs.elk",
  "name": "埃乌克公交（波兰）",
  "version": "1.0.0",
  "protocol": "allbus.gtfs/1",
  "static": { "url": "https://mkuran.pl/gtfs/elk.zip", "cacheHours": 12 },
  "feeds": [{ "url": "https://mkuran.pl/gtfs/elk.pb", "kind": "all" }],
  "attribution": "数据来源：MZK Ełk，由 mkuran.pl 发布（CC0 1.0）"
}
```

- `capabilities` / `pollHintSeconds` **不要写**：由宿主从 `feeds[].kind` 派生（写出现即 Parse）。
- `kind`: `vehicle_positions` → 线路实时；`alerts` → 公告；`trip_updates` → 到站预测增强；`all`/缺省 → 兼容合并 feed（推荐用于同时含 VP+TU+Alert 的 .pb）。
- 鉴权（可选）：`auth: {in: "header"|"query", name, setting}`，`setting` 必须指向本 manifest 的 `SECRET`；`static.auth` / `feeds[].auth` 可逐 URL 覆盖。
- 动态鉴权（登录换 token/HMAC）：加 `"entry": "auth.js"` 与 `allbus.gtfsAuth({ request })`，详见 [gtfs-native.md](gtfs-native.md) §10。
- 实测覆盖的常见形态：`calendar_dates.txt`-only 静态包、TripDescriptor 仅 `trip_id`、TripUpdate 仅 `stop_sequence`、无 `direction_id`/`headsign` 的公交 feed。

## 2. manifest（plugin.json）

```json
{
  "id": "io.allbus.reference",
  "name": "AllBus 参考后端",
  "version": "1.0.0",
  "protocol": "allbus.transit/1",
  "capabilities": ["route_catalog", "route_detail", "stop_arrivals", "route_realtime", "stop_search", "stop_nearby", "notices"],
  "pollHintSeconds": { "stop_arrivals": 10, "route_realtime": 15 },
  "net": ["http://localhost:8080/*", "http://10.0.2.2:8080/*"],
  "settings": [
    { "key": "endpoint", "title": "API 地址", "kind": "ENDPOINT", "required": true, "default": "http://localhost:8080" }
  ],
  "entry": "main.js",
  "minHostApi": 1
}
```

- `capabilities`：能力白名单，宿主只派发已声明能力，多余 op 不会被调用。
- 可选增强能力（声明后宿主才展示/派发；字段仍可缺省）：`arrival_details`、`notice_scopes`、`fare_info`、`fare_quote`、`station_detail`、`frequency_info`、`trip_modifications`。
  未声明时既有 UI 不显示对应区块；声明但某条数据缺字段时同样隐藏该区块。
- `net`：网络白名单（glob），`host.http` 强制执行——请求目标不匹配即拒绝；**空数组 = 禁止一切网络**（默认拒绝）。重定向不自动跟随，3xx 原样返回给插件处理。
- `settings`：用户可配置项。`kind: TEXT|ENDPOINT|TOGGLE|SECRET|PASSWORD`。
  - `SECRET`：宿主专用密钥，只经 `host.crypto.hmacSha256(名字, …)` 按名解析，**绝不进入插件 JS 堆**；
  - `PASSWORD`：登录类插件需要原值的凭据，会经 `p.config` 注入，但仍按密码掩码显示；二者都不明文落日志。
- `pollHintSeconds`：建议轮询间隔（宿主拥有全部定时，插件无定时器）。

## 3. 注册与调用约定

```js
allbus.plugin({
  manifest: require("./plugin.json"),   // 或内联对象
  ops: {
    stop_arrivals: async (p) => ({ /* data */ }),
    route_detail:  async (p) => ({ /* data */ }),
    // 每个 capability 一个同名 op；未声明的能力无需实现
  }
});
```

宿主调用：`p = { v, op, q: <查询对象>, config: { <SettingSpec key>: 值 } }`。
返回两种形态：
- 成功：`{ v: 1, ok: true, data: {...} }`（或直接返回 data 对象，宿主包装）；
- 失败：`{ v: 1, ok: false, error: { code, message, retryAfterMs? } }`；
- 抛异常 ≡ `{code:"parse"}`；返回非 JSON/超时 ≡ 归一信封。

**错误码封闭集**：`auth`（凭据被拒，不可重试）| `network`（可重试，可带 `retryAfterMs`）| `parse`（上游响应形状不可用，不可重试）| `empty`（「已收班」级终态空）| `unsupported` | `backend`（自定义码，可重试）。
区分两种「空」：**`ok:true` + 空数组 = 此刻暂无（继续轮询）**；`error.code="empty"` = 不会变化的空（UI 显示「已收班」）。

## 4. data schema（每 op）

| op | q | data |
|---|---|---|
| route_catalog | `{query?}` | `{routes:[{id*,name*,longName?,mode?,routeType?,color?,textColor?,agencyId?,agencyName?,sortOrder?,description?}]}` |
| route_detail | `{routeId*}` | `{route*:{id*,name*,longName?,mode?,routeType?,color?,textColor?,agencyId?,agencyName?,sortOrder?,description?}, directions*:[{id*,name*,headsign?,firstBus?,lastBus?,fare?,fareInfo?:{productName?,amount?,amountText?,currency?,description?,paymentMethod?:"on_board"\|"before_boarding"\|"unknown",transfers?,transferDurationMinutes?,riderCategory?,media?},frequency?:{headwaySeconds?,headwayMinSeconds?,headwayMaxSeconds?,isFrequencyBased?},stops*:[{id*,name*,seq*,lat?,lon?,parentStationId?,platformCode?,stopCode?,locationType?:"stop"\|"station"\|"entrance"\|"generic_node"\|"boarding_area",wheelchairBoarding?:"accessible"\|"not_accessible"\|"unknown"}]}], modifications?:[TripModification]}` |
| fare_quote | `{fromStopId*,toStopId*,routeId?,directionId?,riderCategoryId?,mediaId?,at?}` | `{amount?,amountText?,currency?,products?:[{id*,name?,amount?,amountText?,currency?,mediaId?,riderCategoryId?}],transferCount?,description?}` |
| station_detail | `{stopId*}` | `{station*:Stop, platforms?:[Stop], entrances?:[Stop], pathways?:[{id*,fromStopId*,toStopId*,mode?:"walkway"\|"stairs"\|"moving_sidewalk"\|"escalator"\|"elevator"\|"fare_gate"\|"exit_gate"\|"unknown",isBidirectional?,lengthMeters?,traversalTimeSeconds?,stairCount?,maxSlope?,minWidth?,signpostedAs?,reversedSignpostedAs?}], levels?:[{id*,index?,name?}]}` |
| route_realtime | `{routeId*,directionId*}` | `{routeId*,directionId*,vehicles*:[{id*,label?,stopId?,atStopSeq*,status*,occupancy?,etaMinutes?,scheduledAt?,lat?,lon?,bearing?,speedMps?,congestion?:"low"\|"moderate"\|"heavy"\|"severe",occupancyPercent?,licensePlate?,wheelchairAccessible?:"accessible"\|"not_accessible"\|"unknown",carriages?:[{label?,occupancyPercent?}]}], modifications?:[TripModification]}` |
| stop_arrivals | `{stopId*,routeId?,limit?}` | `{stop*:Stop, routes*:[{route*:{id*,name*},directionId?,arrivals*:[{id?,label?,etaMinutes?,scheduledAt?,etaText?,stopsAway?,occupancy?,uncertaintyMinutes?,plate?,wheelchairAccessible?,occupancyPercent?,congestion?,carriages?,platformCode?,headsign?,tripShortName?,delaySeconds?,frequency?}]}], modifications?:[TripModification]}` |
| stop_search | `{query*}` | `{stops*:[Stop]}` |
| stop_nearby | `{lat*,lon*,limit?}` | `{stops*:[Stop]}` |
| notices | `{cursor*,pageSize*}` | `{items*:[{id*,title*,body*,publishedAt?,isPinned?,severity?:"info"\|"warning"\|"severe",cause?,effect?,url?,imageUrl?,imageAlt?,ttsTitle?,ttsBody?,scope?:{agencyIds?,routeIds?,routeTypes?,directionIds?,tripIds?,stopIds?},activePeriods?:[{start?,end?}]}],hasMore*}` |
| city_directory | `{}`（**空**） | `{cities*:[{id*,name*,region?,lat?,lon?}]}` |

规则：id 全字符串；时间 ISO-8601（`scheduledAt`/`publishedAt` 带时区偏移；`firstBus`/`lastBus` 为本地时刻 `"HH:mm"`）；枚举封闭小写（`status: moving|at_stop|offline`；`occupancy: empty|few|many|full`；`congestion: low|moderate|heavy|severe`；`cause/effect` 见下表）；未知字段忽略、未知枚举值→null；`etaMinutes`（整数分钟）/`scheduledAt`（时刻表）至少其一（`etaText` 可作兜底文案）；数组语义有序（stops 按 seq=下标；arrivals 按到站先后；**stop_nearby 的 stops 按到 `{lat,lon}` 距离升序**，无坐标站点剔除，`limit` 缺省由插件自定）。

- `Stop = {id*,name*,lat?,lon?,parentStationId?,locationType?:"stop"|"station"|"entrance"|"generic_node"|"boarding_area",platformCode?,stopCode?,description?,url?,ttsName?,wheelchairBoarding?:"accessible"|"not_accessible"|"unknown",levelId?,zoneId?}`
- `TripModification = {id?,routeId?,directionId?,tripIds?,title?,description?,replacedStopIds?,replacementStops?:[{id*,name*,seq*,lat?,lon?,travelTimeToStopSeconds?}],startsAt?,endsAt?}`
- `cause`：`other|technical_problem|strike|demonstration|accident|holiday|weather|maintenance|construction|police_activity|medical_emergency`；`effect`：`no_service|reduced_service|significant_delays|detour|additional_service|modified_service|other|stop_moved|no_effect|accessibility_issue`；`severity`：`info|warning|severe`。

### 4.1 聚合型后端：城市目录（`city_directory`）

一个插件服务全国/全省多座城市时（站点与线路 id 只在某城市内唯一），必须声明并实现城市目录——否则用户无从知道该填什么城市 id。设计见 [multi-backend.md](multi-backend.md) §6。

**manifest**：

```json
{
  "capabilities": ["route_catalog", "...", "city_directory"],
  "city": { "param": "cityId" }
}
```

- `city.param` 是**选城市用的配置键**，必须同时出现在 `settings` 里（否则 manifest 解析失败）。
- 宿主据此把该配置项渲染成**城市选择器**（可搜索 + 「自动（跟随定位）」），不再让用户面对裸 id 输入框。

**op 契约**：

- `q` 必须是**空对象**——目录请求**不得依赖 `cityId`**（用户正因为不知道它才需要目录）。
- `cities[].lat`/`lon` 是该城市中心，**成对给出**才参与自动选城；缺省 = 只能手选（宿主标注"无坐标，无法自动选择"）。只给一个视为无坐标，不拿 0 兜底。
- 目录上限 5000 项，超过视为上游设计异常（宿主报 Parse）。
- `region` 用于同名城市消歧，展示为「太平 · 四川省」。

**关键约束：插件不得在模块级持有城市相关状态。** 宿主用**一个 QuickJS runtime 服务全部城市**——切换城市只是改变每次调用注入的 `config`。任何跨调用缓存都必须以 `config[city_param]` 为键，否则跨城市串数据。

```js
var ops = {
  city_directory: async function () {
    var r = await host.http.request({ url: BASE + "/cities", timeoutMs: 10000 });
    return {
      cities: JSON.parse(r.body).data.map(function (c) {
        return { id: String(c.id), name: c.name, region: c.province, lat: c.lat, lon: c.lng };
      }),
    };
  },
  route_catalog: async function (q, p) {
    var cityId = p.config.cityId;   // 每次调用现取，勿缓存到模块级
    // ...
  },
};
```

## 5. 宿主函数 `host.*`

```js
const r = await host.http.request({ url, method?, headers?, body?, timeoutMs? });
// → { status, headers, body }   4xx/5xx 不抛（检查 status 判定 auth/empty/5xx）
//   仅传输失败/取消/白名单违规抛异常
host.log.info("msg"); host.log.warn("..."); host.log.error("...");
const hex = await host.crypto.hmacSha256("appKey", "text");   // 密钥按名解析，宿主侧持有
const nowMs = host.now();
```

## 6. 三种后端形态的完整范例

### 6.1 全量快照型（一个 JSON 同时含线路结构与实时车辆）

```js
let cache = { t: 0, snap: null };
async function snapshot(p) {
  if (cache.snap && host.now() - cache.t < 5000) return cache.snap;   // 模块级 memoize，宿主允许
  const r = await host.http.request({ url: p.config.endpoint + "/route.json", timeoutMs: 8000 });
  cache = { t: host.now(), snap: JSON.parse(r.body) };
  return cache.snap;
}
allbus.plugin({ manifest: MANIFEST, ops: {
  route_detail: async (p) => { const s = await snapshot(p); return { route: s.route, directions: s.directions }; },
  route_realtime: async (p) => { const s = await snapshot(p);
    return { routeId: p.q.routeId, directionId: p.q.directionId,
             vehicles: s.realtime[p.q.directionId] ?? [] }; },
  // …
}});
```

### 6.2 定期到站型（静态站点 + 周期性拉取到站信息）

```js
allbus.plugin({ manifest: MANIFEST, ops: {
  stop_arrivals: async (p) => {
    const r = await host.http.request({ url: `${p.config.endpoint}/arrivals?stop=${p.q.stopId}`, timeoutMs: 8000 });
    if (r.status === 401) throw { code: "auth", message: "key rejected" };
    if (r.status === 429) throw { code: "network", message: "rate limited",
      retryAfterMs: Number(r.headers["retry-after"] ?? 30) * 1000 };
    const j = JSON.parse(r.body);
    return { stop: j.stop, routes: j.routes };
  }
  // 只声明 stop_arrivals：线路实时视图由宿主降级（隐藏角标），宿主推导不可反推
}});
```

### 6.3 登录 + token 自愈型

```js
let token = null;                        // 模块级会话状态；进程重启后重新登录即可
async function login(p) {
  const r = await host.http.request({ url: `${p.config.endpoint}/login`, method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ user: p.config.username, pass: p.config.password }) });   // 对应 kind=PASSWORD
  if (r.status !== 200) throw { code: "auth", message: "login failed " + r.status };
  token = JSON.parse(r.body).token;
}
async function get(p, url) {
  const once = async () => {
    if (!token) await login(p);
    return host.http.request({ url, headers: { authorization: "Bearer " + token }, timeoutMs: 8000 });
  };
  let r = await once();
  if (r.status === 401) { token = null; r = await once(); }   // 自愈一次：重登录重试一次
  if (r.status === 401) throw { code: "auth", message: "session rejected" };
  return r;
}
```

限制（如实告知）：验证码/OTP 登录不支持；WebSocket/SSE 推送等待 `minHostApi: 2` 的 `host.io`（当前可用 `host.http` 长轮询近似）；插件持久化（跨进程 token 缓存）等待 `host.kv`。

## 7. 方向数据的两种 upstream 形态

- **合并传输**（两个方向在一个响应里）：在 `route_detail` op 内直通拆包即可。
- **逐方向传输**（需先拿方向 A 数据才能查方向 B）：在插件内完成编排（先查方向目录，再并行拉各方向站点），合成一个 `directions` 数组返回——调用方永远看到「一次 routeDetail = 全部方向」。
- **上/下行被上游建模为两条独立线路**（「1路(上行)」「1路(下行)」各一个 id）：在插件内按名归并成一条线路双方向，`directions[].id` 映射上游 routeId。

## 8. 沙箱与失败语义

- 每插件独立 runtime、单线程执行；插件崩溃/超时/返回坏 JSON → 宿主归一为 `parse|network` 错误，App 不崩。
- 协程取消会传播进 `host.http.request`（长请求随屏幕离开而中断）。
- 宿主校验 data：缺必填 → `parse`（错误消息会指明插件 id 与 op）。

## 9. 版本

- `protocol: "allbus.transit/1"`：major 内只加可选字段（你的插件可安全新增可选字段）；破坏性变更是 `/2`。
- `minHostApi`：宿主函数集版本；声明了更高版本而宿主不支持时插件被拒载。
