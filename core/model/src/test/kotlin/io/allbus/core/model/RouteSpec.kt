package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RouteSpec {

    private fun stop(seq: Int) = StopOnRoute(StopId("s-$seq"), "站$seq", seq)

    @Test
    fun `stops 的 seq 必须严格等于下标`() {
        val ok = RouteDirection(DirectionId("d1"), "上行", stops = listOf(stop(0), stop(1), stop(2)))
        assertEquals(3, ok.stops.size)

        val bad = listOf(stop(0), stop(2), stop(3))
        assertThrows(IllegalArgumentException::class.java) {
            RouteDirection(DirectionId("d1"), "上行", stops = bad)
        }
    }

    @Test
    fun `站点表不能为空`() {
        assertThrows(IllegalArgumentException::class.java) {
            RouteDirection(DirectionId("d1"), "上行", stops = emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            RouteDetail(RouteSummary(RouteId("r-1"), "1路"), directions = emptyList())
        }
    }

    @Test
    fun `按 seq 与按 StopId 查询`() {
        val d = RouteDirection(DirectionId("d1"), "上行", stops = listOf(stop(0), stop(1)))
        assertEquals("站1", d.stop(1)?.name)
        assertEquals("站0", d.stop(StopId("s-0"))?.name)
        assertEquals(null, d.stop(9))
    }

    @Test
    fun `id 空字符串被拒绝`() {
        assertThrows(IllegalArgumentException::class.java) { RouteId("") }
        assertThrows(IllegalArgumentException::class.java) { StopId("") }
        assertThrows(IllegalArgumentException::class.java) { DirectionId("") }
        assertThrows(IllegalArgumentException::class.java) { VehicleId("") }
    }

    @Test
    fun `id 的 toString 即 raw`() {
        assertEquals("r-101", RouteId("r-101").toString())
    }
}
