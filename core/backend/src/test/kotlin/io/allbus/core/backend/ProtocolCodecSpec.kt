package io.allbus.core.backend

import io.allbus.core.model.Eta
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Occupancy
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.VehicleStatus
import java.time.LocalTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("TooManyFunctions") // 测试类按夹具排列组织,函数数自然超限
class ProtocolCodecSpec {

    private val codec = ProtocolCodec()
    private val pluginId = "io.allbus.reference"

    private fun envelope(v: Int = 1, data: JsonObject, ok: Boolean = true): JsonObject =
        buildJsonObject {
            put("v", v)
            put("ok", ok)
            put("data", data)
        }

    private fun stop(id: String, seq: Int) = buildJsonObject {
        put("id", id)
        put("name", "站$seq")
        put("seq", seq)
    }

    private fun okDetail(): JsonObject = buildJsonObject {
        put(
            "route",
            buildJsonObject {
                put("id", "r-1")
                put("name", "1路")
            },
        )
        put(
            "directions",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("id", "d1")
                        put("name", "上行")
                        put(
                            "stops",
                            buildJsonArray {
                                add(stop("s-1", 0))
                                add(stop("s-2", 1))
                            },
                        )
                    },
                )
            },
        )
    }

    // ── fixtures → 领域 ────────────────────────────────────────────────────────

    @Test
    fun `routeCatalog_fixture_四条线路`() {
        val out = codec.routeCatalog(envelope(data = TestJson.fixture("route-catalog.json")), pluginId)
        val routes = out.getOrNull()!!
        assertEquals(4, routes.size)
        assertEquals("1路", routes[0].name)
        assertEquals("1路 火车站—科技园", routes[0].longName)
    }

    @Test
    fun `routeDetail_fixture_双方向_站点seq_时刻解析`() {
        val out = codec.routeDetail(envelope(data = TestJson.fixture("route-detail/r-101.json")), pluginId)
        val detail = out.getOrNull()!!
        assertEquals("r-101", detail.route.id.raw)
        assertEquals(2, detail.directions.size)
        val out0 = detail.directions[0]
        assertEquals(6, out0.stops.size)
        assertEquals(0, out0.stops[0].seq)
        assertEquals(5, out0.stops[5].seq)
        assertEquals(LocalTime.of(6, 0), out0.firstBus)
        assertEquals("2 元", out0.fare)
        assertEquals("火车站", out0.stops[0].name)
    }

    @Test
    fun `routeRealtime_fixture_枚举与eta映射`() {
        val out = codec.routeRealtime(envelope(data = TestJson.fixture("realtime/r-101@r-101.outbound.json")), pluginId)
        val rt = out.getOrNull()!!
        assertEquals("r-101.outbound", rt.directionId.raw)
        assertEquals(4, rt.vehicles.size)
        val v2041 = rt.vehicles[0]
        assertEquals(VehicleStatus.AT_STOP, v2041.status)
        assertEquals(Eta.AtStop, v2041.eta)
        assertEquals(Occupancy.FEW, v2041.occupancy)
        val v2042 = rt.vehicles[1]
        assertEquals(Eta.In(4), v2042.eta)
        assertEquals(Occupancy.MANY, v2042.occupancy)
        // 无 eta 字段 → BusOnRoute.eta = null(推导时落 Unknown)
        assertNull(rt.vehicles[2].eta)
        assertEquals(VehicleStatus.OFFLINE, rt.vehicles[3].status)
    }

    @Test
    fun `stopArrivals_fixture_三种eta形态与占满度`() {
        val out = codec.stopArrivals(envelope(data = TestJson.fixture("arrivals/s-001.json")), pluginId)
        val arrivals = out.getOrNull()!!
        assertEquals("火车站", arrivals.stop.name)
        assertEquals(3, arrivals.routes.size)

        val route101 = arrivals.routes[0]
        assertEquals(3, route101.arrivals.size)
        assertEquals(Eta.AtStop, route101.arrivals[0].eta)
        assertEquals(Eta.In(4), route101.arrivals[1].eta)
        assertEquals(Eta.Text("末班车 22:30"), route101.arrivals[2].eta)
        assertNull(route101.arrivals[2].vehicleId)

        val route103 = arrivals.routes[1]
        assertTrue(route103.arrivals[0].eta is Eta.Scheduled)
        assertEquals(2, route103.arrivals[0].stopsAway)
    }

    @Test
    fun `notices_fixture_分页游标与置顶`() {
        val out = codec.notices(envelope(data = TestJson.fixture("notices/page-0.json")), pluginId, cursor = 0)
        val page = out.getOrNull()!!
        assertEquals(3, page.items.size)
        assertEquals(1, page.nextCursor)
        assertTrue(page.items[0].pinned)
        assertTrue(page.items[0].publishedAt != null)

        val last = codec.notices(envelope(data = TestJson.fixture("notices/page-1.json")), pluginId, cursor = 1)
        assertNull(last.getOrNull()!!.nextCursor)
    }

    @Test
    fun `notices_可选富字段_分类作用域与时段`() {
        val data = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "n-1")
                            put("title", "1路绕行")
                            put("body", "因施工绕行")
                            put("publishedAt", "2026-11-10T09:00:00+08:00")
                            put("severity", "severe")
                            put("cause", "construction")
                            put("effect", "detour")
                            put("url", "https://example.org/alert")
                            put("imageUrl", "https://example.org/a.png")
                            put("imageAlt", "示意图")
                            put("ttsTitle", "语音标题")
                            put("ttsBody", "语音正文")
                            put(
                                "scope",
                                buildJsonObject {
                                    put("agencyIds", buildJsonArray { add(JsonPrimitive("AG")) })
                                    put("routeIds", buildJsonArray { add(JsonPrimitive("r-1")) })
                                    put("routeTypes", buildJsonArray { add(JsonPrimitive(3)) })
                                    put("directionIds", buildJsonArray { add(JsonPrimitive("0")) })
                                    put("tripIds", buildJsonArray { add(JsonPrimitive("t-1")) })
                                    put("stopIds", buildJsonArray { add(JsonPrimitive("s-1")) })
                                },
                            )
                            put(
                                "activePeriods",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("start", "2026-11-10T09:00:00+08:00")
                                            put("end", "2026-11-10T18:00:00+08:00")
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put("hasMore", false)
        }
        val notice = codec.notices(envelope(data = data), pluginId, cursor = 0).getOrNull()!!.items.single()
        assertEquals(NoticeSeverity.SEVERE, notice.severity)
        assertEquals(NoticeCause.CONSTRUCTION, notice.cause)
        assertEquals(NoticeEffect.DETOUR, notice.effect)
        assertEquals("https://example.org/alert", notice.url)
        assertEquals("https://example.org/a.png", notice.imageUrl)
        assertEquals("示意图", notice.imageAlt)
        assertEquals("语音标题", notice.ttsTitle)
        assertEquals("语音正文", notice.ttsBody)
        assertEquals(
            NoticeScope(
                agencyIds = setOf("AG"),
                routeIds = setOf(RouteId("r-1")),
                routeTypes = setOf(3),
                directionIds = setOf(io.allbus.core.model.DirectionId("0")),
                tripIds = setOf("t-1"),
                stopIds = setOf(StopId("s-1")),
            ),
            notice.scope,
        )
        assertEquals(1, notice.activePeriods.size)
        assertTrue(notice.activePeriods.single().start != null)
        assertTrue(notice.activePeriods.single().end != null)
    }

    @Test
    fun `notices_可选字段缺省_UNKNOWN与空集合`() {
        val data = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "n-2")
                            put("title", "全局公告")
                            put("body", "旧后端")
                        },
                    )
                },
            )
            put("hasMore", false)
        }
        val notice = codec.notices(envelope(data = data), pluginId, cursor = 0).getOrNull()!!.items.single()
        assertEquals(NoticeSeverity.UNKNOWN, notice.severity)
        assertEquals(NoticeCause.UNKNOWN, notice.cause)
        assertEquals(NoticeEffect.UNKNOWN, notice.effect)
        assertNull(notice.url)
        assertNull(notice.imageUrl)
        assertNull(notice.imageAlt)
        assertNull(notice.ttsTitle)
        assertNull(notice.ttsBody)
        assertEquals(NoticeScope(), notice.scope)
        assertTrue(notice.activePeriods.isEmpty())
    }

    @Test
    fun `notices_非法枚举_回退UNKNOWN而不是Parse`() {
        val data = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "n-3")
                            put("title", "未来枚举")
                            put("body", "b")
                            put("severity", "critical")
                            put("cause", "alien_invasion")
                            put("effect", "teleport")
                        },
                    )
                },
            )
            put("hasMore", false)
        }
        val notice = codec.notices(envelope(data = data), pluginId, cursor = 0).getOrNull()!!.items.single()
        assertEquals(NoticeSeverity.UNKNOWN, notice.severity)
        assertEquals(NoticeCause.UNKNOWN, notice.cause)
        assertEquals(NoticeEffect.UNKNOWN, notice.effect)
    }

    // ── 校验与容忍 ─────────────────────────────────────────────────────────────

    @Test
    fun `未知字段容忍_解码成功`() {
        val data = buildJsonObject {
            put(
                "route",
                buildJsonObject {
                    put("id", "r-1")
                    put("name", "1路")
                    put("vendorExtra", "x")
                },
            )
            put(
                "directions",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "d1")
                            put("name", "上行")
                            put("futureField", true)
                            put(
                                "stops",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("id", "s-1")
                                            put("name", "A")
                                            put("seq", 0)
                                            put("memo", "x")
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
        val detail = codec.routeDetail(envelope(data = data), pluginId).getOrNull()!!
        assertEquals("1路", detail.route.name)
        assertEquals(1, detail.directions.size)
    }

    @Test
    fun `缺必填字段_Parse_消息含插件与op`() {
        val data = buildJsonObject {
            put(
                "route",
                buildJsonObject {
                    put("id", "r-1")
                    put("name", "1路")
                },
            )
        }
        val err = codec.routeDetail(envelope(data = data), pluginId).errorOrNull()
        assertTrue(err is TransitError.Parse)
        assertTrue(err!!.message!!.contains(pluginId))
        assertTrue(err.message!!.contains("route_detail"))
    }

    @Test
    fun `缺routes数组_Parse而不是空目录`() {
        val err = codec.routeCatalog(envelope(data = buildJsonObject { }), pluginId).errorOrNull()
        assertTrue(err is TransitError.Parse)
    }

    @Test
    fun `缺vehicles数组_Parse`() {
        val data = buildJsonObject {
            put("routeId", "r-1")
            put("directionId", "d1")
        }
        val err = codec.routeRealtime(envelope(data = data), pluginId).errorOrNull()
        assertTrue(err is TransitError.Parse)
    }

    @Test
    fun `缺hasMore_Parse而不是默认末页`() {
        val data = buildJsonObject { put("items", buildJsonArray { }) }
        val err = codec.notices(envelope(data = data), pluginId, cursor = 0).errorOrNull()
        assertTrue(err is TransitError.Parse)
    }

    @Test
    fun `v 不匹配_Parse`() {
        val data = TestJson.fixture("route-catalog.json")
        val err = codec.routeCatalog(envelope(v = 2, data = data), pluginId).errorOrNull()
        assertTrue(err is TransitError.Parse)
        assertTrue(err!!.message!!.contains("协议版本不匹配"))
    }

    @Test
    fun `stops 的 seq 违例_Parse`() {
        val data = buildJsonObject {
            put(
                "route",
                buildJsonObject {
                    put("id", "r-1")
                    put("name", "1路")
                },
            )
            put(
                "directions",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "d1")
                            put("name", "上行")
                            put(
                                "stops",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("id", "s-1")
                                            put("name", "A")
                                            put("seq", 0)
                                        },
                                    )
                                    add(
                                        buildJsonObject {
                                            put("id", "s-2")
                                            put("name", "B")
                                            put("seq", 7)
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
        val err = codec.routeDetail(envelope(data = data), pluginId).errorOrNull()
        assertTrue(err is TransitError.Parse)
        assertTrue(err!!.message!!.contains("seq"))
    }

    @Test
    fun `未知枚举降级_status到OFFLINE_occupancy到null`() {
        val data = buildJsonObject {
            put("routeId", "r-1")
            put("directionId", "d1")
            put(
                "vehicles",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "v-1")
                            put("atStopSeq", 2)
                            put("status", "hovering")
                            put("occupancy", "packed")
                        },
                    )
                },
            )
        }
        val rt = codec.routeRealtime(envelope(data = data), pluginId).getOrNull()!!
        assertEquals(VehicleStatus.OFFLINE, rt.vehicles[0].status)
        assertNull(rt.vehicles[0].occupancy)
    }

    @Test
    fun `etaMinutes 负数视为无效`() {
        val data = buildJsonObject {
            put("routeId", "r-1")
            put("directionId", "d1")
            put(
                "vehicles",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "v-1")
                            put("atStopSeq", 1)
                            put("status", "moving")
                            put("etaMinutes", -3)
                        },
                    )
                },
            )
        }
        val rt = codec.routeRealtime(envelope(data = data), pluginId).getOrNull()!!
        assertNull(rt.vehicles[0].eta)
    }

    // ── 错误信封 ───────────────────────────────────────────────────────────────

    private fun errEnvelope(code: String, retryAfterMs: Long? = null): JsonObject = buildJsonObject {
        put("v", 1)
        put("ok", false)
        put(
            "error",
            buildJsonObject {
                put("code", code)
                put("message", "boom")
                if (retryAfterMs != null) put("retryAfterMs", retryAfterMs)
            },
        )
    }

    @Test
    fun `错误码映射`() {
        assertTrue(codec.routeCatalog(errEnvelope("auth"), pluginId).errorOrNull() is TransitError.Auth)
        val network = codec.routeCatalog(errEnvelope("network", 30_000), pluginId).errorOrNull()
        assertTrue(network is TransitError.Network && network.retryAfterMs == 30_000L)
        assertTrue(codec.routeCatalog(errEnvelope("parse"), pluginId).errorOrNull() is TransitError.Parse)
        assertEquals(TransitError.Empty, codec.routeCatalog(errEnvelope("empty"), pluginId).errorOrNull())
        val unsupported = codec.routeCatalog(errEnvelope("unsupported"), pluginId).errorOrNull()
        assertTrue(unsupported is TransitError.Unsupported)
        assertEquals(io.allbus.core.model.Capability.ROUTE_CATALOG, (unsupported as TransitError.Unsupported).capability)
        assertTrue(codec.routeCatalog(errEnvelope("backend"), pluginId).errorOrNull() is TransitError.Backend)
    }

    @Test
    fun `未知错误码归一为 Backend 可重试`() {
        val err = codec.routeCatalog(errEnvelope("weird-code"), pluginId).errorOrNull()
        assertTrue(err is TransitError.Backend)
        assertTrue(err!!.retryable)
        assertEquals("weird-code", (err as TransitError.Backend).code)
    }

    @Test
    fun `ok_false 缺 error_Parse`() {
        val raw = buildJsonObject {
            put("v", 1)
            put("ok", false)
        }
        assertTrue(codec.routeCatalog(raw, pluginId).errorOrNull() is TransitError.Parse)
    }
}
