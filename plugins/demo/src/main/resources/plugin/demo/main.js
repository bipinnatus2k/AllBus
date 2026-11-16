// 离线演示插件:纯罐头数据,零网络(默认激活后端,供无服务器环境演示与 UI 测试)。
// 数据集与 :fixtures example-city 一致的子集。
/* global allbus */

const DEMO_ROUTES = [
  { id: "r-101", name: "1路", longName: "1路 火车站—科技园" },
  { id: "r-103", name: "5路夜班", longName: "5路夜班 火车站—人民广场" }
];

const DEMO_DETAILS = {
  "r-101": {
    route: { id: "r-101", name: "1路", longName: "1路 火车站—科技园" },
    directions: [
      {
        id: "r-101.outbound", name: "火车站 → 科技园", headsign: "科技园",
        firstBus: "06:00", lastBus: "22:30", fare: "2 元",
        stops: [
          { id: "s-001", name: "火车站", seq: 0, lat: 31.2304, lon: 121.4737 },
          { id: "s-002", name: "人民政府", seq: 1 },
          { id: "s-003", name: "中山路口", seq: 2 },
          { id: "s-004", name: "人民广场", seq: 3 },
          { id: "s-005", name: "第一医院", seq: 4 },
          { id: "s-006", name: "科技园", seq: 5 }
        ]
      },
      {
        id: "r-101.inbound", name: "科技园 → 火车站", headsign: "火车站",
        firstBus: "06:00", lastBus: "22:30", fare: "2 元",
        stops: [
          { id: "s-006", name: "科技园", seq: 0 },
          { id: "s-005", name: "第一医院", seq: 1 },
          { id: "s-004", name: "人民广场", seq: 2 },
          { id: "s-003", name: "中山路口", seq: 3 },
          { id: "s-002", name: "人民政府", seq: 4 },
          { id: "s-001", name: "火车站", seq: 5 }
        ]
      }
    ]
  },
  "r-103": {
    route: { id: "r-103", name: "5路夜班", longName: "5路夜班 火车站—人民广场" },
    directions: [
      {
        id: "r-103.outbound", name: "火车站 → 人民广场", headsign: "人民广场",
        firstBus: "22:00", lastBus: "00:30", fare: "2 元",
        stops: [
          { id: "s-001", name: "火车站", seq: 0 },
          { id: "s-002", name: "人民政府", seq: 1 },
          { id: "s-003", name: "中山路口", seq: 2 },
          { id: "s-004", name: "人民广场", seq: 3 }
        ]
      }
    ]
  }
};

const DEMO_REALTIME = {
  "r-101@r-101.outbound": {
    routeId: "r-101", directionId: "r-101.outbound",
    vehicles: [
      { id: "v-2041", label: "江A·2041", stopId: "s-002", atStopSeq: 1, status: "at_stop", occupancy: "few", etaMinutes: 0 },
      { id: "v-2042", label: "江A·2042", atStopSeq: 3, status: "moving", occupancy: "many", etaMinutes: 4 },
      { id: "v-2043", label: "江A·2043", atStopSeq: 5, status: "moving" }
    ]
  },
  "r-101@r-101.inbound": {
    routeId: "r-101", directionId: "r-101.inbound",
    vehicles: [
      { id: "v-2051", label: "江A·2051", atStopSeq: 2, status: "moving", etaMinutes: 7 }
    ]
  }
};

const DEMO_ARRIVALS = {
  "s-001": {
    stop: { id: "s-001", name: "火车站" },
    routes: [
      {
        route: { id: "r-101", name: "1路" }, directionId: "r-101.outbound",
        arrivals: [
          { id: "v-2041", label: "江A·2041", etaMinutes: 0, stopsAway: 0, occupancy: "few" },
          { id: "v-2042", label: "江A·2042", etaMinutes: 4, stopsAway: 3, occupancy: "many" },
          { label: "末班车", etaText: "末班车 22:30" }
        ]
      },
      {
        route: { id: "r-103", name: "5路夜班" }, directionId: "r-103.outbound",
        arrivals: [
          { id: "v-9011", label: "江B·9011", scheduledAt: "2026-11-16T22:41:00+08:00", stopsAway: 2 }
        ]
      }
    ]
  },
  "s-002": {
    stop: { id: "s-002", name: "人民政府" },
    routes: [
      {
        route: { id: "r-101", name: "1路" }, directionId: "r-101.outbound",
        arrivals: [
          { id: "v-2042", label: "江A·2042", etaMinutes: 0, stopsAway: 2, occupancy: "many" }
        ]
      }
    ]
  }
};

const DEMO_STOPS = [
  { id: "s-001", name: "火车站" },
  { id: "s-002", name: "人民政府" },
  { id: "s-003", name: "中山路口" },
  { id: "s-004", name: "人民广场" },
  { id: "s-005", name: "第一医院" },
  { id: "s-006", name: "科技园" }
];

const DEMO_NOTICES = [
  { id: "n-9", title: "演示城 1路 调整走向公告", body: "这是离线演示插件的罐头公告数据。", isPinned: true },
  { id: "n-8", title: "扫码乘车全面上线", body: "演示数据第二条。", isPinned: false }
];

function filterByName(list, query, keys) {
  if (!query) return list;
  const q = query.toLowerCase();
  return list.filter(item => keys.some(k => (item[k] || "").toLowerCase().includes(q)));
}

allbus.plugin({
  manifest: {
    id: "io.allbus.demo",
    name: "离线演示城",
    version: "1.0.0",
    protocol: "allbus.transit/1",
    capabilities: ["route_catalog", "route_detail", "stop_arrivals", "route_realtime", "stop_search", "notices"],
    pollHintSeconds: { stop_arrivals: 12 },
    net: [],
    settings: [],
    entry: "main.js",
    minHostApi: 1
  },
  ops: {
    route_catalog: async (p) => ({ routes: filterByName(DEMO_ROUTES, p.q.query, ["name", "longName"]) }),

    route_detail: async (p) => DEMO_DETAILS[p.q.routeId] || (() => { throw { code: "empty", message: "no such route" }; })(),

    route_realtime: async (p) => {
      const key = p.q.routeId + "@" + p.q.directionId;
      const hit = DEMO_REALTIME[key];
      if (!hit) throw { code: "empty", message: "no realtime for direction" };
      return hit;
    },

    stop_arrivals: async (p) => {
      const hit = DEMO_ARRIVALS[p.q.stopId];
      if (!hit) throw { code: "empty", message: "no such stop" };
      if (!p.q.routeId) return hit;
      const routes = hit.routes.filter(x => x.route.id === p.q.routeId);
      return { stop: hit.stop, routes: routes };
    },

    stop_search: async (p) => ({ stops: filterByName(DEMO_STOPS, p.q.query, ["name"]) }),

    notices: async (p) => {
      const page = p.q.cursor || 0;
      if (page > 0) return { items: [], hasMore: false };
      return { items: DEMO_NOTICES.map(n => ({ id: n.id, title: n.title, body: n.body, publishedAt: null, isPinned: n.isPinned })), hasMore: false };
    }
  }
});
