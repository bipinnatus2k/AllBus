package io.allbus.feature.stationdetail

import io.allbus.core.model.Arrival
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 站点详情换向/提醒目标的纯逻辑(不依赖 Compose/Android)。 */
class StationDirectionSpec {

    private fun routeArrivals(
        routeId: String,
        routeName: String,
        directionId: String?,
        etaMinutes: Int = 3,
    ) = RouteArrivals(
        route = RouteSummary(RouteId(routeId), routeName),
        directionId = directionId?.let(::DirectionId),
        arrivals = listOf(Arrival(eta = Eta.In(etaMinutes))),
    )

    @Test
    fun `有routeId上下文时只收该线路方向并去重`() {
        val routes = listOf(
            routeArrivals("r1", "B737", "0"),
            routeArrivals("r1", "B737", "1"),
            routeArrivals("r1", "B737", "1"),
            routeArrivals("r2", "M245", "0"),
            routeArrivals("r1", "B737", null),
        )
        assertEquals(
            listOf(DirectionId("0"), DirectionId("1")),
            stationDirectionIds(routes, RouteId("r1")),
        )
    }

    @Test
    fun `无routeId上下文时收当前到站列表全部方向`() {
        val routes = listOf(
            routeArrivals("r1", "B737", "0"),
            routeArrivals("r2", "M245", "0"),
            routeArrivals("r1", "B737", "1"),
        )
        assertEquals(
            listOf(DirectionId("0"), DirectionId("1")),
            stationDirectionIds(routes, routeId = null),
        )
    }

    @Test
    fun `站点摘要卡线路名去重保序并忽略空白`() {
        val routes = listOf(
            routeArrivals("r1", "B737", "0"),
            routeArrivals("r2", "M245", "0"),
            routeArrivals("r3", "B737", "1"),
            routeArrivals("r4", " ", "0"),
        )
        assertEquals(listOf("B737", "M245"), stationSummaryRouteNames(routes))
    }

    @Test
    fun `无方向数据时方向集合为空`() {
        val routes = listOf(routeArrivals("r1", "1路", null))
        assertEquals(emptyList<DirectionId>(), stationDirectionIds(routes, RouteId("r1")))
        assertNull(nextStationDirection(null, emptyList()))
        // 无方向字段不影响提醒目标(只看线路上下文)
        assertEquals(StationAlertTarget(RouteId("r1"), "1路"), stationAlertTarget(routes, RouteId("r1"), null))
        assertNull(stationAlertTarget(emptyList(), RouteId("r1"), null))
    }

    @Test
    fun `换向按到站顺序循环选中下一方向`() {
        val available = listOf(DirectionId("0"), DirectionId("1"))
        assertEquals(DirectionId("0"), nextStationDirection(null, available))
        assertEquals(DirectionId("1"), nextStationDirection(DirectionId("0"), available))
        assertEquals(DirectionId("0"), nextStationDirection(DirectionId("1"), available))
    }

    @Test
    fun `按选中方向过滤到站列表并可回退原列表`() {
        val routes = listOf(
            routeArrivals("r1", "B737", "0", etaMinutes = 3),
            routeArrivals("r1", "B737", "1", etaMinutes = 8),
        )
        assertEquals(routes, visibleRouteArrivals(routes, selectedDirectionId = null))
        assertEquals(
            listOf(routes[1]),
            visibleRouteArrivals(routes, selectedDirectionId = DirectionId("1")),
        )
        assertEquals(
            routes,
            visibleRouteArrivals(routes, selectedDirectionId = DirectionId("9")),
        )
    }

    @Test
    fun `提醒目标优先routeId上下文否则取当前方向首条线路`() {
        val routes = listOf(
            routeArrivals("r1", "B737", "0"),
            routeArrivals("r2", "M245", "1"),
        )
        assertEquals(
            StationAlertTarget(RouteId("r1"), "B737"),
            stationAlertTarget(routes, RouteId("r1"), DirectionId("1")),
        )
        assertEquals(
            StationAlertTarget(RouteId("r2"), "M245"),
            stationAlertTarget(routes, routeId = null, selectedDirectionId = DirectionId("1")),
        )
        // routeId 上下文在到站里缺失时回退当前可见线路
        assertEquals(
            StationAlertTarget(RouteId("r1"), "B737"),
            stationAlertTarget(routes, RouteId("r9"), DirectionId("0")),
        )
    }
}
