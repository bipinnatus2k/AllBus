package io.allbus.core.data

import io.allbus.core.model.Capability
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRepositorySpec {

    @Test
    fun `按名称与长名大小写不敏感过滤`() = runTest {
        val backend = FakeBackend(fakeManifest(capabilities = setOf(Capability.ROUTE_CATALOG)))
        backend.catalogHandler = {
            TransitOutcome.Ok(
                listOf(
                    RouteSummary(RouteId("r-101"), "1路", longName = "1路 火车站—科技园"),
                    RouteSummary(RouteId("r-104"), "BRT-1", longName = "BRT-1 快线 火车站—机场路口"),
                ),
            )
        }
        val clock = FakeClock()
        val detailCache = io.allbus.core.backend.RouteDetailCache(clock)
        val client = TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = RealtimeOrchestrator(io.allbus.core.backend.CapabilityResolver(detailCache), PollEngine(clock), clock),
            detailCache = detailCache,
            poller = PollEngine(clock),
            clock = clock,
        )
        val repo = SearchRepository(client)

        assertEquals(2, repo.searchRoutes("").getOrNull()!!.size) // 空 = 全量
        assertEquals(1, repo.searchRoutes("1路").getOrNull()!!.size)
        assertEquals(1, repo.searchRoutes("brt").getOrNull()!!.size) // 大小写不敏感
        assertEquals(1, repo.searchRoutes("机场路口").getOrNull()!!.size) // longName 命中
        assertTrue(repo.searchRoutes("不存在").getOrNull()!!.isEmpty())
    }
}
