package io.allbus.core.data

import app.cash.turbine.test
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.CityScopedBackend
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 站点身份(docs/multi-backend.md §7/§9.2)。
 * 最强的一条:**同 raw id 跨城市必须完全隔离**——聚合型后端的 routeId 就是线路名,
 * "71" 上海与北京都有;若任何一层按 id 而不是 (site,id) 做键,就会静默显示错城市的数据。
 */
class SiteIdentitySpec {

    private val clock = FakeClock()

    /** 可按城市派生的假聚合后端:委托给同一 FakeBackend 实例,视图只记自己的城市。 */
    private class CityScopedFake(
        manifest: io.allbus.core.backend.BackendManifest,
    ) : TransitBackend, CityScopedBackend {
        val delegate = FakeBackend(manifest)
        override val manifest = manifest

        override fun withConfig(overrides: Map<String, String>): TransitBackend =
            CityView(delegate, overrides[manifest.cityParam])

        // 非派生调用(如目录)透传
        override suspend fun routeCatalog(query: String?) = delegate.routeCatalog(query)
        override suspend fun routeDetail(routeId: RouteId) = delegate.routeDetail(routeId)
        override suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId) =
            delegate.routeRealtime(routeId, directionId)
        override suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?) =
            delegate.stopArrivals(stopId, routeId, limit)
        override suspend fun stopSearch(query: String) = delegate.stopSearch(query)
        override suspend fun stopNearby(center: io.allbus.core.model.GeoPoint, limit: Int?) =
            delegate.stopNearby(center, limit)
        override suspend fun notices(cursor: Int, pageSize: Int) = delegate.notices(cursor, pageSize)

        val detailCalls get() = delegate.detailCalls
        val arrivalsCalls get() = delegate.arrivalsCalls
    }

    /** 城市视图:委托给同一 FakeBackend,但记录自己的城市。 */
    private class CityView(
        private val delegate: FakeBackend,
        private val city: String?,
    ) : TransitBackend by delegate {
        override val manifest get() = delegate.manifest

        override suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail> {
            delegate.detailCalls++
            val cityTag = city ?: "none"
            return TransitOutcome.Ok(
                RouteDetail(
                    // route 名带城市标记:用于断言我们拿到的确实是本城那份
                    route = RouteSummary(routeId, "线路$cityTag-${routeId.raw}"),
                    directions = listOf(
                        RouteDirection(
                            DirectionId("$cityTag.out"),
                            "去程",
                            stops = listOf(StopOnRoute(StopId("s1"), "站-$cityTag", 0)),
                        ),
                    ),
                ),
            )
        }

        override suspend fun stopArrivals(
            stopId: StopId,
            routeId: RouteId?,
            limit: Int?,
        ): TransitOutcome<StopArrivals> {
            delegate.arrivalsCalls++
            val cityTag = city ?: "none"
            return TransitOutcome.Ok(StopArrivals(StopSummary(stopId, "站-$cityTag"), emptyList()))
        }
    }

    private fun manifest(id: String = "agg", cityParam: String? = "cityId") = fakeManifest(
        id = id,
        capabilities = Capability.entries.toSet(),
        cityParam = cityParam,
    )

    private fun client(
        backends: List<TransitBackend>,
        citySelector: CitySelector? = null,
    ): TransitClient {
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        return TransitClient(
            registry = BackendRegistry(backends, citySelector = citySelector),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            clock = clock,
        )
    }

    // ── SiteId/引用基础 ────────────────────────────────────────────────────────

    @Test
    fun `SiteId_单城市与带城市不相等`() {
        val bare = SiteId(BackendId("agg"))
        val shanghai = SiteId(BackendId("agg"), "034")
        val beijing = SiteId(BackendId("agg"), "010")
        assertNotEquals(bare, shanghai)
        assertNotEquals(shanghai, beijing)
        assertEquals(shanghai, SiteId(BackendId("agg"), "034"))
    }

    // ── 跨城市隔离(核心守护) ─────────────────────────────────────────────────

    @Test
    fun `同raw id跨城市_详情各归各城`() = runTest {
        val agg = CityScopedFake(manifest())
        val c = client(listOf(agg), CitySelector { "034" })

        val shanghai = RouteRef(SiteId(BackendId("agg"), "034"), RouteId("71"))
        val beijing = RouteRef(SiteId(BackendId("agg"), "010"), RouteId("71"))

        val sh = (c.route(shanghai) as TransitOutcome.Ok).value
        val bj = (c.route(beijing) as TransitOutcome.Ok).value
        assertEquals("线路034-71", sh.route.name)
        assertEquals("线路010-71", bj.route.name)
        assertEquals(2, agg.detailCalls) // 两个城市各取一次,未复用对方缓存
    }

    @Test
    fun `同raw id跨城市_缓存不串_同城二次命中`() = runTest {
        val agg = CityScopedFake(manifest())
        val c = client(listOf(agg), CitySelector { "034" })
        val shanghai = RouteRef(SiteId(BackendId("agg"), "034"), RouteId("71"))
        val beijing = RouteRef(SiteId(BackendId("agg"), "010"), RouteId("71"))

        c.route(shanghai)
        c.route(shanghai)
        assertEquals(1, agg.detailCalls) // 同城同线 TTL 内单飞

        c.route(beijing)
        assertEquals(2, agg.detailCalls) // 换城必须重新取,不能命中上海那份
    }

    @Test
    fun `同raw id跨城市_实时各归各城`() = runTest {
        val agg = CityScopedFake(manifest())
        val c = client(listOf(agg), CitySelector { "034" })
        val shStop = StopRef(SiteId(BackendId("agg"), "034"), StopId("s1"))
        val bjStop = StopRef(SiteId(BackendId("agg"), "010"), StopId("s1"))

        c.observeStopArrivals(shStop).test {
            awaitItem() // Loading
            val ready = awaitItem() as Realtime.Ready<StopArrivals>
            assertEquals("站-034", ready.data.stop.name)
            cancelAndIgnoreRemainingEvents()
        }
        c.observeStopArrivals(bjStop).test {
            awaitItem()
            val ready = awaitItem() as Realtime.Ready<StopArrivals>
            assertEquals("站-010", ready.data.stop.name)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ── activeSites 物化 ──────────────────────────────────────────────────────

    @Test
    fun `单城市后端_activeSites_用原实例`() = runTest {
        val single = FakeBackend(fakeManifest(id = "single", capabilities = setOf(Capability.ROUTE_CATALOG)))
        val sites = client(listOf(single)).activeSites().single()
        assertEquals(SiteId(BackendId("single")), sites.site)
        assertSame("单城市后端不应派生视图", single, sites.backend)
    }

    @Test
    fun `聚合型后端_按选择器城市派生视图`() = runTest {
        val agg = CityScopedFake(manifest())
        val sites = client(listOf(agg), CitySelector { "034" }).activeSites().single()
        assertEquals(SiteId(BackendId("agg"), "034"), sites.site)
        assertNotEquals(agg, sites.backend) // 派生视图而非原实例
    }

    @Test
    fun `聚合型后端_选择器返回null_不产出site`() = runTest {
        val agg = CityScopedFake(manifest())
        // 无法确定城市(无定位/未选)→ 宁可不产出,也不拿作者默认城市乱查
        assertTrue(client(listOf(agg), CitySelector { null }).activeSites().isEmpty())
    }

    @Test
    fun `聚合型后端_无选择器_不产出site`() = runTest {
        val agg = CityScopedFake(manifest())
        assertTrue(client(listOf(agg)).activeSites().isEmpty())
    }

    // ── 行 key 含 site ────────────────────────────────────────────────────────

    @Test
    fun `行key_无site时与旧格式一致`() {
        assertEquals("history:route:r1", historyRowKey(HistoryKind.ROUTE, "r1"))
        assertEquals("favorite:stop:s1", favoriteRowKey(FavoriteKind.STOP, "s1"))
        assertEquals("nearby:stop:s1", nearbyStopRowKey(StopId("s1")))
    }

    @Test
    fun `行key_含site时区分城市`() {
        val sh = SiteId(BackendId("agg"), "034")
        val bj = SiteId(BackendId("agg"), "010")
        assertNotEquals(
            historyRowKey(HistoryKind.ROUTE, "71", sh),
            historyRowKey(HistoryKind.ROUTE, "71", bj),
        )
        assertNotEquals(
            favoriteRowKey(FavoriteKind.ROUTE, "71", sh),
            favoriteRowKey(FavoriteKind.ROUTE, "71", bj),
        )
        assertNotEquals(
            nearbyStopRowKey(StopId("s1"), sh),
            nearbyStopRowKey(StopId("s1"), bj),
        )
    }

    // ── PollKey 含 site ───────────────────────────────────────────────────────

    @Test
    fun `轮询键含site_同id不同城市不撞`() {
        val sh = SiteId(BackendId("agg"), "034")
        val bj = SiteId(BackendId("agg"), "010")
        assertNotEquals(
            PollKey.Arrivals(sh, StopId("s1")),
            PollKey.Arrivals(bj, StopId("s1")),
        )
        assertNotEquals(
            PollKey.Realtime(sh, RouteId("71"), DirectionId("d")),
            PollKey.Realtime(bj, RouteId("71"), DirectionId("d")),
        )
        assertNotEquals(
            PollKey.Op(sh, Capability.NOTICES),
            PollKey.Op(bj, Capability.NOTICES),
        )
    }
}
