@file:Suppress("LargeClass") // 协议 codec 合同测试:各 op/可选字段分组平铺,拆文件会割裂同一合同

package io.allbus.core.backend

import io.allbus.core.model.Eta
import io.allbus.core.model.FarePaymentMethod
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
        assertTrue(rt.modifications.isEmpty()) // 旧后端/旧 fixture 缺省 → 空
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
    fun `routeRealtime_可选modifications映射`() {
        val data = buildJsonObject {
            put("routeId", "r-1")
            put("directionId", "d1")
            put("vehicles", buildJsonArray { })
            put(
                "modifications",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "m-1")
                            put("routeId", "r-1")
                            put("directionId", "d1")
                            put("tripIds", buildJsonArray { add(JsonPrimitive("t-1")) })
                            put("title", "临时改道")
                            put("description", "施工")
                            put("replacedStopIds", buildJsonArray { add(JsonPrimitive("s-1")) })
                            put(
                                "replacementStops",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("id", "s-2")
                                            put("name", "站2")
                                            put("seq", 0)
                                            put("travelTimeToStopSeconds", 120)
                                        },
                                    )
                                },
                            )
                            put("startsAt", "2026-07-01T08:00:00+08:00")
                        },
                    )
                },
            )
        }
        val m = codec.routeRealtime(envelope(data = data), pluginId).getOrNull()!!.modifications.single()
        assertEquals("m-1", m.id)
        assertEquals(RouteId("r-1"), m.routeId)
        assertEquals(listOf("t-1"), m.tripIds)
        assertEquals("临时改道", m.title)
        assertEquals("施工", m.description)
        assertEquals(listOf(StopId("s-1")), m.replacedStopIds)
        assertEquals(StopId("s-2"), m.replacementStops.single().stop.stopId)
        assertEquals(0, m.replacementStops.single().stop.seq)
        assertEquals(120, m.replacementStops.single().travelTimeToStopSeconds)
        assertTrue(m.startsAt != null)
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
            listOf(
                NoticeScope(
                    agencyIds = setOf("AG"),
                    routeIds = setOf(RouteId("r-1")),
                    routeTypes = setOf(3),
                    directionIds = setOf(io.allbus.core.model.DirectionId("0")),
                    tripIds = setOf("t-1"),
                    stopIds = setOf(StopId("s-1")),
                ),
            ),
            notice.scopes,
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
        assertTrue(notice.scopes.isEmpty()) // 旧 wire 无 scope 字段 = 全局公告(空列表)
        assertTrue(notice.activePeriods.isEmpty())
    }

    /** 审查修复:显式空 scope 对象(scope:{} / scopes:[{}])= 全局公告,解码期丢弃,不进线路/站点横幅。 */
    @Test
    fun `notices_空scope对象_归一为全局公告`() {
        val data = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "n-3")
                            put("title", "显式空 scope")
                            put("body", "b")
                            put("scope", buildJsonObject { })
                        },
                    )
                    add(
                        buildJsonObject {
                            put("id", "n-4")
                            put("title", "空元素混命中实体")
                            put("body", "b")
                            put(
                                "scopes",
                                buildJsonArray {
                                    add(buildJsonObject { })
                                    add(
                                        buildJsonObject {
                                            put("routeIds", buildJsonArray { add(JsonPrimitive("r-1")) })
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
        val items = codec.notices(envelope(data = data), pluginId, cursor = 0).getOrNull()!!.items
        assertTrue(items[0].scopes.isEmpty()) // scope:{} → 全局公告(走公告屏,不进横幅)
        // 空元素丢弃,只留命中实体;若空元素被当「不限定」会改变该公告为全局
        assertEquals(listOf(NoticeScope(routeIds = setOf(RouteId("r-1")))), items[1].scopes)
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

    @Test
    @Suppress("LongMethod") // 一份完整 station_detail JSON 的逐字段断言
    fun `stationDetail_车站层级_平台_出入口_路径_楼层`() {
        val data = buildJsonObject {
            put(
                "station",
                buildJsonObject {
                    put("id", "S0")
                    put("name", "枢纽中心")
                    put("lat", 31.20)
                    put("lon", 121.40)
                    put("locationType", "station")
                    put("stopCode", "0001")
                    put("wheelchairBoarding", "accessible")
                    put("levelId", "L0")
                    put("zoneId", "zone-a")
                },
            )
            put(
                "platforms",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "S1")
                            put("name", "东广场")
                            put("parentStationId", "S0")
                            put("platformCode", "A")
                            put("stopCode", "1001")
                            put("wheelchairBoarding", "accessible")
                            put("levelId", "L1")
                        },
                    )
                    add(
                        buildJsonObject {
                            put("id", "S2")
                            put("name", "市政府")
                            put("parentStationId", "S0")
                            put("platformCode", "B")
                            put("wheelchairBoarding", "not_accessible")
                        },
                    )
                },
            )
            put(
                "entrances",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "E1")
                            put("name", "北出入口")
                            put("parentStationId", "S0")
                            put("locationType", "entrance")
                            put("wheelchairBoarding", "accessible")
                        },
                    )
                },
            )
            put(
                "pathways",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "P1")
                            put("fromStopId", "S1")
                            put("toStopId", "S3")
                            put("mode", "elevator")
                            put("isBidirectional", true)
                            put("traversalTimeSeconds", 45)
                            put("lengthMeters", 30.5)
                            put("stairCount", 0)
                            put("maxSlope", 0.08)
                            put("minWidth", 1.2)
                            put("signpostedAs", "3号站台")
                            put("reversedSignpostedAs", "1号站台")
                        },
                    )
                },
            )
            put(
                "levels",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "L1")
                            put("index", -1.0)
                            put("name", "地下一层")
                        },
                    )
                },
            )
        }

        val info = codec.stationDetail(envelope(data = data), pluginId).getOrNull()!!
        assertEquals(io.allbus.core.model.StopLocationType.STATION, info.station.locationType)
        assertEquals("0001", info.station.stopCode)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, info.station.wheelchairBoarding)
        assertEquals("L0", info.station.levelId)
        assertEquals(2, info.platforms.size)
        assertEquals("A", info.platforms[0].platformCode)
        assertEquals("1001", info.platforms[0].stopCode)
        assertEquals(io.allbus.core.model.StopId("S0"), info.platforms[0].parentStationId)
        assertEquals("E1", info.entrances.single().id.raw)
        assertEquals(io.allbus.core.model.PathwayMode.ELEVATOR, info.pathways.single().mode)
        assertTrue(info.pathways.single().isBidirectional)
        assertEquals(45, info.pathways.single().traversalTimeSeconds)
        assertEquals("3号站台", info.pathways.single().signpostedAs)
        assertEquals("L1", info.levels.single().id)
        assertEquals("地下一层", info.levels.single().name)
    }

    @Test
    fun `stopSearch_可选字段解码`() {
        val data = buildJsonObject {
            put(
                "stops",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("id", "S1")
                            put("name", "东广场")
                            put("lat", 31.21)
                            put("lon", 121.41)
                            put("parentStationId", "S0")
                            put("locationType", "stop")
                            put("platformCode", "A")
                            put("stopCode", "1001")
                            put("description", "东侧广场")
                            put("url", "https://example.org/s1")
                            put("ttsName", "东广场")
                            put("wheelchairBoarding", "accessible")
                            put("levelId", "L1")
                            put("zoneId", "zone-a")
                        },
                    )
                },
            )
        }
        val stop = codec.stopSearch(envelope(data = data), pluginId).getOrNull()!!.single()
        assertEquals(io.allbus.core.model.StopId("S0"), stop.parentStationId)
        assertEquals("A", stop.platformCode)
        assertEquals("1001", stop.stopCode)
        assertEquals("东侧广场", stop.description)
        assertEquals("https://example.org/s1", stop.url)
        assertEquals("东广场", stop.ttsName)
        assertEquals("L1", stop.levelId)
        assertEquals("zone-a", stop.zoneId)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, stop.wheelchairBoarding)
    }

    @Test
    fun `routeDetail_stop_层级可选字段解码`() {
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
                                            put("id", "S1")
                                            put("name", "东广场")
                                            put("seq", 0)
                                            put("parentStationId", "S0")
                                            put("platformCode", "A")
                                            put("stopCode", "1001")
                                            put("locationType", "stop")
                                            put("wheelchairBoarding", "accessible")
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
        val stop = codec.routeDetail(envelope(data = data), pluginId).getOrNull()!!
            .directions.single().stops.single()
        assertEquals(io.allbus.core.model.StopId("S0"), stop.parentStationId)
        assertEquals("A", stop.platformCode)
        assertEquals("1001", stop.stopCode)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, stop.wheelchairBoarding)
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

    // ── 到站可信度增强可选字段(allbus.transit/1 自定义后端) ─────────────────────

    private fun arrivalsWith(arrival: kotlinx.serialization.json.JsonObject): JsonObject = buildJsonObject {
        put(
            "stop",
            buildJsonObject {
                put("id", "s-1")
                put("name", "火车站")
            },
        )
        put(
            "routes",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put(
                            "route",
                            buildJsonObject {
                                put("id", "r-1")
                                put("name", "1路")
                            },
                        )
                        put("directionId", "d1")
                        put("arrivals", buildJsonArray { add(arrival) })
                    },
                )
            },
        )
    }

    @Test
    fun `arrivals_可选增强字段全部映射`() {
        val data = arrivalsWith(
            buildJsonObject {
                put("id", "v-1")
                put("label", "K1")
                put("etaMinutes", 4)
                put("stopsAway", 2)
                put("occupancy", "few")
                put("uncertaintyMinutes", 1)
                put("plate", "沪A·12345")
                put("wheelchairAccessible", "accessible")
                put("occupancyPercent", 65)
                put("congestion", "moderate")
                put(
                    "carriages",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("label", "1")
                                put("occupancyPercent", 40)
                            },
                        )
                        add(
                            buildJsonObject {
                                put("label", "2")
                                put("occupancyPercent", 80)
                            },
                        )
                    },
                )
                put("platformCode", "P2")
                put("headsign", "科技园")
                put("tripShortName", "S1")
                put("delaySeconds", -120)
                put("frequency", buildJsonObject { put("headwaySeconds", 600) })
            },
        )
        val a = codec.stopArrivals(envelope(data = data), pluginId).getOrNull()!!
            .routes.single().arrivals.single()
        assertEquals("K1", a.vehicleLabel)
        assertEquals(1, a.uncertaintyMinutes)
        assertEquals("沪A·12345", a.vehiclePlate)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, a.wheelchairAccessible)
        assertEquals(65, a.occupancyPercent)
        assertEquals(io.allbus.core.model.Congestion.MODERATE, a.congestion)
        assertEquals(2, a.carriages.size)
        assertEquals(80, a.carriages[1].occupancyPercent)
        assertEquals("P2", a.platformCode)
        assertEquals("科技园", a.headsign)
        assertEquals("S1", a.tripShortName)
        assertEquals(-120, a.delaySeconds)
        assertEquals(600, a.frequency!!.headwaySeconds)
    }

    @Test
    fun `arrivals_增强字段缺省_全部null空集合`() {
        val data = arrivalsWith(buildJsonObject { put("etaMinutes", 3) })
        val a = codec.stopArrivals(envelope(data = data), pluginId).getOrNull()!!
            .routes.single().arrivals.single()
        assertNull(a.uncertaintyMinutes)
        assertNull(a.vehiclePlate)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.UNKNOWN, a.wheelchairAccessible)
        assertNull(a.occupancyPercent)
        assertNull(a.congestion)
        assertTrue(a.carriages.isEmpty())
        assertNull(a.platformCode)
        assertNull(a.headsign)
        assertNull(a.tripShortName)
        assertNull(a.delaySeconds)
        assertNull(a.frequency)
    }

    @Test
    fun `arrivals_未知枚举与越界值降级`() {
        val data = arrivalsWith(
            buildJsonObject {
                put("etaMinutes", 5)
                put("uncertaintyMinutes", -3)
                put("wheelchairAccessible", "maybe")
                put("occupancyPercent", 140)
                put("congestion", "gridlock")
                put("carriages", buildJsonArray { add(buildJsonObject { put("occupancyPercent", -10) }) })
            },
        )
        val a = codec.stopArrivals(envelope(data = data), pluginId).getOrNull()!!
            .routes.single().arrivals.single()
        assertEquals(0, a.uncertaintyMinutes) // 负数钳 0(不是 null:后端明确给了值)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.UNKNOWN, a.wheelchairAccessible)
        assertEquals(100, a.occupancyPercent) // coerceIn(0,100)
        assertNull(a.congestion) // 未知枚举 → null(隐藏)
        assertEquals(0, a.carriages.single().occupancyPercent)
    }

    @Test
    fun `vehicle_可选增强字段全部映射与缺省`() {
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
                            put("status", "moving")
                            put("stopId", "s-2")
                            put("lat", 31.22)
                            put("lon", 121.42)
                            put("bearing", 45.5)
                            put("speedMps", 5.5)
                            put("congestion", "heavy")
                            put("occupancyPercent", 72)
                            put("licensePlate", "沪B·98765")
                            put("wheelchairAccessible", "not_accessible")
                            put(
                                "carriages",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("label", "1")
                                            put("occupancyPercent", 30)
                                        },
                                    )
                                },
                            )
                        },
                    )
                    add(
                        buildJsonObject {
                            put("id", "v-2")
                            put("atStopSeq", 0)
                            put("status", "at_stop")
                        },
                    )
                },
            )
        }
        val vehicles = codec.routeRealtime(envelope(data = data), pluginId).getOrNull()!!.vehicles
        val v = vehicles[0]
        assertEquals("s-2", v.stopId?.raw)
        assertEquals(io.allbus.core.model.GeoPoint(31.22, 121.42), v.position)
        assertEquals(45.5f, v.bearing!!, 0.0001f)
        assertEquals(5.5f, v.speedMps!!, 0.0001f)
        assertEquals(io.allbus.core.model.Congestion.HEAVY, v.congestion)
        assertEquals(72, v.occupancyPercent)
        assertEquals("沪B·98765", v.licensePlate)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.NOT_ACCESSIBLE, v.wheelchairAccessible)
        assertEquals(1, v.carriages.size)
        val bare = vehicles[1]
        assertNull(bare.stopId)
        assertNull(bare.position)
        assertNull(bare.congestion)
        assertNull(bare.occupancyPercent)
        assertNull(bare.licensePlate)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.UNKNOWN, bare.wheelchairAccessible)
        assertTrue(bare.carriages.isEmpty())
    }

    // ── 票价 wire(基础模型已提供字段,这里钉解析与缺省) ──

    @Test
    fun `routeDetail_fareInfo_解析支付方式换乘与介质`() {
        val raw = envelope(
            data = buildJsonObject {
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
                                put("fare", "2.00 CNY")
                                put(
                                    "fareInfo",
                                    buildJsonObject {
                                        put("amount", 2.0)
                                        put("amountText", "2.00")
                                        put("currency", "CNY")
                                        put("paymentMethod", "on_board")
                                        put("transfers", 1)
                                        put("transferDurationMinutes", 90)
                                        put("riderCategory", "成人")
                                        put("media", "交通卡")
                                        put("description", "可免费换乘 1 次")
                                    },
                                )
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
            },
        )
        val dir = codec.routeDetail(raw, pluginId).getOrNull()!!.directions.single()
        val info = dir.fareInfo!!
        assertEquals(2.0, info.amount!!, 0.0001)
        assertEquals("CNY", info.currency)
        assertEquals(FarePaymentMethod.ON_BOARD, info.paymentMethod)
        assertEquals(1, info.transfers)
        assertEquals(90, info.transferDurationMinutes)
        assertEquals("成人", info.riderCategory)
        assertEquals("交通卡", info.media)
        assertEquals("2.00 CNY", dir.fare) // 旧字段并存
    }

    @Test
    fun `fareQuote_解析金额产品与换乘摘要`() {
        val raw = envelope(
            data = buildJsonObject {
                put("amount", 2.0)
                put("amountText", "2.00")
                put("currency", "CNY")
                put("transferCount", 1)
                put("description", "换乘 1 次 · 免费")
                put(
                    "products",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("id", "adult-single")
                                put("name", "成人单程票")
                                put("amount", 2.0)
                                put("amountText", "2.00")
                                put("currency", "CNY")
                                put("mediaId", "card")
                                put("riderCategoryId", "adult")
                            },
                        )
                    },
                )
            },
        )
        val quote = codec.fareQuote(raw, pluginId).getOrNull()!!
        assertEquals(2.0, quote.amount!!, 0.0001)
        assertEquals("CNY", quote.currency)
        assertEquals(1, quote.transferCount)
        assertEquals("换乘 1 次 · 免费", quote.description)
        val product = quote.products.single()
        assertEquals("adult-single", product.id)
        assertEquals("成人单程票", product.name)
        assertEquals("card", product.mediaId)
        assertEquals("adult", product.riderCategoryId)
    }

    @Test
    fun `fareQuote_可选字段全缺省_空报价不崩`() {
        val quote = codec.fareQuote(envelope(data = buildJsonObject { }), pluginId).getOrNull()!!
        assertNull(quote.amount)
        assertNull(quote.currency)
        assertTrue(quote.products.isEmpty())
        assertNull(quote.transferCount)
        assertNull(quote.description)
    }
}
