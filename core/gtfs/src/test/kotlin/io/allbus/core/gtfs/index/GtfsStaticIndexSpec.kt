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
}
