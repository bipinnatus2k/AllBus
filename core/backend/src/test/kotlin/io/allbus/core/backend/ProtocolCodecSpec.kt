package io.allbus.core.backend

import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.TransitError
import io.allbus.core.model.VehicleStatus
import java.time.LocalTime
import kotlinx.serialization.json.JsonObject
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
}
