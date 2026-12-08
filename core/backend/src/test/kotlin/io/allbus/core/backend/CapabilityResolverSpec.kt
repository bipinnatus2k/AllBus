package io.allbus.core.backend

import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityResolverSpec {

    private val clock = MutableClock()
    private val resolver = CapabilityResolver(RouteDetailCache(clock))

    // 手工构造 r-101 域对象(与 fixtures 一致的双向 6 站)
    private fun stop(id: String, seq: Int) = StopOnRoute(StopId(id), "站$seq", seq)

    private val detail = RouteDetail(
        route = RouteSummary(RouteId("r-101"), "1路"),
        directions = listOf(
            RouteDirection(
                DirectionId("r-101.outbound"),
                "去程",
                firstBus = LocalTime.of(6, 0),
                stops = (0..5).map {
                    stop("s-00${it + 1}", it)
                },
            ),
            RouteDirection(
                DirectionId("r-101.inbound"),
                "回程",
                lastBus = LocalTime.of(22, 30),
                stops = (0..5).map {
                    stop("s-00${6 - it}", it)
                },
            ),
        ),
    )

    private fun vehicle(id: String, seq: Int, status: VehicleStatus, eta: Eta? = null) =
        BusOnRoute(vehicleId = VehicleId(id), label = id, atStopSeq = seq, status = status, eta = eta)

    @Test
    fun `直取_已声明 stop_arrivals 时不推导`() = runTest {
        var directCalls = 0
        val direct = TestBackend(
            manifestOf(capabilities = setOf(Capability.STOP_ARRIVALS)),
            arrivals = { _, _, _ ->
                directCalls++
                TransitOutcome.Ok(StopArrivals(StopSummary(StopId("s-002"), "人民政府"), emptyList()))
            },
        )
        val out = resolver.stopArrivals(direct, StopArrivalsQuery(StopId("s-002"), RouteId("r-101")))
        assertTrue(out is TransitOutcome.Ok)
        assertEquals(1, directCalls)
    }

    @Test
    fun `推导_route_realtime加route_detail_按seq数学与eta透传`() = runTest {
        val b = TestBackend(
            manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)),
            detail = detail,
            realtime = { _, _ ->
                TransitOutcome.Ok(
                    RouteRealtime(
                        RouteId("r-101"),
                        DirectionId("r-101.outbound"),
                        listOf(
                            vehicle("v-2041", 1, VehicleStatus.AT_STOP, Eta.AtStop),
                            vehicle("v-2042", 3, VehicleStatus.MOVING, Eta.In(4)),
                            vehicle("v-2043", 5, VehicleStatus.MOVING, null), // 无 eta → Unknown
                            vehicle("v-2044", 0, VehicleStatus.OFFLINE, Eta.In(1)), // 停运 → 排除
                        ),
                    ),
                )
            },
        )
        val out = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-002"), RouteId("r-101"))) as TransitOutcome.Ok
        // s-002 同时被两个方向服务 → routes 两条;按方向过滤后断言 outbound 的 seq 数学
        assertEquals(2, out.value.routes.size)
        val route = out.value.routes.first { it.directionId == DirectionId("r-101.outbound") }
        assertEquals(3, route.arrivals.size)
        assertEquals(0, route.arrivals[0].stopsAway)
        assertEquals(Eta.AtStop, route.arrivals[0].eta)
        assertEquals(2, route.arrivals[1].stopsAway)
        assertEquals(Eta.In(4), route.arrivals[1].eta)
        assertEquals(4, route.arrivals[2].stopsAway)
        assertEquals(Eta.Unknown, route.arrivals[2].eta)
    }

    @Test
    fun `推导_只含驶向该站的MOVING与正好停靠的AT_STOP`() = runTest {
        val b = TestBackend(
            manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)),
            detail = detail,
            realtime = { _, _ ->
                TransitOutcome.Ok(
                    RouteRealtime(
                        RouteId("r-101"),
                        DirectionId("r-101.outbound"),
                        listOf(
                            vehicle("v-dwelling", 3, VehicleStatus.AT_STOP, Eta.AtStop), // 别站停靠 → 排除
                            vehicle("v-approaching", 2, VehicleStatus.MOVING, Eta.In(1)),
                        ),
                    ),
                )
            },
        )
        val out = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-002"), RouteId("r-101"))) as TransitOutcome.Ok
        val route = out.value.routes.first { it.directionId == DirectionId("r-101.outbound") }
        assertEquals(listOf("v-approaching"), route.arrivals.map { it.vehicleId?.raw })
        assertEquals(1, route.arrivals.single().stopsAway)
    }

    @Test
    fun `推导_站点不在该线路_合法空`() = runTest {
        val b = TestBackend(
            manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)),
            detail = detail,
        )
        val out = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-999"), RouteId("r-101")))
        assertTrue(out is TransitOutcome.Ok)
        assertTrue((out as TransitOutcome.Ok).value.routes.single().arrivals.isEmpty())
    }

    @Test
    fun `推导缺前置_routeId为空_Unsupported`() = runTest {
        val b = TestBackend(manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)), detail = detail)
        val err = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-002"), null)).errorOrNull()
        assertTrue(err is TransitError.Unsupported)
    }

    @Test
    fun `推导缺前置_无route_detail能力_Unsupported`() = runTest {
        val b = TestBackend(manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME)), detail = detail)
        val err = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-002"), RouteId("r-101"))).errorOrNull()
        assertTrue(err is TransitError.Unsupported && err.capability == Capability.STOP_ARRIVALS)
    }

    @Test
    fun `反向不可推导_routeRealtime_无能力_Unsupported`() = runTest {
        val b = TestBackend(manifestOf(capabilities = setOf(Capability.STOP_ARRIVALS)))
        val err = resolver.routeRealtime(b, RouteId("r-101"), DirectionId("d1")).errorOrNull()
        assertTrue(err is TransitError.Unsupported && err.capability == Capability.ROUTE_REALTIME)
    }

    @Test
    fun `推导时实时取数错误透传`() = runTest {
        val b = TestBackend(
            manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)),
            detail = detail,
            realtime = { _, _ -> TransitOutcome.Err(TransitError.Network()) },
        )
        val err = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-002"), RouteId("r-101"))).errorOrNull()
        assertTrue(err is TransitError.Network)
    }

    @Test
    fun `双向推导_inbound方向使用其自身seq`() = runTest {
        val b = TestBackend(
            manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)),
            detail = detail,
            realtime = { _, d ->
                if (d.raw == "r-101.inbound") {
                    TransitOutcome.Ok(RouteRealtime(RouteId("r-101"), d, listOf(vehicle("v-2051", 2, VehicleStatus.MOVING, Eta.In(7)))))
                } else {
                    TransitOutcome.Ok(RouteRealtime(RouteId("r-101"), d, emptyList()))
                }
            },
        )
        // s-005(第一医院) 在 outbound seq=4、inbound seq=1
        val out = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-005"), RouteId("r-101"))) as TransitOutcome.Ok
        assertEquals(2, out.value.routes.size)
        val inbound = out.value.routes.first { it.directionId?.raw == "r-101.inbound" }
        assertEquals(1, inbound.arrivals.size)
        assertEquals(1, inbound.arrivals[0].stopsAway) // atStopSeq 2 − stopSeq 1
        assertEquals(Eta.In(7), inbound.arrivals[0].eta)
    }

    @Test
    fun `推导_透传车辆增强字段`() = runTest {
        // 推导路径也必须携带车牌/无障碍/拥挤度/车厢;否则 derive 会静默丢数据。
        val enhanced = BusOnRoute(
            vehicleId = VehicleId("v-rich"),
            label = "K1",
            atStopSeq = 3,
            status = VehicleStatus.MOVING,
            eta = Eta.In(4),
            congestion = io.allbus.core.model.Congestion.MODERATE,
            occupancyPercent = 65,
            licensePlate = "沪A·12345",
            wheelchairAccessible = io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE,
            carriages = listOf(io.allbus.core.model.CarriageOccupancy("1", 40), io.allbus.core.model.CarriageOccupancy("2", 80)),
        )
        val b = TestBackend(
            manifestOf(capabilities = setOf(Capability.ROUTE_REALTIME, Capability.ROUTE_DETAIL)),
            detail = detail,
            realtime = { _, _ ->
                TransitOutcome.Ok(RouteRealtime(RouteId("r-101"), DirectionId("r-101.outbound"), listOf(enhanced)))
            },
        )
        val out = resolver.stopArrivals(b, StopArrivalsQuery(StopId("s-002"), RouteId("r-101"))) as TransitOutcome.Ok
        val a = out.value.routes.first { it.directionId == DirectionId("r-101.outbound") }.arrivals.single()
        assertEquals("K1", a.vehicleLabel)
        assertEquals("沪A·12345", a.vehiclePlate)
        assertEquals(io.allbus.core.model.WheelchairAccessibility.ACCESSIBLE, a.wheelchairAccessible)
        assertEquals(io.allbus.core.model.Congestion.MODERATE, a.congestion)
        assertEquals(65, a.occupancyPercent)
        assertEquals(2, a.carriages.size)
        assertEquals(80, a.carriages[1].occupancyPercent)
    }
}
