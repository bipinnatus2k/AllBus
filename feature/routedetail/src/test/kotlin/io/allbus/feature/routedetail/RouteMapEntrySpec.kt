package io.allbus.feature.routedetail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工单 19:线路详情「显示地图」开关门控(纯函数;Resources 文案由调用方传入)。 */
class RouteMapEntrySpec {

    @Test
    fun `map item appears only when enabled`() {
        var clicked = false
        val enabled = routeMapMoreItems(mapEnabled = true, label = "地图") { clicked = true }
        assertEquals(1, enabled.size)
        assertEquals("地图", enabled.single().label)
        assertEquals("map", enabled.single().iconName)
        enabled.single().onClick()
        assertTrue(clicked)
        assertTrue(routeMapMoreItems(mapEnabled = false, label = "地图") {}.isEmpty())
    }
}
