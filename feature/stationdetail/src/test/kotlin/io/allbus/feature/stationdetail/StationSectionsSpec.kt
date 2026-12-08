package io.allbus.feature.stationdetail

import io.allbus.core.model.Pathway
import io.allbus.core.model.PathwayMode
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StationLevel
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 站内区块映射(纯函数):无层级数据的扁平站点不产生任何可见区块;
 * 平台去重、路径端点名称解析、楼层排序。
 */
class StationSectionsSpec {

    private fun platform(id: String, name: String, code: String?) = StopSummary(
        id = StopId(id),
        name = name,
        parentStationId = StopId("S0"),
        platformCode = code,
    )

    private val station = StopSummary(
        id = StopId("S0"),
        name = "枢纽中心",
        locationType = StopLocationType.STATION,
        stopCode = "0001",
        wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
    )

    @Test
    fun `无层级站点_区块为空`() {
        val flat = StopSummary(id = StopId("S1"), name = "东广场")
        val sections = stationSections(StationInfo(station = flat))
        assertTrue(sections.isEmpty)
        assertTrue(stationSections(null).isEmpty)
    }

    @Test
    fun `完整层级_各区块非空_平台去重`() {
        val sections = stationSections(
            StationInfo(
                station = station,
                platforms = listOf(
                    platform("S1", "东广场", "A"),
                    platform("S1", "东广场", "A"),
                    platform("S2", "市政府", "B"),
                ),
                entrances = listOf(
                    StopSummary(StopId("E1"), "北出入口", locationType = StopLocationType.ENTRANCE),
                ),
                pathways = listOf(
                    Pathway(
                        id = "P1",
                        fromStopId = StopId("S1"),
                        toStopId = StopId("S2"),
                        mode = PathwayMode.WALKWAY,
                        traversalTimeSeconds = 90,
                    ),
                    Pathway(
                        id = "P2",
                        fromStopId = StopId("S0"),
                        toStopId = StopId("E1"),
                        mode = PathwayMode.ELEVATOR,
                    ),
                ),
                levels = listOf(
                    StationLevel(id = "L1", index = -1.0, name = "地下一层"),
                    StationLevel(id = "L0", index = 0.0, name = "地面层"),
                ),
            ),
        )
        assertEquals(2, sections.platforms.size)
        assertEquals(listOf("A", "B"), sections.platforms.map { it.stop.platformCode })
        assertEquals(1, sections.entrances.size)
        assertEquals(listOf("L1", "L0"), sections.levels.map { it.id })
        assertEquals(2, sections.pathways.size)
        assertEquals("东广场", sections.pathways[0].fromName)
        assertEquals("市政府", sections.pathways[0].toName)
        assertEquals("枢纽中心", sections.pathways[1].fromName)
        assertEquals("北出入口", sections.pathways[1].toName)
        assertEquals(2, sections.header!!.platformCount)
        assertEquals("0001", sections.header!!.station.stopCode)
    }

    @Test
    fun `路径端点未知_回退原始id`() {
        val sections = stationSections(
            StationInfo(
                station = station,
                pathways = listOf(
                    Pathway(id = "P1", fromStopId = StopId("S0"), toStopId = StopId("N9")),
                ),
            ),
        )
        assertEquals("枢纽中心", sections.pathways.single().fromName)
        assertEquals("N9", sections.pathways.single().toName)
        assertFalse(sections.isEmpty)
    }

    @Test
    fun `仅站牌号也能形成头部`() {
        val sections = stationSections(
            StationInfo(station = StopSummary(StopId("S1"), "东广场", stopCode = "1001")),
        )
        assertEquals("1001", sections.header!!.station.stopCode)
        assertTrue(sections.platforms.isEmpty())
    }

    @Test
    fun `扁平站点的描述_不产生头部`() {
        val sections = stationSections(
            StationInfo(
                station = StopSummary(
                    StopId("S1"),
                    "东广场",
                    description = "东侧广场",
                    url = "https://example.org/s1",
                ),
            ),
        )
        assertTrue("无层级/站牌/无障碍时不应新增可见区块", sections.isEmpty)
    }
}
