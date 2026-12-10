package io.allbus.core.data

import app.cash.turbine.test
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopArrivalsQuery
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientSpec {

    private val clock = FakeClock()

    private fun detail(routeId: String) = RouteDetail(
        route = RouteSummary(RouteId(routeId), "线路$routeId"),
        directions = listOf(
            RouteDirection(DirectionId("$routeId.outbound"), "去程", stops = listOf(StopOnRoute(StopId("s-1"), "站1", 0))),
        ),
    )

    private fun fullBackend(id: String): FakeBackend {
        val backend = FakeBackend(fakeManifest(id = id, capabilities = Capability.entries.toSet()))
        backend.catalogHandler = { _ ->
            TransitOutcome.Ok(listOf(RouteSummary(RouteId("r-101"), "1路"), RouteSummary(RouteId("r-102"), "2路")))
        }
        backend.detailHandler = { TransitOutcome.Ok(detail(it.raw)) }
        backend.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(StopArrivals(StopSummary(stopId, "站"), emptyList()))
        }
        return backend
    }

    private fun client(vararg backends: FakeBackend, selector: BackendSelector = BackendSelector { null }): TransitClient {
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock) // 单实例:refresh 信号必须与轮询引擎同源
        return TransitClient(
            registry = BackendRegistry(backends.toList()),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            selector = selector,
            clock = clock,
        )
    }

    @Test
    fun `协商视图_Active与Disabled`() = runTest {
        val good = fullBackend("good")
        val stale = FakeBackend(
            fakeManifest(id = "stale", capabilities = setOf(Capability.NOTICES), protocol = "allbus.transit/2"),
        )
        val c = client(good, stale)
        val states = c.backendStates()
        assertEquals(2, states.size)
        assertTrue(states[0] is BackendState.Active)
        assertTrue(states[1] is BackendState.Disabled)
        // 能力可用性经主站点判定(与查询路径同源)
        assertTrue(Capability.ROUTE_CATALOG in c.primarySite()!!.backend.manifest.capabilities)
    }

    @Test
    fun `无可用后端_一次性能力返回Unsupported`() = runTest {
        val broken = FakeBackend(
            fakeManifest(id = "broken", capabilities = setOf(Capability.ROUTE_CATALOG), protocol = "allbus.transit/2"),
        )
        val c = client(broken)
        assertTrue(c.routeCatalog().errorOrNull() is TransitError.Unsupported)
        assertNull(c.primarySite())
    }

    @Test
    fun `observeStopArrivals_无后端_首帧Unsupported错误`() = runTest {
        val broken = FakeBackend(
            fakeManifest(id = "broken", capabilities = setOf(Capability.STOP_ARRIVALS), protocol = "allbus.transit/2"),
        )
        client(broken).observeStopArrivals(StopId("s-1")).test {
            val err = awaitItem() as Realtime.Error<StopArrivals>
            assertTrue(err.error is TransitError.Unsupported)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `selector_选择指定后端`() = runTest {
        val a = fullBackend("a")
        val b = fullBackend("b")
        val c = client(
            a,
            b,
            selector = BackendSelector { states ->
                states.filterIsInstance<BackendState.Active>().firstOrNull { it.manifest.id.raw == "b" }?.manifest?.id
            },
        )
        assertEquals(BackendId("b"), c.primarySite()!!.site.backendId)
    }

    @Test
    fun `目录TTL缓存_TTL内一次取数_越期重取_错误不缓存`() = runTest {
        val backend = fullBackend("only")
        val c = client(backend)
        c.routeCatalog()
        c.routeCatalog()
        assertEquals(1, backend.catalogCalls)
        clock.advance(600_000)
        c.routeCatalog()
        assertEquals(2, backend.catalogCalls)

        val failing = fullBackend("fail")
        failing.catalogHandler = { TransitOutcome.Err(TransitError.Network()) }
        val c2 = client(failing)
        c2.routeCatalog()
        c2.routeCatalog()
        assertEquals(2, failing.catalogCalls) // 错误不缓存
    }

    /** 空目录不缓存:目录内空表(搜索型后端带 query 才有结果)不占 TTL,每次都允许重拉。 */
    @Test
    fun `空目录不缓存_后续请求重打后端`() = runTest {
        val backend = fullBackend("empty-catalog").apply {
            catalogHandler = { TransitOutcome.Ok(emptyList()) }
        }
        val c = client(backend)
        c.routeCatalog()
        c.routeCatalog()
        assertEquals(2, backend.catalogCalls)
    }

    @Test
    fun `切换激活后端后_目录缓存不复用`() = runTest {
        val a = fullBackend("a")
        val b = fullBackend("b")
        var active = "a"
        val c = client(
            a,
            b,
            selector = BackendSelector { states ->
                states.filterIsInstance<BackendState.Active>()
                    .firstOrNull { it.manifest.id.raw == active }?.manifest?.id
            },
        )
        c.routeCatalog()
        active = "b"
        c.routeCatalog()
        assertEquals(1, a.catalogCalls)
        assertEquals(1, b.catalogCalls)
    }

    @Test
    fun `选择器指向已禁用后端_回退到第一个可用后端`() = runTest {
        val good = fullBackend("good")
        val disabled = FakeBackend(
            fakeManifest(id = "disabled", capabilities = setOf(Capability.NOTICES), protocol = "allbus.transit/2"),
        )
        val c = client(good, disabled, selector = BackendSelector { BackendId("disabled") })
        assertEquals(BackendId("good"), c.primarySite()!!.site.backendId)
    }

    @Test
    fun `带query的目录_在缓存全量上过滤`() = runTest {
        val backend = fullBackend("only")
        val c = client(backend)
        val all = c.routeCatalog().getOrNull()!!
        assertEquals(2, all.size)
        val filtered = c.routeCatalog("1路").getOrNull()!!
        assertEquals(1, filtered.size)
        assertEquals("r-101", filtered[0].id.raw)
        assertEquals(1, backend.catalogCalls) // 复用缓存
    }

    @Test
    fun `搜索型目录_关键字传给后端_空全量缓存不污染搜索`() = runTest {
        // 车来了式后端:query=null 返回空目录,只有带关键字才返回结果
        val backend = FakeBackend(fakeManifest(id = "search", capabilities = setOf(Capability.ROUTE_CATALOG)))
        val queries = mutableListOf<String?>()
        backend.catalogHandler = { query ->
            queries += query
            if (query.isNullOrBlank()) {
                TransitOutcome.Ok(emptyList())
            } else {
                TransitOutcome.Ok(listOf(RouteSummary(RouteId("r-71"), "71路")))
            }
        }
        val c = client(backend)

        assertTrue(c.routeCatalog().getOrNull()!!.isEmpty()) // 先取一次空全量(旧路径)
        val found = c.routeCatalog("71").getOrNull()!!
        assertEquals(listOf("r-71"), found.map { it.id.raw })
        assertEquals(listOf(null, "71"), queries) // 关键字必须透传到后端
    }

    @Test
    fun `route_与Resolver共享detail缓存`() = runTest {
        val backend = fullBackend("only")
        val c = client(backend)
        c.route(RouteId("r-1"))
        c.route(RouteId("r-1"))
        assertEquals(1, backend.detailCalls) // TTL 内一次取数
    }

    @Test
    fun `observeStopArrivals_端到端默认策略`() = runTest {
        val backend = fullBackend("only")
        backend.manifest.pollHintSeconds // 无 hint → 默认 RefreshPolicy
        client(backend).observeStopArrivals(StopId("s-1")).test {
            assertEquals(Realtime.Loading, awaitItem())
            val ready = awaitItem() as Realtime.Ready<StopArrivals>
            assertEquals("s-1", ready.data.stop.id.raw)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `manifest_pollHint生效为默认间隔`() = runTest {
        val backend = FakeBackend(
            fakeManifest(id = "hint", capabilities = Capability.entries.toSet()).copy(
                pollHintSeconds = mapOf(Capability.STOP_ARRIVALS to 7),
            ),
        )
        backend.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(StopArrivals(StopSummary(stopId, "站"), emptyList()))
        }
        val detailCache = RouteDetailCache(clock)
        val c = TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), PollEngine(clock), clock),
            detailCache = detailCache,
            poller = PollEngine(clock),
            clock = clock,
        )
        c.observeStopArrivals(StopId("s-1"), policy = null).test {
            awaitItem()
            awaitItem()
            // hint=7s:虚拟时间推进 7s 应触发第二拉(而非默认 15s)
            this@runTest.advanceTimeBy(7_000.milliseconds)
            awaitItem()
            assertEquals(2, backend.arrivalsCalls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `手动refresh转发到轮询引擎`() = runTest {
        val backend = fullBackend("only")
        val c = client(backend)
        var n = 0
        backend.arrivalsHandler = { stopId, _, _ ->
            n++
            TransitOutcome.Ok(StopArrivals(StopSummary(stopId, "站"), emptyList()))
        }
        val policy = RefreshPolicy(intervalMs = 60_000, jitterMs = 0)
        c.observeStopArrivals(StopId("s-1"), policy = policy).test {
            awaitItem()
            awaitItem() // Loading, Ready
            c.refresh(PollKey.Arrivals(SiteId(BackendId("only")), StopId("s-1")))
            val overlay = awaitItem() as Realtime.Ready<StopArrivals>
            assertTrue(overlay.refreshing)
            awaitItem() // Ready(重拉)
            assertEquals(2, n)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `notices_按显式站点取数_不串主站点`() = runTest {
        val primary = fullBackend("primary")
        primary.noticesHandler = { _, _ ->
            TransitOutcome.Ok(io.allbus.core.model.Page(listOf(io.allbus.core.model.Notice("a", "主站公告", ""))))
        }
        val other = fullBackend("other")
        other.noticesHandler = { _, _ ->
            TransitOutcome.Ok(io.allbus.core.model.Page(listOf(io.allbus.core.model.Notice("b", "显式站点公告", ""))))
        }
        val c = client(primary, other)
        val siteB = SiteId(BackendId("other"))

        val page = c.notices(siteB, cursor = 0, pageSize = 10).getOrNull()!!
        assertEquals("b", page.items.single().id)
        assertTrue(c.supports(Capability.NOTICES, siteB))
        assertEquals("a", c.notices(cursor = 0, pageSize = 10).getOrNull()!!.items.single().id)
    }
}
