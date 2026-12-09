package io.allbus.core.gtfs.index

import io.allbus.core.gtfs.ingest.StationHierarchyFixtures
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.PathwayMode
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 站点层级查询面(docs/gtfs-native.md §7):车站/站台/出入口解析、平台分组、
 * 站内路径与楼层引用;未知站点为空。默认 mini 包(无层级)行为不变。
 */
class GtfsStaticIndexSpec {

    @Test
    fun `stationDetail_车站_站台_出入口_路径_楼层`() {
        val info = StationHierarchyFixtures.index().stationDetail(StopId("S0"))!!
        assertEquals("S0", info.station.id.raw)
        assertEquals(StopLocationType.STATION, info.station.locationType)

        // 平台 = 直属 location_type=0 子站(文件序),不包含上客点 S5
        assertEquals(listOf("S1", "S2", "S3", "S4"), info.platforms.map { it.id.raw })
        assertEquals("A", info.platforms.first().platformCode)
        assertTrue(info.platforms.all { it.parentStationId == StopId("S0") })

        assertEquals(listOf("E1"), info.entrances.map { it.id.raw })
        assertEquals(WheelchairAccessibility.ACCESSIBLE, info.entrances.single().wheelchairBoarding)

        assertEquals(listOf("P1", "P2", "P3"), info.pathways.map { it.id })
        assertEquals(PathwayMode.WALKWAY, info.pathways.first().mode)
        assertEquals(30, info.pathways.first().traversalTimeSeconds)
        assertTrue(info.pathways.first().isBidirectional)
        assertEquals(PathwayMode.ELEVATOR, info.pathways[1].mode)
        assertEquals(PathwayMode.STAIRS, info.pathways[2].mode)

        assertEquals(listOf("L0", "L1", "L2"), info.levels.map { it.id })
        assertEquals(-1.0, info.levels[1].index!!, 0.0)
        assertEquals("地下一层", info.levels[1].name)
    }

    @Test
    fun `stationDetail_站台_解析到父车站`() {
        val info = StationHierarchyFixtures.index().stationDetail(StopId("S2"))!!
        assertEquals("S0", info.station.id.raw)
        assertEquals(4, info.platforms.size)
        assertTrue(info.entrances.isNotEmpty())
        assertTrue(info.pathways.isNotEmpty())
    }

    @Test
    fun `stationDetail_出入口与上客点_向上解析到车站`() {
        val index = StationHierarchyFixtures.index()
        assertEquals("S0", index.stationDetail(StopId("E1"))!!.station.id.raw)
        // 上客点 S5 的父站是站台 S1,继续上溯到车站 S0
        assertEquals("S0", index.stationDetail(StopId("S5"))!!.station.id.raw)
    }

    @Test
    fun `stationDetail_未知站点_Empty`() {
        assertNull(StationHierarchyFixtures.index().stationDetail(StopId("NOPE")))
        assertNull(StationHierarchyFixtures.index(parentStation = false).stationDetail(StopId("NOPE")))
    }

    @Test
    fun `stationDetail_无层级站点_返回自身且无附加区块`() {
        val info = StationHierarchyFixtures.index(parentStation = false).stationDetail(StopId("S1"))!!
        assertEquals("S1", info.station.id.raw)
        assertTrue(info.platforms.isEmpty())
        assertTrue(info.entrances.isEmpty())
        assertTrue(info.pathways.isEmpty())
        assertTrue(info.levels.isEmpty())
    }

    @Test
    fun `stops_车站优先返回_携带层级字段`() {
        val index = StationHierarchyFixtures.index()
        val hits = index.stops("枢纽")
        assertEquals(1, hits.size)
        val station = hits.single()
        assertEquals(StopLocationType.STATION, station.locationType)
        assertEquals("S0", station.id.raw)

        // 普通站台搜索仍能命中,并携带 stop_code/platform_code
        val platform = index.stops("1002").single()
        assertEquals("S2", platform.id.raw)
        assertEquals("B", platform.platformCode)
        assertEquals("1002", platform.stopCode)
    }

    @Test
    fun `nearby_逐站返回并扩展层级字段`() {
        val index = StationHierarchyFixtures.index()
        val near = index.nearby(GeoPoint(31.21, 121.41), 3)
        assertNotNull(near.first { it.id.raw == "S1" }.platformCode)
        assertTrue(near.all { it.position != null })
        // 车站也是独立坐标站点(S0 携带坐标)
        assertEquals(9, index.nearby(GeoPoint(31.20, 121.40), null).size)
    }

    /** §19 P3:route_type/agency 解析进索引,公告 route_type/agency 实体可命中(此前恒 null)。 */
    @Test
    fun `routes与routeDetail携带routeType与agency`() {
        val index = io.allbus.core.gtfs.ingest.GtfsIngestor().ingest(
            io.allbus.core.gtfs.ingest.SnapshotZip.mini(),
        ).getOrNull()!!
        val r1 = index.routes(null).single { it.id.raw == "R1" }
        assertEquals(3, r1.routeTypeCode)
        assertEquals(io.allbus.core.model.RouteMode.BUS, r1.mode)
        assertEquals("DAX", r1.agencyId)
        assertEquals("示例公交", r1.agencyName)
        val r2 = index.routes(null).single { it.id.raw == "R2" }
        assertEquals(0, r2.routeTypeCode)
        assertEquals(io.allbus.core.model.RouteMode.TRAM, r2.mode)

        val detail = index.routeDetail(io.allbus.core.model.RouteId("R1"))!!
        assertEquals(3, detail.route.routeTypeCode)
        assertEquals("示例公交", detail.route.agencyName)
    }

    /** GTFS 扩展 route_type:11=Trolleybus、12=Monorail(审查修复:12 原误并入 TROLLEYBUS)。 */
    @Test
    fun `routeModeOfCode_扩展route_type映射`() {
        assertEquals(io.allbus.core.model.RouteMode.TROLLEYBUS, routeModeOfCode(11))
        assertEquals(io.allbus.core.model.RouteMode.MONORAIL, routeModeOfCode(12))
        assertNull(routeModeOfCode(13)) // 未知扩展值 → null(保留 routeTypeCode)
    }

    /** 多机构 feed:routes.agency_id 逐线路解析机构名;未知 agency_id 回退首行名称。 */
    @Test
    fun `agency多机构_按线路agency_id解析名称`() {
        val index = io.allbus.core.gtfs.ingest.GtfsIngestor().ingest(
            io.allbus.core.gtfs.ingest.SnapshotZip.mini(
                overrides = mapOf(
                    "agency.txt" to """
                        agency_id,agency_name,agency_timezone,agency_url
                        DAX,东岸公交,Asia/Shanghai,https://example.org
                        WST,西港公交,Asia/Shanghai,https://example.org/wst
                    """.trimIndent() + "\n",
                    "routes.txt" to """
                        route_id,agency_id,route_short_name,route_long_name,route_type
                        R1,DAX,1,示例快线,3
                        R2,WST,2,示例电车,0
                    """.trimIndent() + "\n",
                ),
            ),
        ).getOrNull()!!
        val byId = index.routes(null).associateBy { it.id.raw }
        assertEquals("东岸公交", byId.getValue("R1").agencyName)
        assertEquals("西港公交", byId.getValue("R2").agencyName)
    }

    /**
     * §19 P1:频率班次 end_time 约束**首站发车实例**(start + k·headway < end),
     * 本站时刻 = 首站发车 + 站内偏移。首站窗口 10:00–10:30、headway 10 分钟、
     * S3 站内偏移 20 分钟(T5 模板 09:30→09:40 到 S1… 简化为直接以 stop_times 偏移为准):
     * 10:20/10:30 出发的两班在 S3 为 10:40/10:50,均晚于首站窗口 → 必须仍能出现(此前被错判为越窗)。
     */
    @Test
    fun `频率班次_end_time约束首站发车_下游站叠加偏移`() = kotlinx.coroutines.test.runTest {
        val index = io.allbus.core.gtfs.ingest.GtfsIngestor().ingest(
            io.allbus.core.gtfs.ingest.SnapshotZip.mini(
                overrides = mapOf(
                    "stop_times.txt" to """
                        trip_id,arrival_time,departure_time,stop_id,stop_sequence
                        T5,09:30:00,09:30:00,S1,0
                        T5,09:50:00,09:50:00,S3,1
                    """.trimIndent() + "\n",
                    "trips.txt" to """
                        trip_id,route_id,direction_id,trip_headsign,service_id
                        T5,R2,,火车站,WKDY
                    """.trimIndent() + "\n",
                ),
                extra = mapOf(
                    "frequencies.txt" to """
                        trip_id,start_time,end_time,headway_secs,exact_times
                        T5,10:00:00,10:25:00,900,0
                    """.trimIndent() + "\n",
                ),
            ),
        ).getOrNull()!!
        // 查询时刻 10:00+08 = 07-02 02:00Z;首站发车实例 10:00/10:15(<10:25),S3 到达 10:20/10:35
        val queryEngine = io.allbus.core.gtfs.query.GtfsQueryEngine(
            index,
            { _ -> null },
            object : java.time.Clock() {
                override fun getZone(): java.time.ZoneId = java.time.ZoneOffset.UTC
                override fun withZone(zone: java.time.ZoneId): java.time.Clock = this
                override fun instant(): java.time.Instant = java.time.Instant.parse("2026-07-02T02:00:00Z")
            },
        )
        val sa = queryEngine.stopArrivals(StopId("S3"), io.allbus.core.model.RouteId("R2"), limit = 5)
            .getOrNull()!!
        val times = sa.routes.single().arrivals.map { (it.eta as io.allbus.core.model.Eta.Scheduled).time }
        assertEquals(
            listOf(
                java.time.Instant.parse("2026-07-02T02:20:00Z"),
                java.time.Instant.parse("2026-07-02T02:35:00Z"),
            ),
            times,
        )
    }
}
