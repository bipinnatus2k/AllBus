package io.allbus.feature.routedetail

import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 线路站点行的站台码展示:有值才显示,扁平 feed 布局不变。 */
class RouteStopPlatformSpec {

    @Test
    fun `站台码存在_返回展示值`() {
        val stop = StopOnRoute(StopId("S1"), "东广场", 0, platformCode = "A")
        assertEquals("A", platformCodeLabel(stop))
    }

    @Test
    fun `站台码缺失或空白_不展示`() {
        assertNull(platformCodeLabel(StopOnRoute(StopId("S1"), "东广场", 0)))
        assertNull(platformCodeLabel(StopOnRoute(StopId("S1"), "东广场", 0, platformCode = " ")))
    }
}
