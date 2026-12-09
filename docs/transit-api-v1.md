# allbus-transit-api v1 — AllBus 参考后端 API 规范

> AllBus 自研参考后端（第一方拥有的 HTTP+JSON API）。领域语义直出：字段即领域模型的 JSON 形态，参考插件（`:plugins:reference`）近乎直通映射。
> 本规范是 `:tools:mockserver` 与 `:fixtures` 数据集的合同基准；合同测试确保服务器实际输出能被 `ProtocolCodec` 解析为领域模型。

## 1. 总则

- Base URL：`http://<host>:<port>`，全部路径前缀 `/v1`。
- 数据格式：UTF-8 JSON；无鉴权（局域网/教学用途，未来可加 token）。
- 编码约定：
  - 所有 id 为**字符串**（不透明，客户端不得假设格式）。
  - 时间一律 **ISO-8601**（含时区偏移，如 `2026-11-16T08:31:00+08:00`）。
  - 枚举为封闭小写集：`occupancy: empty|few|many|full`；`status: moving|at_stop|offline`。
  - 可选字段**缺省即无**，不使用 `null`。
  - 未知字段**必须被客户端忽略**（前向兼容；major 内只加可选字段，破坏性变更升 `/v2`）。
  - 数组携带语义顺序：`directions` 按线路方向顺序；`stops` 严格按行程顺序且 `seq == 数组下标`；`arrivals` 按到站先后。
- 错误模型 = HTTP 状态码（无信封）：

| HTTP | 客户端映射 | 语义 |
|---|---|---|
| 200 | Ok | 成功（空集合=「此刻暂无」） |
| 401 / 403 | `auth` | 凭据被拒（本 API 无鉴权，保留语义给插件映射上游） |
| 404 / 410 | `empty` | 资源不存在/已收班（终态空） |
| 429 | `network` + Retry-After | 限流，尊重 `Retry-After` 秒 |
| 5xx | `network` | 服务器故障，可重试 |
| 网络层失败（超时/断连） | `network` | 传输失败 |

## 2. 端点

### 2.1 线路目录/搜索

```
GET /v1/routes?query=12
```
- `query` 缺省=全量目录；存在=按名称/别名过滤。
- 响应 `200`：
```json
{ "routes": [
  { "id": "r-101", "name": "1路", "longName": "1路 火车站—人民广场" },
  { "id": "r-101b", "name": "1路区间", "longName": null }
]}
```
- `longName` 可缺省。空结果 → `{ "routes": [] }`。

### 2.2 线路详情（全部方向 + 有序站点）

```
GET /v1/routes/r-101
```
- **不变量**：一次响应包含线路的**全部方向**及各方向完整有序站点表（调用方不参与方向编排）。
- 响应 `200`：
```json
{ "route": { "id": "r-101", "name": "1路", "longName": "火车站—人民广场" },
  "directions": [
    { "id": "r-101.outbound", "name": "火车站 → 人民广场", "headsign": "人民广场",
      "firstBus": "06:00", "lastBus": "22:30", "fare": "2",
      "stops": [
        { "id": "s-001", "name": "火车站", "seq": 0, "lat": 31.2304, "lon": 121.4737 },
        { "id": "s-002", "name": "人民广场", "seq": 1 }
      ] },
    { "id": "r-101.inbound", "name": "人民广场 → 火车站",
      "stops": [ { "id": "s-002", "name": "人民广场", "seq": 0 } ] }
  ]}
```
- `firstBus`/`lastBus` 为本地时刻 `"HH:mm"`（跨日夜班的 lastBus 可为 `"00:30"`）；`fare` 字符串（票价文案，可含「2 元」）为旧字段，可缺省；结构化票价用可选 `fareInfo`（金额/币种/支付方式/换乘次数与时限/票种/介质），两者并存时 UI 优先 `fareInfo`；`lat/lon` 可缺省。
- 可选增强（缺省时 UI 隐藏）：`route.mode/routeType/color/textColor/agencyId/agencyName/sortOrder/description`；`direction.frequency`（`headwaySeconds/headwayMinSeconds/headwayMaxSeconds/isFrequencyBased`）；`stops[].parentStationId/platformCode/stopCode/locationType/wheelchairBoarding`。
- 未知线路 → `404`。

### 2.3 线路实时（某方向的车辆分布）

```
GET /v1/routes/r-101/realtime?direction=r-101.outbound
```
- 响应 `200`：
```json
{ "routeId": "r-101", "directionId": "r-101.outbound",
  "vehicles": [
    { "id": "v-2041", "label": "沪A·2041", "stopId": "s-001", "atStopSeq": 0,
      "status": "at_stop", "occupancy": "few" },
    { "id": "v-2042", "label": "沪A·2042", "atStopSeq": 2,
      "status": "moving", "occupancy": "many", "etaMinutes": 4 },
    { "id": "v-2043", "atStopSeq": 5, "status": "moving",
      "scheduledAt": "2026-11-16T08:35:00+08:00" }
  ]}
```
- `stopId` 可缺省（车在两站间）；`etaMinutes`（实时倒计时，整数分钟）与 `scheduledAt`（时刻表）至少其一；都无则两者都缺省（客户端显示「N 站外」）。
- 可选增强（缺省时 UI 隐藏）：`lat/lon/bearing/speedMps`、`congestion`、`occupancyPercent`、`licensePlate`、`wheelchairAccessible`、`carriages`；顶层 `modifications`（临时改道/替换站点）。
- 方向未知 → `404`；该方向当前无车 → `vehicles: []`（200）。

### 2.4 站点到站

```
GET /v1/stops/s-001/arrivals?routeId=r-101&limit=3
```
- `routeId` 可缺省=全部线路；`limit` 可缺省。
- 响应 `200`：
```json
{ "stop": { "id": "s-001", "name": "火车站", "lat": 31.2304, "lon": 121.4737 },
  "routes": [
    { "route": { "id": "r-101", "name": "1路" }, "directionId": "r-101.outbound",
      "arrivals": [
        { "id": "v-2041", "label": "沪A·2041", "etaMinutes": 0, "stopsAway": 0, "occupancy": "few" },
        { "id": "v-2042", "label": "沪A·2042", "etaMinutes": 4, "stopsAway": 2 },
        { "label": "末班车", "etaText": "末班车 22:30" }
      ] }
  ]}
```
- `etaMinutes=0` 即「即将进站」（对应领域 `Eta.AtStop`）；`etaText` 为厂商文案原样（如「末班车 22:30」）；`stopsAway` 可缺省。
- 可选增强（缺省时 UI 隐藏）：arrival 的 `uncertaintyMinutes/plate/wheelchairAccessible/occupancyPercent/congestion/carriages/platformCode/headsign/tripShortName/delaySeconds/frequency`；`stop` 的层级/站台/编号/无障碍字段（同 §2.5）；顶层 `modifications`。
- 未知站点 → `404`；无到站 → `arrivals: []`（200）。

### 2.5 站点搜索

```
GET /v1/stops?query=人民
```
```json
{ "stops": [ { "id": "s-002", "name": "人民广场", "lat": 31.2298, "lon": 121.4749 } ] }
```
- 可选增强：`parentStationId/locationType/platformCode/stopCode/description/url/ttsName/wheelchairBoarding/levelId/zoneId`；缺省即普通站点。

### 2.6 公告

```
GET /v1/notices?page=0
```
```json
{ "items": [
    { "id": "n-9", "title": "1路 调整走向公告", "body": "因道路施工……",
      "publishedAt": "2026-11-10T09:00:00+08:00", "isPinned": true }
  ],
  "hasMore": true }
```
- 页游标为整数页码；`hasMore=false` 表示末页。
- 可选增强字段（缺省时 UI 隐藏对应区块；旧后端只返回 `id/title/body/publishedAt/isPinned` 仍合法）：
  - `severity`: `info|warning|severe`
  - `cause`: `other|technical_problem|strike|demonstration|accident|holiday|weather|maintenance|construction|police_activity|medical_emergency`
  - `effect`: `no_service|reduced_service|significant_delays|detour|additional_service|modified_service|other|stop_moved|no_effect|accessibility_issue`
  - `url` / `imageUrl` / `imageAlt` / `ttsTitle` / `ttsBody`
  - `scope`: `{ "agencyIds": [], "routeIds": [], "routeTypes": [], "directionIds": [], "tripIds": [], "stopIds": [] }`；空对象/缺省 = 全局公告
  - `scopes`: 同形状对象数组（additive，2026-12-10 起；与单数 `scope` 双字段并存）。**多实体 OR 语义**（对齐 GTFS-RT informed_entity）：任一元素命中即整条公告相关，元素内部多维度 AND。与 `scope` 同时出现时 `scopes` 优先；全部元素为空对象或缺省 = 全局公告（作用域公告只进公告屏，不进线路/站点详情横幅）。
  - `activePeriods`: `[{ "start": "ISO-8601", "end": "ISO-8601" }]`
- 无法识别的枚举值回退 `unknown`，不得导致解码失败。
- `trip_modifications` 改道实体（additive）：无 `serviceAlertId` 的改道以 `trip:<trip_id>` 为稳定 `id`（标题/描述为空，不挂告警文案）。

### 2.7 新增能力（插件协议）

`station_detail`、`fare_quote` 两个增强 op 已在 `allbus.transit/1` 插件协议中定义（schema 见 [plugin-authoring.md](plugin-authoring.md) §4）；本 HTTP 参考服务器暂未提供对应端点。客户端一律按能力开关 + 字段缺省降级：未声明能力或不返回字段时不展示对应区块。

## 3. 测试钩子（仅 mockserver 提供）

- 端点级故障注入：`?fault=latency`（延迟 3s）/ `?fault=error`（5xx）/ `?fault=empty`（410）/ `?fault=rate_limit`（429 + Retry-After: 30）。
- 全局旋钮：`POST /__control`，body `{"fault": "latency|error|empty|none", "rate": 0..1}`；`GET /__control` 查询当前状态。
- 服务器可 `--host 0.0.0.0` 供局域网设备直连。

## 4. 版本

- major 内只加可选字段；破坏性变更 = 新前缀 `/v2` 并同步更新本规范与 `ProtocolCodec`。
- 修改本规范必须同步：`:fixtures` 数据集、`ProtocolCodec` schema、`:tools:mockserver`、`:plugins:reference`、合同测试。
