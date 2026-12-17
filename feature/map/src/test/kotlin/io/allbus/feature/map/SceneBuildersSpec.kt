package io.allbus.feature.map

import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneBuildersSpec {

    private val stop1 = GeoPoint(39.9087, 116.3975)
    private val stop2 = GeoPoint(39.9100, 116.4000)
    private val stop3 = GeoPoint(39.9200, 116.4100)
    private val vehiclePos = GeoPoint(39.9050, 116.3980)

    private val direction = RouteDirection(
        id = DirectionId("0"),
        name = "去程",
        stops = listOf(
            StopOnRoute(StopId("s1"), "站1", 0, stop1),
            StopOnRoute(StopId("s2"), "站2", 1, null),
            StopOnRoute(StopId("s3"), "站3", 2, stop2),
            StopOnRoute(StopId("s4"), "站4", 3, stop3),
        ),
    )

    private val realtime = RouteRealtime(
        routeId = RouteId("r1"),
        directionId = DirectionId("0"),
        vehicles = listOf(
            BusOnRoute(
                vehicleId = VehicleId("v1"),
                label = "B737",
                atStopSeq = 0,
                status = VehicleStatus.MOVING,
                position = vehiclePos,
            ),
            BusOnRoute(
                vehicleId = VehicleId("v2"),
                label = "无坐标车",
                atStopSeq = 1,
                status = VehicleStatus.OFFLINE,
                position = null,
            ),
        ),
    )

    @Test
    fun `route scene builds stop and vehicle markers plus polyline skipping missing positions`() {
        val scene = buildRouteScene(direction, realtime, MapTileProvider.OSM)

        assertEquals(MapTileProvider.OSM, scene.provider)
        assertEquals(listOf("stop:s1", "stop:s3", "stop:s4", "vehicle:v1"), scene.markers.map { it.id })
        assertEquals(
            listOf(MarkerKind.STOP, MarkerKind.STOP, MarkerKind.STOP, MarkerKind.VEHICLE),
            scene.markers.map { it.kind },
        )
        assertEquals(listOf("站1", "站3", "站4", "B737"), scene.markers.map { it.label })
        assertEquals(stop1, scene.markers[0].position)
        assertEquals(stop2, scene.markers[1].position)
        assertEquals(vehiclePos, scene.markers[3].position)

        val line = scene.polylines.single()
        assertEquals(listOf(stop1, stop2, stop3), line.points)
        assertTrue(scene.fitBounds)
        assertNull(scene.center)
        assertTrue(scene.markers.none { it.highlighted })
    }

    @Test
    fun `route scene highlights selected stop and skips vehicles without position`() {
        val scene = buildRouteScene(direction, realtime, MapTileProvider.OSM, selectedStopId = StopId("s3"))

        val highlighted = scene.markers.filter { it.highlighted }.map { it.id }
        assertEquals(listOf("stop:s3"), highlighted)
        assertTrue(scene.markers.none { it.id == "vehicle:v2" })
    }

    @Test
    fun `route scene handles null realtime and all missing stop positions`() {
        val emptyDirection = RouteDirection(
            id = DirectionId("0"),
            name = "空",
            stops = listOf(StopOnRoute(StopId("x1"), "X", 0, null)),
        )
        val scene = buildRouteScene(emptyDirection, null, MapTileProvider.OSM)

        assertTrue(scene.markers.isEmpty())
        assertTrue(scene.polylines.isEmpty())
        assertFalse(scene.fitBounds)
    }

    @Test
    fun `route scene converts all coordinates once for amap`() {
        val scene = buildRouteScene(direction, realtime, MapTileProvider.AMAP, selectedStopId = StopId("s1"))
        val expectedStop = wgs84ToGcj02(stop1)
        val expectedVehicle = wgs84ToGcj02(vehiclePos)

        val stopMarker = scene.markers.first { it.id == "stop:s1" }
        assertEquals(expectedStop.lat, stopMarker.position.lat, 1e-12)
        assertEquals(expectedStop.lon, stopMarker.position.lon, 1e-12)
        assertNotEquals(stop1.lat, stopMarker.position.lat)

        val vehicleMarker = scene.markers.first { it.id == "vehicle:v1" }
        assertEquals(expectedVehicle, vehicleMarker.position)

        val line = scene.polylines.single()
        assertEquals(
            listOf(stop1, stop2, stop3).map(::wgs84ToGcj02),
            line.points,
        )
        assertTrue(scene.markers.first { it.id == "stop:s1" }.highlighted)
    }

    @Test
    fun `nearby scene emits user and stop markers with documented ids`() {
        val user = GeoPoint(39.9000, 116.3900)
        val stops = listOf(
            MapStopPoint(stopId = "a", name = "站A", position = GeoPoint(39.9010, 116.3910), distanceMeters = 120.0),
            MapStopPoint(stopId = "b", name = "站B", position = GeoPoint(39.9020, 116.3920)),
        )

        val scene = buildNearbyScene(user, stops, MapTileProvider.OSM)

        assertEquals(listOf("user", "stop:a", "stop:b"), scene.markers.map { it.id })
        assertEquals(listOf(MarkerKind.USER, MarkerKind.STOP, MarkerKind.STOP), scene.markers.map { it.kind })
        assertEquals(listOf(null, "站A", "站B"), scene.markers.map { it.label })
        assertEquals(user, scene.markers[0].position)
        assertTrue(scene.markers.none { it.highlighted })
        assertTrue(scene.polylines.isEmpty())
        assertTrue(scene.fitBounds)
    }

    @Test
    fun `nearby scene converts coordinates for amap and handles missing user`() {
        val stops = listOf(MapStopPoint("a", "站A", stop1))
        val withUser = buildNearbyScene(GeoPoint(39.90, 116.39), stops, MapTileProvider.AMAP)
        assertEquals(wgs84ToGcj02(GeoPoint(39.90, 116.39)), withUser.markers[0].position)
        assertEquals(wgs84ToGcj02(stop1), withUser.markers[1].position)

        val withoutUser = buildNearbyScene(null, stops, MapTileProvider.AMAP)
        assertEquals(listOf("stop:a"), withoutUser.markers.map { it.id })
        assertEquals(wgs84ToGcj02(stop1), withoutUser.center)
    }

    @Test
    fun `station scene emits highlighted station marker and nearby stops`() {
        val scene = buildStationScene("人民广场", stop1, listOf(stop2, stop3), MapTileProvider.OSM)

        assertEquals(listOf("station", "nearby:0", "nearby:1"), scene.markers.map { it.id })
        assertEquals(
            listOf(MarkerKind.STATION, MarkerKind.STOP, MarkerKind.STOP),
            scene.markers.map { it.kind },
        )
        assertEquals("人民广场", scene.markers[0].label)
        assertTrue(scene.markers[0].highlighted)
        assertFalse(scene.markers[1].highlighted)
        assertEquals(stop2, scene.markers[1].position)
        assertEquals(stop1, scene.center)
        assertTrue(scene.polylines.isEmpty())
        assertTrue(scene.fitBounds)
    }

    @Test
    fun `station scene omits marker and disables fitBounds when no geometry exists`() {
        val scene = buildStationScene("无坐标站", null, provider = MapTileProvider.OSM)

        assertTrue(scene.markers.isEmpty())
        assertFalse(scene.fitBounds)
        assertNull(scene.center)
    }

    @Test
    fun `station scene converts station and nearby coordinates for amap`() {
        val scene = buildStationScene("人民广场", stop1, listOf(stop2), MapTileProvider.AMAP)

        assertEquals(wgs84ToGcj02(stop1), scene.markers[0].position)
        assertEquals(wgs84ToGcj02(stop2), scene.markers[1].position)
        assertEquals(wgs84ToGcj02(stop1), scene.center)
    }
}
