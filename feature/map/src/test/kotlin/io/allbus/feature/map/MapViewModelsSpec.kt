package io.allbus.feature.map

import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.CoverageSource
import io.allbus.core.data.LocationProvider
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 工单 19 ViewModel:RouteMap 方向回落/实时/选中;StationMap 站名/线路/坐标降级;NearbyMap 无定位/扇出/选中。 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelsSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `route map falls back to first direction and tracks realtime and selection`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME))
                .copy(pollHintSeconds = mapOf(Capability.ROUTE_REALTIME to 60)),
        )
        fake.detailHandler = { TransitOutcome.Ok(routeDetail()) }
        fake.realtimeHandler = { routeId, directionId ->
            TransitOutcome.Ok(
                RouteRealtime(
                    routeId,
                    directionId,
                    listOf(
                        BusOnRoute(
                            VehicleId("v1"),
                            atStopSeq = 1,
                            status = VehicleStatus.MOVING,
                            position = GeoPoint(30.001, 120.0),
                        ),
                    ),
                ),
            )
        }
        val vm = RouteMapViewModel(
            transit = testClient(fake),
            routeId = RouteId("1"),
            directionId = DirectionId("missing"),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { it.direction != null && it.realtime is Realtime.Ready }
                assertEquals(DirectionId("0"), loaded.directionId)
                val ready = loaded.realtime as Realtime.Ready<RouteRealtime>
                assertEquals("v1", ready.data.vehicles.single().vehicleId.raw)
                val scene = buildRouteScene(
                    loaded.direction!!,
                    ready.data,
                    MapTileProvider.OSM,
                    loaded.selectedStopId,
                )
                assertTrue(scene.markers.any { it.id == "vehicle:v1" })

                vm.onMarkerClick("stop:s2")
                awaitUntil { it.selectedStopId == StopId("s2") }
                vm.onMarkerClick("vehicle:v1")
                awaitUntil { it.selectedVehicleId == "v1" }
                vm.onMarkerClick("user")
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `route map switch direction resets selection and polls new direction`() = runTest(dispatcher) {
        val polled = mutableListOf<DirectionId>()
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.ROUTE_DETAIL, Capability.ROUTE_REALTIME))
                .copy(pollHintSeconds = mapOf(Capability.ROUTE_REALTIME to 60)),
        )
        fake.detailHandler = { TransitOutcome.Ok(routeDetail()) }
        fake.realtimeHandler = { routeId, directionId ->
            polled += directionId
            TransitOutcome.Ok(RouteRealtime(routeId, directionId, emptyList()))
        }
        val vm = RouteMapViewModel(
            transit = testClient(fake),
            routeId = RouteId("1"),
            directionId = DirectionId("0"),
        )
        try {
            vm.state.test {
                awaitUntil { it.directionId == DirectionId("0") && it.realtime is Realtime.Ready }
                vm.onMarkerClick("stop:s2")
                awaitUntil { it.selectedStopId == StopId("s2") }
                vm.switchDirection()
                val switched = awaitUntil { it.directionId == DirectionId("1") && it.realtime is Realtime.Ready }
                assertEquals(DirectionId("1"), switched.directionId)
                assertNull(switched.selectedStopId)
                assertNull(switched.selectedVehicleId)
                assertTrue(polled.contains(DirectionId("1")))
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `station map switch direction cycles selected direction`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        fake.arrivalsHandler = { stopId, _, _ ->
            val data = stationArrivals(stopId)
            TransitOutcome.Ok(
                data.copy(
                    routes = listOf(
                        data.routes[0].copy(directionId = DirectionId("0")),
                        data.routes[1].copy(directionId = DirectionId("1")),
                    ),
                ),
            )
        }
        val vm = StationMapViewModel(
            transit = testClient(fake),
            stopId = StopId("s1"),
            routeId = null,
        )
        try {
            vm.state.test {
                awaitUntil { it.arrivals is Realtime.Ready }
                vm.switchDirection()
                val first = awaitUntil { it.selectedDirectionId == DirectionId("0") }
                assertEquals(DirectionId("0"), first.selectedDirectionId)
                vm.switchDirection()
                val second = awaitUntil { it.selectedDirectionId == DirectionId("1") }
                assertEquals(DirectionId("1"), second.selectedDirectionId)
                vm.switchDirection()
                val wrapped = awaitUntil { it.selectedDirectionId == DirectionId("0") }
                assertEquals(DirectionId("0"), wrapped.selectedDirectionId)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `station map exposes stop name lines and falls back to stop position`() = runTest(dispatcher) {
        val fake = FakeBackend(
            fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS))
                .copy(pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 60)),
        )
        fake.arrivalsHandler = { stopId, _, _ -> TransitOutcome.Ok(stationArrivals(stopId)) }
        val vm = StationMapViewModel(
            transit = testClient(fake),
            stopId = StopId("s1"),
            routeId = null,
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { it.arrivals is Realtime.Ready && it.scenePosition != null }
                val data = (loaded.arrivals as Realtime.Ready<StopArrivals>).data
                assertEquals("科技园②站", data.stop.name)
                assertEquals(listOf("B737", "M245"), stationMapLineNames(data.routes))
                assertEquals(GeoPoint(22.54, 113.95), loaded.scenePosition)
                val rows = stationMapNextRows(data.routes)
                assertEquals(2, rows.size)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `nearby map without location shows empty state`() = runTest(dispatcher) {
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        val vm = NearbyMapViewModel(
            transit = testClient(fake),
            location = FakeLocation(null),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { !it.loading }
                assertNull(loaded.userPosition)
                assertTrue(loaded.stops.isEmpty())
                assertTrue(loaded.showEmpty)
                assertNull(loaded.selected)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `nearby map fans out stops skips missing positions and selects nearest`() = runTest(dispatcher) {
        val origin = GeoPoint(22.54, 113.95)
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_NEARBY)))
        // 无覆盖信息的后端默认不参与扇出:给 origin 所在城市声明覆盖(同 MultiBackendFanoutSpec 口径)
        fake.coverageHandler = BackendCoverage(
            GeoBounds(113.85, 22.44, 114.10, 22.64),
            "深圳",
            CoverageSource.DECLARED,
        )
        fake.nearbyHandler = { _, _ ->
            TransitOutcome.Ok(
                listOf(
                    StopSummary(StopId("near"), "最近站", GeoPoint(22.541, 113.951), listOf(RouteId("B737"), RouteId("M245"))),
                    StopSummary(StopId("far"), "远站", GeoPoint(22.552, 113.962), listOf(RouteId("E19"))),
                    StopSummary(StopId("nopos"), "无坐标站", null, listOf(RouteId("K1"))),
                ),
            )
        }
        val vm = NearbyMapViewModel(
            transit = testClient(fake),
            location = FakeLocation(origin),
        )
        try {
            vm.state.test {
                val loaded = awaitUntil { !it.loading && it.stops.isNotEmpty() }
                assertEquals(origin, loaded.userPosition)
                assertFalse(loaded.showEmpty)
                // 无坐标站经数据层扇出已过滤;即便到达 VM 也不可选中(纯函数层由 buildNearbyScene 只收有坐标项)
                assertEquals(StopId("near"), loaded.selectedStopId)
                assertEquals(listOf("B737", "M245"), loaded.selected?.routeNames)
                assertTrue(loaded.selected!!.distanceMeters!! < 500.0)

                vm.onMarkerClick("stop:far")
                val after = awaitUntil { it.selectedStopId == StopId("far") }
                assertEquals("远站", after.selected?.name)
                vm.onMarkerClick("stop:nopos")
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    private fun routeDetail(): RouteDetail = RouteDetail(
        route = RouteSummary(RouteId("1"), "1路"),
        directions = listOf(
            RouteDirection(
                id = DirectionId("0"),
                name = "去程",
                stops = listOf(
                    StopOnRoute(StopId("s1"), "站1", 0, GeoPoint(30.0, 120.0)),
                    StopOnRoute(StopId("s2"), "站2", 1, GeoPoint(30.002, 120.0)),
                ),
            ),
            RouteDirection(
                id = DirectionId("1"),
                name = "回程",
                stops = listOf(
                    StopOnRoute(StopId("s2"), "站2", 0, GeoPoint(30.002, 120.0)),
                    StopOnRoute(StopId("s1"), "站1", 1, GeoPoint(30.0, 120.0)),
                ),
            ),
        ),
    )

    private fun stationArrivals(stopId: StopId): StopArrivals = StopArrivals(
        stop = StopSummary(stopId, "科技园②站", GeoPoint(22.54, 113.95)),
        routes = listOf(
            RouteArrivals(
                route = RouteSummary(RouteId("b737"), "B737"),
                directionId = DirectionId("0"),
                arrivals = listOf(Arrival(eta = Eta.In(3))),
            ),
            RouteArrivals(
                route = RouteSummary(RouteId("m245"), "M245"),
                directionId = DirectionId("0"),
                arrivals = listOf(Arrival(eta = Eta.In(6))),
            ),
        ),
    )

    private class FakeLocation(private val point: GeoPoint?) : LocationProvider {
        override suspend fun lastKnownLocation(): GeoPoint? = point
    }
}
