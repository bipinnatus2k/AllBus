package io.allbus.feature.search

import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.StopBadgeSpec
import io.allbus.core.designsystem.semantic.stopBadgeSpecs
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索结果行展示规则:车站类别词 + GTFS 站台码/站牌号/无障碍徽标(无值不出现)。 */
class SearchPresentationSpec {

    @Test
    fun `车站与普通站点类别词不同`() {
        assertEquals(
            DesignsystemR.string.search_kind_station,
            stopKindLabelRes(StopSummary(StopId("S0"), "枢纽中心", locationType = StopLocationType.STATION)),
        )
        assertEquals(
            DesignsystemR.string.search_kind_stop,
            stopKindLabelRes(StopSummary(StopId("S1"), "东广场")),
        )
    }

    @Test
    fun `站点徽标_站台码_站牌号_无障碍`() {
        val specs = stopBadgeSpecs(
            StopSummary(
                id = StopId("S1"),
                name = "东广场",
                platformCode = "A",
                stopCode = "1001",
                wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
            ),
        )
        assertEquals(
            listOf(
                StopBadgeSpec.Platform("A"),
                StopBadgeSpec.StopCode("1001"),
                StopBadgeSpec.Wheelchair(accessible = true),
            ),
            specs,
        )
    }

    @Test
    fun `无层级字段_无徽标`() {
        assertTrue(stopBadgeSpecs(StopSummary(StopId("S1"), "东广场")).isEmpty())
        assertTrue(
            stopBadgeSpecs(
                StopSummary(StopId("S2"), "市政府", platformCode = " ", stopCode = ""),
            ).isEmpty(),
        )
    }

    @Test
    fun `线路结果headsign_取区间尾段_无分隔返回null`() {
        assertEquals("世界之窗", searchRouteHeadsign("科技园总站—世界之窗"))
        assertEquals("科技园", searchRouteHeadsign("1路 火车站—科技园"))
        assertEquals("深大地铁站", searchRouteHeadsign("高新园→深大地铁站"))
        assertNull(searchRouteHeadsign("1路 中心枢纽"))
        assertNull(searchRouteHeadsign(null))
        assertNull(searchRouteHeadsign("科技园—"))
    }
}
