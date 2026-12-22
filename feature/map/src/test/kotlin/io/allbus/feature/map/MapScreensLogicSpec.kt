package io.allbus.feature.map

import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 工单 19 纯逻辑:方向回落 / marker 解析 / 下一站 / 站点行 / 距离 / 导航 URI。 */
class MapScreensLogicSpec {

    private val direction = RouteDirection(
        id = DirectionId("0"),
        name = "去程",
        headsign = "世界之窗",
        stops = listOf(
            StopOnRoute(StopId("s1"), "科技园总站", 0, GeoPoint(22.54, 113.95)),
            StopOnRoute(StopId("s2"), "科苑北站", 1, GeoPoint(22.55, 113.96)),
            StopOnRoute(StopId("s3"), "高新园地铁站", 2, GeoPoint(22.56, 113.97)),
            StopOnRoute(StopId("s4"), "终点站", 3, GeoPoint(22.57, 113.98)),
        ),
    )

    private val realtime = RouteRealtime(
        routeId = RouteId("1"),
        directionId = DirectionId("0"),
        vehicles = listOf(
            BusOnRoute(VehicleId("v-far"), atStopSeq = 3, status = VehicleStatus.MOVING, eta = Eta.In(15)),
            BusOnRoute(VehicleId("v-next"), atStopSeq = 1, status = VehicleStatus.MOVING, eta = Eta.In(3)),
            BusOnRoute(VehicleId("v-mid"), atStopSeq = 2, status = VehicleStatus.MOVING, eta = Eta.In(9)),
            BusOnRoute(VehicleId("v-off"), atStopSeq = 0, status = VehicleStatus.OFFLINE, eta = Eta.In(1)),
        ),
    )

    @Test
    fun `direction resolves by id and falls back to first`() {
        val other = direction.copy(id = DirectionId("1"))
        assertEquals(direction, resolveRouteMapDirection(listOf(direction, other), DirectionId("0")))
        assertEquals(other, resolveRouteMapDirection(listOf(direction, other), DirectionId("1")))
        assertEquals(direction, resolveRouteMapDirection(listOf(direction, other), DirectionId("missing")))
        assertEquals(direction, resolveRouteMapDirection(listOf(direction, other), null))
        assertNull(resolveRouteMapDirection(emptyList(), DirectionId("0")))
    }

    @Test
    fun `direction label prefers headsign else first to last`() {
        assertEquals("科技园总站 → 世界之窗", routeDirectionLabel(direction))
        val noHead = direction.copy(headsign = null)
        assertEquals("科技园总站 → 终点站", routeDirectionLabel(noHead))
        val single = RouteDirection(
            id = DirectionId("x"),
            name = "单站",
            stops = listOf(StopOnRoute(StopId("only"), "唯一站", 0)),
        )
        assertEquals("唯一站", routeDirectionLabel(single))
    }

    @Test
    fun `next info picks nearest moving vehicle and following etas`() {
        val info = routeMapNextInfo(direction, realtime)!!
        assertEquals(StopId("s2"), info.nextStopId)
        assertEquals("科苑北站", info.nextStopName)
        assertEquals(1, info.nextSeq)
        assertEquals(Eta.In(3), info.eta)
        assertEquals(listOf(9, 15), info.followingMinutes)
        assertNull(routeMapNextInfo(direction, null))
        assertNull(
            routeMapNextInfo(
                direction,
                RouteRealtime(RouteId("1"), DirectionId("0"), emptyList()),
            ),
        )
    }

    @Test
    fun `stop suffix passed remaining and next`() {
        val empty = StopRealtimeView(0, emptyList())
        assertEquals(RouteMapStopSuffix.Passed, routeMapStopSuffix(0, empty, 4, nextSeq = 1))
        assertNull(routeMapStopSuffix(1, empty, 4, nextSeq = 1))
        assertEquals(RouteMapStopSuffix.Remaining(1), routeMapStopSuffix(2, empty, 4, nextSeq = 1))
        assertEquals(RouteMapStopSuffix.Remaining(2), routeMapStopSuffix(3, empty, 4, nextSeq = 1))
        val withBus = StopRealtimeView(
            2,
            listOf(BusOnRoute(VehicleId("v"), atStopSeq = 2, status = VehicleStatus.MOVING)),
        )
        assertNull(routeMapStopSuffix(2, withBus, 4, nextSeq = 1))
        assertNull(routeMapStopSuffix(3, empty, 4, nextSeq = null))
    }

    @Test
    fun `marker id parsing`() {
        assertEquals("stop" to "s1", parseMapMarkerId("stop:s1"))
        assertEquals("vehicle" to "v:1", parseMapMarkerId("vehicle:v:1"))
        assertNull(parseMapMarkerId("user"))
        assertNull(parseMapMarkerId(":s1"))
        assertNull(parseMapMarkerId("stop:"))
        assertNull(parseMapMarkerId(""))
    }

    @Test
    fun `station line names dedupe in order and next rows cap at three`() {
        val routes = listOf(
            RouteArrivals(RouteSummary(RouteId("1"), "B737"), arrivals = listOf(Arrival(eta = Eta.In(3)), Arrival(eta = Eta.In(9)))),
            RouteArrivals(RouteSummary(RouteId("2"), "M245"), arrivals = listOf(Arrival(eta = Eta.In(6)))),
            RouteArrivals(RouteSummary(RouteId("3"), "B737"), arrivals = listOf(Arrival(eta = Eta.In(12)))),
            RouteArrivals(RouteSummary(RouteId("4"), "E19"), arrivals = emptyList()),
            RouteArrivals(RouteSummary(RouteId("5"), "K1"), arrivals = listOf(Arrival(eta = Eta.In(20)))),
        )
        assertEquals(listOf("B737", "M245", "E19", "K1"), stationMapLineNames(routes))
        val rows = stationMapNextRows(routes)
        assertEquals(3, rows.size)
        assertEquals(listOf(RouteId("1"), RouteId("2"), RouteId("3")), rows.map { it.routeId })
        assertEquals(Eta.In(3), rows[0].arrival.eta)
    }

    @Test
    fun `station map directions cycle and visible routes fallback`() {
        val dir0 = DirectionId("0")
        val dir1 = DirectionId("1")
        val routes = listOf(
            RouteArrivals(
                route = RouteSummary(RouteId("1"), "B737"),
                directionId = dir0,
                arrivals = listOf(Arrival(eta = Eta.In(3), headsign = "世界之窗")),
            ),
            RouteArrivals(
                route = RouteSummary(RouteId("2"), "M245"),
                directionId = dir1,
                arrivals = listOf(Arrival(eta = Eta.In(6), headsign = "高新园")),
            ),
            RouteArrivals(
                route = RouteSummary(RouteId("3"), "E19"),
                directionId = null,
                arrivals = emptyList(),
            ),
        )
        assertEquals(listOf(dir0, dir1), stationMapDirectionIds(routes))
        assertEquals(routes, visibleStationMapRoutes(routes, selectedDirectionId = null))
        assertEquals(listOf(routes[1]), visibleStationMapRoutes(routes, selectedDirectionId = dir1))
        assertEquals(routes, visibleStationMapRoutes(routes, selectedDirectionId = DirectionId("missing")))
        assertEquals(dir0, nextStationMapDirection(null, listOf(dir0, dir1)))
        assertEquals(dir1, nextStationMapDirection(dir0, listOf(dir0, dir1)))
        assertEquals(dir0, nextStationMapDirection(dir1, listOf(dir0, dir1)))
        assertNull(nextStationMapDirection(dir0, emptyList()))
        val rows = stationMapNextRows(routes)
        assertEquals("世界之窗", rows[0].arrival.headsign)
    }

    @Test
    fun `distance formatting`() {
        assertEquals("0", formatDistance(0.0))
        assertEquals("125", formatDistance(125.9))
        assertEquals("999", formatDistance(999.0))
        assertEquals("1.0", formatDistance(1_000.0))
        assertEquals("1.5", formatDistance(1_500.0))
        assertEquals("0", formatDistance(Double.NaN))
        assertEquals("0", formatDistance(-5.0))
    }

    @Test
    fun `geo and amap navigation uris are encoded`() {
        val position = GeoPoint(22.54, 113.95)
        val geo = geoNavigationUri(position, "科技园②站")
        assertTrue(geo.startsWith("geo:22.54,113.95?q="))
        assertTrue(geo.contains("%E7%A7%91"))
        assertTrue(geo.contains("(") && geo.endsWith(")"))
        val amap = amapNavigationUri(position, "科技园②站")
        assertTrue(amap.startsWith("https://uri.amap.com/marker?position=113.95,22.54&name="))
        assertTrue(amap.contains("callnative=0"))
        assertTrue(amap.contains("%E7%A7%91"))
    }

    @Test
    fun `nearby selection highlight补正 only marks selected stop`() {
        val scene = buildNearbyScene(
            GeoPoint(22.54, 113.95),
            listOf(
                MapStopPoint("a", "站A", GeoPoint(22.541, 113.951)),
                MapStopPoint("b", "站B", GeoPoint(22.542, 113.952)),
            ),
            MapTileProvider.OSM,
        )
        val highlighted = scene.withNearbySelection(StopId("b"))
        assertEquals(listOf("stop:b"), highlighted.markers.filter { it.highlighted }.map { it.id })
        assertEquals(scene.markers.map { it.id }, highlighted.markers.map { it.id })
        assertEquals(scene, scene.withNearbySelection(null))
    }
}
