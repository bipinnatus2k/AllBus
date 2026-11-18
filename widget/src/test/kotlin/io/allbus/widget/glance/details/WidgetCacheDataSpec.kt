package io.allbus.widget.glance.details

import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 小组件缓存投影:领域 → 可序列化投影(纯函数,JVM 可测)。 */
class WidgetCacheDataSpec {

    @Test
    fun `projects structured ETA for each route and caps at three`() {
        val snapshot = StopArrivals(
            stop = StopSummary(StopId("s1"), "中心站"),
            routes = listOf(
                route("1", "1路", Eta.In(4)),
                route("2", "2路", Eta.AtStop),
                route("3", "3路", Eta.Text("即将到站")),
                route("4", "4路", Eta.Unknown),
            ),
        )

        val data = WidgetCacheData.fromDomain(snapshot, routeId = "r-1", fetchedAt = 100L)

        assertEquals("s1", data.stopId)
        assertEquals("r-1", data.routeId)
        assertEquals("中心站", data.stopName)
        assertEquals(100L, data.fetchedAt)
        assertEquals(3, data.lines.size)
        assertEquals(
            listOf("1路", "2路", "3路"),
            data.lines.map { it.routeName },
        )
        assertEquals(4, data.lines[0].etaMinutes)
        assertTrue(data.lines[1].atStop)
        assertEquals("即将到站", data.lines[2].text)
    }

    @Test
    fun `route without arrival leaves all ETA fields empty`() {
        val snapshot = StopArrivals(
            stop = StopSummary(StopId("s1"), "中心站"),
            routes = listOf(
                RouteArrivals(
                    route = RouteSummary(RouteId("1"), "1路"),
                    directionId = null,
                    arrivals = emptyList(),
                ),
            ),
        )

        val line = WidgetCacheData.fromDomain(snapshot, routeId = null, fetchedAt = 0L).lines.single()

        assertEquals("1路", line.routeName)
        assertNull(line.etaMinutes)
        assertNull(line.scheduledAtEpochMs)
        assertNull(line.text)
        assertEquals(false, line.atStop)
    }

    private fun route(id: String, name: String, eta: Eta) = RouteArrivals(
        route = RouteSummary(RouteId(id), name),
        directionId = null,
        arrivals = listOf(Arrival(eta = eta)),
    )
}
