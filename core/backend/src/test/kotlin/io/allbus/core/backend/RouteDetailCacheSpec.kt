package io.allbus.core.backend

import io.allbus.core.model.Capability
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteDetailCacheSpec {

    private fun detail(routeId: RouteId) = io.allbus.core.model.RouteDetail(
        route = io.allbus.core.model.RouteSummary(routeId, "线路"),
        directions = listOf(
            io.allbus.core.model.RouteDirection(
                io.allbus.core.model.DirectionId("d1"),
                "方向",
                stops = listOf(io.allbus.core.model.StopOnRoute(io.allbus.core.model.StopId("s-1"), "站", 0)),
            ),
        ),
    )

    @Test
    fun `TTL 内命中缓存_只取数一次`() = runTest {
        val clock = MutableClock()
        val backend = TestBackend(manifestOf(capabilities = setOf(Capability.ROUTE_DETAIL)), detail = detail(RouteId("r-1")))
        val cache = RouteDetailCache(clock)
        assertEquals(0, backend.detailCalls)
        cache.getOrFetch(backend, RouteId("r-1"))
        cache.getOrFetch(backend, RouteId("r-1"))
        assertEquals(1, backend.detailCalls)
        clock.advance(59_000)
        cache.getOrFetch(backend, RouteId("r-1"))
        assertEquals(1, backend.detailCalls)
        clock.advance(2_000) // 越过 60s TTL
        val out = cache.getOrFetch(backend, RouteId("r-1"))
        assertTrue(out is TransitOutcome.Ok)
        assertEquals(2, backend.detailCalls)
    }

    @Test
    fun `错误不缓存_下次重试`() = runTest {
        val clock = MutableClock()
        val backend = TestBackend(manifestOf(capabilities = setOf(Capability.ROUTE_DETAIL))) // detail=null → Parse
        val cache = RouteDetailCache(clock)
        assertTrue(cache.getOrFetch(backend, RouteId("r-1")).errorOrNull() is TransitError.Parse)
        assertTrue(cache.getOrFetch(backend, RouteId("r-1")).errorOrNull() is TransitError.Parse)
        assertEquals(2, backend.detailCalls)
    }

    @Test
    fun `并发同一线路_单飞只取一次`() = runTest {
        val clock = MutableClock()
        var calls = 0
        val backend = object : AbstractBackend(manifestOf(capabilities = setOf(Capability.ROUTE_DETAIL))) {
            override suspend fun routeDetail(routeId: RouteId): TransitOutcome<io.allbus.core.model.RouteDetail> {
                calls++
                delay(10)
                return TransitOutcome.Ok(detail(routeId))
            }
        }
        val cache = RouteDetailCache(clock)
        val results = (1..5).map { async { cache.getOrFetch(backend, RouteId("r-1")) } }.awaitAll()
        assertTrue(results.all { it is TransitOutcome.Ok })
        assertEquals(1, calls)
    }

    @Test
    fun `invalidate_强制重取`() = runTest {
        val clock = MutableClock()
        val backend = TestBackend(manifestOf(capabilities = setOf(Capability.ROUTE_DETAIL)), detail = detail(RouteId("r-1")))
        val cache = RouteDetailCache(clock)
        cache.getOrFetch(backend, RouteId("r-1"))
        cache.invalidate(backend.manifest.id)
        cache.getOrFetch(backend, RouteId("r-1"))
        assertEquals(2, backend.detailCalls)
    }
}
