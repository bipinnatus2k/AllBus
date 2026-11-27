package io.allbus.core.data

import io.allbus.core.backend.BackendCoverage
import io.allbus.core.backend.BackendId
import io.allbus.core.backend.BackendState
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.CoverageSource
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.backend.Scope
import io.allbus.core.model.Capability
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.GeoPoint
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖元数据采样(docs/multi-backend.md §6.4/§8):来源优先级 = 声明 > 派生 > UNKNOWN。
 * 经设置页实际消费的入口([TransitClient.backendStates] → `Active.coverage`)验证,不另设查询方法。
 */
class CoveragesSpec {

    private val clock = FakeClock()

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

    private val elkBounds = GeoBounds(minLon = 22.30, minLat = 53.78, maxLon = 22.42, maxLat = 53.86)

    private fun backend(
        id: String,
        scope: Scope = Scope(),
        coverage: BackendCoverage? = null,
        protocol: String = "allbus.transit/1",
    ) = FakeBackend(
        fakeManifest(id = id, capabilities = setOf(Capability.ROUTE_CATALOG), scope = scope, protocol = protocol),
    ).also { it.coverageHandler = coverage }

    /** 设置页消费的唯一入口。 */
    private suspend fun activeCoverages(c: TransitClient): List<Pair<BackendId, BackendCoverage?>> =
        c.backendStates().filterIsInstance<BackendState.Active>().map { it.manifest.id to it.coverage }

    private suspend fun singleCoverage(c: TransitClient): BackendCoverage =
        activeCoverages(c).single().second!!

    @Test
    fun `无声明无派生_UNKNOWN_且bounds为空`() = runTest {
        val cov = singleCoverage(client(backend("bare")))
        assertEquals(CoverageSource.UNKNOWN, cov.source)
        assertNull(cov.bounds)
        assertEquals("测试后端", cov.cityLabel) // 回退 manifest.name
    }

    @Test
    fun `声明bounds_优先于派生_来源DECLARED`() = runTest {
        val derived = BackendCoverage(
            bounds = GeoBounds(minLon = 14.10, minLat = 49.00, maxLon = 24.15, maxLat = 54.84),
            cityLabel = "某机构",
            source = CoverageSource.DERIVED,
        )
        val claim = backend("declared", scope = Scope(city = "埃乌克", bounds = elkBounds), coverage = derived)
        val cov = singleCoverage(client(claim))
        assertEquals(CoverageSource.DECLARED, cov.source)
        assertEquals(elkBounds, cov.bounds) // 作者显式值覆盖派生值
        assertEquals("埃乌克", cov.cityLabel) // scope.city 优先于机构名
    }

    @Test
    fun `无声明_采纳派生_来源与label保留`() = runTest {
        val derived = BackendCoverage(
            bounds = elkBounds,
            cityLabel = "MZK Ełk",
            source = CoverageSource.DERIVED,
        )
        val cov = singleCoverage(client(backend("derived", coverage = derived)))
        assertEquals(CoverageSource.DERIVED, cov.source)
        assertEquals(elkBounds, cov.bounds)
        assertEquals("MZK Ełk", cov.cityLabel)
    }

    @Test
    fun `已禁用后端_不出现在覆盖列表`() = runTest {
        val good = backend("good")
        val disabled = backend("stale", protocol = "allbus.transit/2")
        val c = client(good, disabled)
        assertEquals(listOf(BackendId("good")), activeCoverages(c).map { it.first })
        assertTrue(c.backendStates().any { it is BackendState.Disabled })
    }

    @Test
    fun `声明与派生都缺_bounds为空_来源UNKNOWN`() = runTest {
        // GTFS 未就绪:reporter 返回 null → 不给"零覆盖"假象
        val cov = singleCoverage(client(backend("preparing")))
        assertNull(cov.bounds)
        assertEquals(CoverageSource.UNKNOWN, cov.source)
    }

    @Test
    fun `覆盖contains与实际定位点一致`() = runTest {
        val bounds = singleCoverage(client(backend("declared", scope = Scope(bounds = elkBounds)))).bounds!!
        assertTrue(bounds.contains(GeoPoint(53.82, 22.36)))
    }
}
