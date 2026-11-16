// AllBus 参考后端插件:调用自研参考 API(docs/transit-api-v1.md),近直通映射。
// 宿主函数: host.http.request / host.log / host.now —— 无定时器,时间属于宿主。
/* global allbus, host */
allbus.plugin({
  manifest: {
    id: "io.allbus.reference",
    name: "AllBus 参考后端",
    version: "1.0.0",
    protocol: "allbus.transit/1",
    capabilities: ["route_catalog", "route_detail", "stop_arrivals", "route_realtime", "stop_search", "notices"],
    pollHintSeconds: { stop_arrivals: 10, route_realtime: 15 },
    net: ["http://localhost:8080/*", "http://10.0.2.2:8080/*"],
    settings: [
      { key: "endpoint", title: "API 地址", kind: "ENDPOINT", required: true, default: "http://localhost:8080" }
    ],
    entry: "main.js",
    minHostApi: 1
  },
  ops: {
    route_catalog: async (p) => {
      const q = p.q.query ? "?query=" + encodeURIComponent(p.q.query) : "";
      const r = await host.http.request({ url: p.config.endpoint + "/v1/routes" + q, timeoutMs: 8000 });
      if (r.status >= 500) throw { code: "network", message: "upstream " + r.status };
      if (r.status >= 400) throw { code: "parse", message: "upstream " + r.status };
      const j = JSON.parse(r.body);
      return { routes: (j.routes || []).map(x => ({ id: String(x.id), name: x.name, longName: x.longName ?? null })) };
    },

    route_detail: async (p) => {
      const r = await host.http.request({ url: p.config.endpoint + "/v1/routes/" + encodeURIComponent(p.q.routeId), timeoutMs: 8000 });
      if (r.status === 404 || r.status === 410) throw { code: "empty", message: "no such route" };
      if (r.status >= 500) throw { code: "network", message: "upstream " + r.status };
      const j = JSON.parse(r.body);
      return {
        route: { id: String(j.route.id), name: j.route.name, longName: j.route.longName ?? null },
        directions: (j.directions || []).map(d => ({
          id: String(d.id),
          name: d.name,
          headsign: d.headsign ?? null,
          firstBus: d.firstBus ?? null,
          lastBus: d.lastBus ?? null,
          fare: d.fare ?? null,
          stops: (d.stops || []).map(s => ({
            id: String(s.id), name: s.name, seq: s.seq,
            lat: s.lat ?? null, lon: s.lon ?? null
          }))
        }))
      };
    },

    route_realtime: async (p) => {
      const url = p.config.endpoint + "/v1/routes/" + encodeURIComponent(p.q.routeId)
        + "/realtime?direction=" + encodeURIComponent(p.q.directionId);
      const r = await host.http.request({ url: url, timeoutMs: 8000 });
      if (r.status === 404 || r.status === 410) throw { code: "empty", message: "no such direction" };
      if (r.status >= 500) throw { code: "network", message: "upstream " + r.status };
      const j = JSON.parse(r.body);
      return {
        routeId: String(j.routeId),
        directionId: String(j.directionId),
        vehicles: (j.vehicles || []).map(v => ({
          id: String(v.id),
          label: v.label ?? null,
          stopId: v.stopId ?? null,
          atStopSeq: v.atStopSeq,
          status: v.status,
          occupancy: v.occupancy ?? null,
          etaMinutes: v.etaMinutes ?? null,
          scheduledAt: v.scheduledAt ?? null
        }))
      };
    },

    stop_arrivals: async (p) => {
      const parts = [];
      if (p.q.routeId) parts.push("routeId=" + encodeURIComponent(p.q.routeId));
      if (p.q.limit) parts.push("limit=" + p.q.limit);
      const url = p.config.endpoint + "/v1/stops/" + encodeURIComponent(p.q.stopId) + "/arrivals"
        + (parts.length ? "?" + parts.join("&") : "");
      const r = await host.http.request({ url: url, timeoutMs: 8000 });
      if (r.status === 404 || r.status === 410) throw { code: "empty", message: "no such stop" };
      if (r.status === 429) throw { code: "network", message: "rate limited", retryAfterMs: 30 * 1000 };
      if (r.status >= 500) throw { code: "network", message: "upstream " + r.status };
      const j = JSON.parse(r.body);
      return {
        stop: { id: String(j.stop.id), name: j.stop.name, lat: j.stop.lat ?? null, lon: j.stop.lon ?? null },
        routes: (j.routes || []).map(x => ({
          route: { id: String(x.route.id), name: x.route.name },
          directionId: x.directionId ?? null,
          arrivals: (x.arrivals || []).map(a => ({
            id: a.id ? String(a.id) : null,
            label: a.label ?? null,
            etaMinutes: a.etaMinutes ?? null,
            scheduledAt: a.scheduledAt ?? null,
            etaText: a.etaText ?? null,
            stopsAway: a.stopsAway ?? null,
            occupancy: a.occupancy ?? null
          }))
        }))
      };
    },

    stop_search: async (p) => {
      const r = await host.http.request({
        url: p.config.endpoint + "/v1/stops?query=" + encodeURIComponent(p.q.query), timeoutMs: 8000
      });
      if (r.status >= 500) throw { code: "network", message: "upstream " + r.status };
      const j = JSON.parse(r.body);
      return { stops: (j.stops || []).map(s => ({ id: String(s.id), name: s.name, lat: s.lat ?? null, lon: s.lon ?? null })) };
    },

    notices: async (p) => {
      const r = await host.http.request({ url: p.config.endpoint + "/v1/notices?page=" + (p.q.cursor || 0), timeoutMs: 8000 });
      if (r.status >= 500) throw { code: "network", message: "upstream " + r.status };
      const j = JSON.parse(r.body);
      return {
        items: (j.items || []).map(n => ({
          id: String(n.id),
          title: n.title,
          body: n.body,
          publishedAt: n.publishedAt ?? null,
          isPinned: n.isPinned ?? false
        })),
        hasMore: j.hasMore === true
      };
    }
  }
});
