package io.allbus.core.data

import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.model.Capability
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多站点扇出(docs/multi-backend.md §9.1)。
 * 关键语义:部分失败不拖垮整体、未声明能力静默跳过、**不按名字去重**、覆盖命中优先排序。
 */
class MultiBackendFanoutSpec {

    private val clock = FakeClock()

    private fun backend(
        id: String,
        caps: Set<Capability> = setOf(
            Capability.ROUTE_CATALOG,
            Capability.STOP_SEARCH,
            Capability.STOP_NEARBY,
        ),
        routes: List<RouteSummary> = emptyList(),
        stops: List<StopSummary> = emptyList(),
    ): FakeBackend = FakeBackend(fakeManifest(id = id, capabilities = caps)).also { b ->
        b.catalogHandler = { q ->
            TransitOutcome.Ok(
                if (q.isNullOrBlank()) routes else routes.filter { it.name.contains(q, ignoreCase = true) },
            )
        }
        b.stopSearchHandler = { q -> TransitOutcome.Ok(stops.filter { it.name.contains(q, ignoreCase = true) }) }
        b.nearbyHandler = { _, _ -> TransitOutcome.Ok(stops) }
        // 扇出按 site 走 withConfig?单城市后端直接用原实例,故这里无需 CityScopedBackend
    }

    private fun client(vararg backends: FakeBackend): TransitClient {
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        return TransitClient(
            registry = BackendRegistry(backends.toList()),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            clock = clock,
        )
    }

    private val siteA = SiteId(BackendId("a"))
    private val siteB = SiteId(BackendId("b"))

    @Test
    fun `两后端并发_结果带各自来源`() = runTest {
        val a = backend("a", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("71"), "71路")))
        val b = backend("b", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("71"), "71路")))
        val fanout = client(a, b).searchRoutes("71")
        // 与单后端路径一致:两路都成功
        assertEquals(2, fanout.items.size)
        assertEquals(setOf(siteA, siteB), fanout.routeSites())
        assertFalse(fanout.partiallyFailed)
        assertEquals(null, fanout.errorOrNull())
    }

    @Test
    fun `同名线路不去重_不同后端的71路是两条`() = runTest {
        val route = RouteSummary(io.allbus.core.model.RouteId("71"), "71路")
        val fanout = client(backend("a", routes = listOf(route)), backend("b", routes = listOf(route)))
            .searchRoutes("71")
        // 不去重:同名同 id 的两条都应保留,各带自己的 site
        assertEquals(2, fanout.items.size)
        assertEquals(2, fanout.items.map { it.site }.distinct().size)
    }

    @Test
    fun `一路失败_其它路结果仍返回且标记部分失败`() = runTest {
        val good = backend("good", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("1"), "1路")))
        val bad = backend("bad", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("2"), "2路"))).also {
            it.catalogHandler = { TransitOutcome.Err(TransitError.Network()) }
        }
        val fanout = client(good, bad).searchRoutes("")
        assertEquals(1, fanout.items.size)
        assertEquals("1路", fanout.items.single().summary.name)
        assertTrue("一路失败应标记部分失败", fanout.partiallyFailed)
        assertEquals(1, fanout.failures.size)
        assertEquals(SiteId(BackendId("bad")), fanout.failures.single().site)
        // 有结果时整体不算错误(只有全挂才是错误)
        assertEquals(null, fanout.errorOrNull())
    }

    @Test
    fun `全部失败_整体才是错误`() = runTest {
        val bad1 = backend("bad1").also { it.catalogHandler = { TransitOutcome.Err(TransitError.Network()) } }
        val bad2 = backend("bad2").also { it.catalogHandler = { TransitOutcome.Err(TransitError.Auth()) } }
        val fanout = client(bad1, bad2).searchRoutes("")
        assertTrue(fanout.items.isEmpty())
        assertNotNull(fanout.errorOrNull())
        assertEquals(2, fanout.failures.size)
    }

    @Test
    fun `未声明能力的后端_静默跳过_不算失败`() = runTest {
        val withSearch = backend("with", stops = listOf(StopSummary(io.allbus.core.model.StopId("s1"), "人民广场")))
        val noSearch = backend("without", caps = setOf(Capability.ROUTE_CATALOG))
        val fanout = client(withSearch, noSearch).searchStops("人民")
        assertEquals(1, fanout.items.size)
        assertFalse("跳过不是失败", fanout.partiallyFailed)
        assertEquals(listOf(SiteId(BackendId("without"))), fanout.skipped)
        assertEquals(null, fanout.errorOrNull())
    }

    @Test
    fun `运行时Unsupported_视为不参与而非失败`() = runTest {
        // 声称支持却在运行时返回 Unsupported:不该让用户看到红条
        val lying = backend("lying", stops = emptyList()).also {
            it.stopSearchHandler = { TransitOutcome.Err(TransitError.Unsupported(Capability.STOP_SEARCH)) }
        }
        val ok = backend("ok", stops = listOf(StopSummary(io.allbus.core.model.StopId("s1"), "站")))
        val fanout = client(lying, ok).searchStops("站")
        assertEquals(1, fanout.items.size)
        assertFalse("运行时 Unsupported 不打扰用户", fanout.partiallyFailed)
        assertTrue(fanout.failures.isEmpty())
    }

    @Test
    fun `附近_全局按距离归并_跨后端`() = runTest {
        // 工单 06:无覆盖信息的后端默认不查,测试给双方声明覆盖(origin 落在 near 的 bbox 内)
        val nearBbox = GeoBounds(121.40, 31.18, 121.55, 31.30)
        val near = backend(
            "near",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("n"), "近站", GeoPoint(31.2304, 121.4737))),
        )
        val far = backend(
            "far",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("f"), "远站", GeoPoint(31.3000, 121.5000))),
        )
        near.coverageHandler = BackendCoverage(nearBbox, "上海", CoverageSource.DECLARED)
        far.coverageHandler = BackendCoverage(GeoBounds(121.60, 31.40, 121.70, 31.50), "他城", CoverageSource.DECLARED)
        val origin = GeoPoint(31.2305, 121.4738)
        // 工单 07:远站(约 8km)超出 2km 上限被过滤;给 far 传自定义上限验证双站参与
        val filtered = client(far, near).stopNearbyFanout(origin)
        assertEquals(listOf("近站"), filtered.items.map { it.summary.name })
        // far 的覆盖不含 origin(范围筛选,工单 06):放宽上限也不参与——范围优先于距离
        val widened = client(far, near).stopNearbyFanout(origin, maxDistanceMeters = 10_000.0)
        assertEquals(listOf("近站"), widened.items.map { it.summary.name })
        // 双方覆盖都包含 origin 时,两站都参与(距离升序,far 在后)
        far.coverageHandler = BackendCoverage(nearBbox, "上海", CoverageSource.DECLARED)
        val both = client(far, near).stopNearbyFanout(origin, maxDistanceMeters = 10_000.0)
        assertEquals(listOf("近站", "远站"), both.items.map { it.summary.name })
        assertEquals(listOf(SiteId(BackendId("near")), SiteId(BackendId("far"))), both.items.map { it.site })
    }

    @Test
    fun `附近_limit在全局归并后截断`() = runTest {
        val bbox = GeoBounds(121.40, 31.18, 121.55, 31.30)
        val a = backend(
            "a",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("a1"), "A1", GeoPoint(31.2310, 121.4740))),
        )
        val b = backend(
            "b",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("b1"), "B1", GeoPoint(31.2320, 121.4750))),
        )
        a.coverageHandler = BackendCoverage(bbox, "上海", CoverageSource.DECLARED)
        b.coverageHandler = BackendCoverage(bbox, "上海", CoverageSource.DECLARED)
        val fanout = client(a, b).stopNearbyFanout(GeoPoint(31.2304, 121.4737), limit = 1)
        assertEquals(1, fanout.items.size)
        assertEquals("A1", fanout.items.single().summary.name)
    }

    @Test
    fun `附近_无坐标站点丢弃_距离超限过滤`() = runTest {
        // 工单 07:无坐标 = 无法判定「在附近」,丢弃;超 2km 的过滤(数据层,不依赖插件自律)
        val bbox = GeoBounds(121.40, 31.18, 121.55, 31.30)
        val withPos = backend(
            "pos",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("p"), "有坐标", GeoPoint(31.2304, 121.4737))),
        )
        val farAway = backend(
            "faraway",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("x"), "远处", GeoPoint(31.5000, 121.8000))),
        )
        val noPos = backend(
            "nopos",
            stops = listOf(StopSummary(io.allbus.core.model.StopId("n"), "无坐标")),
        )
        withPos.coverageHandler = BackendCoverage(bbox, "上海", CoverageSource.DECLARED)
        farAway.coverageHandler = BackendCoverage(bbox, "上海", CoverageSource.DECLARED)
        noPos.coverageHandler = BackendCoverage(bbox, "上海", CoverageSource.DECLARED)
        val fanout = client(noPos, farAway, withPos).stopNearbyFanout(GeoPoint(31.2304, 121.4737))
        assertEquals(listOf("有坐标"), fanout.items.map { it.summary.name })
    }

    @Test
    fun `覆盖命中的站点排前面`() = runTest {
        // 上海 bbox;origin 落在其中 → 该站点结果应排在前面
        val shanghai = GeoBounds(121.40, 31.18, 121.55, 31.30)
        val covered = backend("covered", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("c"), "覆盖路")))
            .also { it.coverageHandler = BackendCoverage(shanghai, "上海", CoverageSource.DECLARED) }
        val other = backend("other", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("o"), "其它路")))
        // 设备端顺序:other 在前;覆盖命中应把 covered 提到前面
        val fanout = client(other, covered).searchRoutes("", origin = GeoPoint(31.2304, 121.4737))
        assertEquals("覆盖路", fanout.items.first().summary.name)
    }

    @Test
    fun `无origin_保持后端原序`() = runTest {
        val a = backend("a", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("a"), "A")))
        val b = backend("b", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("b"), "B")))
        val fanout = client(a, b).searchRoutes("")
        assertEquals(listOf("A", "B"), fanout.items.map { it.summary.name })
    }

    @Test
    fun `单来源时sourceLabels返回空`() = runTest {
        val a = backend("a", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("a"), "A")))
        val client = client(a)
        val fanout = client.searchRoutes("")
        val repo = SearchRepository(client)
        assertTrue("单来源不显示标签", repo.sourceLabels(fanout.routeSites()).isEmpty())
    }

    @Test
    fun `多来源时sourceLabels给出后端名`() = runTest {
        val a = backend("a", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("a"), "A")))
        val b = backend("b", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("b"), "B")))
        val client = client(a, b)
        val labels = SearchRepository(client).sourceLabels(client.searchRoutes("").routeSites())
        assertEquals(2, labels.size)
        assertEquals("测试后端", labels[siteA])
        assertEquals("测试后端", labels[siteB])
    }

    @Test
    fun `聚合站点标签优先用城市名`() = runTest {
        val a = backend("a", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("a"), "A")))
            .also { it.coverageHandler = BackendCoverage(null, "上海", CoverageSource.DERIVED) }
        val b = backend("b", routes = listOf(RouteSummary(io.allbus.core.model.RouteId("b"), "B")))
        val client = client(a, b)
        val labels = SearchRepository(client).sourceLabels(client.searchRoutes("").routeSites())
        assertEquals("城市名优先于后端名", "上海", labels[siteA])
    }

    @Test
    fun `空query的站点搜索_不打扰任何后端`() = runTest {
        val a = backend("a", stops = listOf(StopSummary(io.allbus.core.model.StopId("s"), "站")))
        val client = client(a)
        val fanout = SearchRepository(client).searchStops("   ")
        assertTrue(fanout.items.isEmpty())
        assertEquals("空 query 不应发起请求", 0, a.stopSearchCalls)
    }
}
