package io.allbus.core.data

import app.cash.turbine.test
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.model.Capability
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.FakeStreamingArrivalsBackend
import io.allbus.core.testing.fakeManifest
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrchestratorSpec {

    private val clock = FakeClock()
    private val orchestrator = RealtimeOrchestrator(
        resolver = CapabilityResolver(RouteDetailCache(clock)),
        poller = PollEngine(clock),
        clock = clock,
    )
    private val policy = RefreshPolicy(intervalMs = 10_000, jitterMs = 0)

    /** 单城市测试站点(P1:轮询键含 site,形式与生产一致)。 */
    private val site = SiteId(BackendId("orchestrator.test"))

    private fun okArrivals(stopId: String) = TransitOutcome.Ok(
        StopArrivals(StopSummary(StopId(stopId), "站"), emptyList()),
    )

    @Test
    fun `拉模式_经轮询引擎驱动`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        backend.arrivalsHandler = { stopId, _, _ -> okArrivals(stopId.raw) }
        orchestrator.stopArrivals(backend, site, StopArrivalsQuery(StopId("s-1")), policy).test {
            assertEquals(Realtime.Loading, awaitItem())
            val ready = awaitItem() as Realtime.Ready<StopArrivals>
            assertEquals(1, backend.arrivalsCalls)
            this@runTest.advanceTimeBy(10_000.milliseconds)
            awaitItem() // 第二拉
            assertEquals(2, backend.arrivalsCalls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `推模式_优先订阅流_不触发轮询回退`() = runTest {
        val backend = FakeStreamingArrivalsBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        orchestrator.stopArrivals(backend, site, StopArrivalsQuery(StopId("s-1")), policy).test {
            backend.emitArrivals(okArrivals("s-1"))
            val ready = awaitItem() as Realtime.Ready<StopArrivals>
            assertEquals("s-1", ready.data.stop.id.raw)
            assertEquals(0, backend.pollFallbackCalls) // 未走轮询
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `推模式_手动刷新触发重新订阅`() = runTest {
        val backend = FakeStreamingArrivalsBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        orchestrator.stopArrivals(backend, site, StopArrivalsQuery(StopId("s-1")), policy).test {
            runCurrent()
            assertEquals(1, backend.observations)
            orchestrator.refresh(PollKey.Arrivals(site, StopId("s-1")))
            runCurrent()
            assertEquals(2, backend.observations)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `推模式_推送Empty映射为RealtimeEmpty`() = runTest {
        val backend = FakeStreamingArrivalsBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        orchestrator.stopArrivals(backend, site, StopArrivalsQuery(StopId("s-1")), policy).test {
            backend.emitArrivals(TransitOutcome.Err(TransitError.Empty))
            assertEquals(Realtime.Empty, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `推模式_推送错误映射为Error`() = runTest {
        val backend = FakeStreamingArrivalsBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        orchestrator.stopArrivals(backend, site, StopArrivalsQuery(StopId("s-1")), policy).test {
            backend.emitArrivals(TransitOutcome.Err(TransitError.Network()))
            val err = awaitItem() as Realtime.Error<StopArrivals>
            assertTrue(err.error is TransitError.Network)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `routeRealtime_无能力_Unsupported透传`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        orchestrator.routeRealtime(backend, site, RouteId("r-1"), io.allbus.core.model.DirectionId("d1"), policy).test {
            assertEquals(Realtime.Loading, awaitItem()) // 轮询先发 Loading
            val err = awaitItem() as Realtime.Error<RouteRealtime>
            assertTrue(err.error is TransitError.Unsupported)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
