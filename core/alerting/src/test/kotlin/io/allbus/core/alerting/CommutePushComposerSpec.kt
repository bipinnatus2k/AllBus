package io.allbus.core.alerting

import android.content.Context
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.Page
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.FakeClock
import io.allbus.core.testing.fakeManifest
import java.time.Instant
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 通勤推送内容组装:作用域过滤(全局公告/空 scope 不进推送)与运营变动开关的 AND 语义。 */
@RunWith(RobolectricTestRunner::class)
class CommutePushComposerSpec {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val clock = FakeClock()

    private fun client(backend: FakeBackend): TransitClient {
        val detailCache = RouteDetailCache(clock)
        val poller = PollEngine(clock)
        return TransitClient(
            registry = BackendRegistry(listOf(backend)),
            orchestrator = RealtimeOrchestrator(CapabilityResolver(detailCache), poller, clock),
            detailCache = detailCache,
            poller = poller,
            clock = clock,
        )
    }

    private fun backend(): FakeBackend = FakeBackend(
        fakeManifest(id = "fake.commute", capabilities = setOf(Capability.NOTICES)),
    )

    private fun task() = CommuteTask(
        id = 1,
        stopId = "s-1",
        stopName = "科技园总站",
        routes = listOf(CommuteRoute("r-1", "B737")),
        hour = 8,
        minute = 0,
        pushArrivals = false,
        pushFirstLast = false,
        pushServiceChanges = true,
    )

    @Test
    fun `公告只取命中线路作用域的_全局与空scope都不进推送`() = runTest {
        val backend = backend()
        backend.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    items = listOf(
                        Notice(id = "global-empty", title = "全局公告-空列表", body = "忽略"),
                        Notice(id = "global-empty-scope", title = "全局公告-空scope", body = "忽略", scopes = listOf(NoticeScope())),
                        Notice(
                            id = "scoped",
                            title = "1路调整走向",
                            body = "忽略",
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("r-1")))),
                        ),
                    ),
                ),
            )
        }
        val composer = CommutePushComposer(context, client(backend), ServiceChangeSwitch { flowOf(true) })

        val content = composer.compose(task(), Instant.parse("2026-12-16T00:00:00Z"))

        val body = requireNotNull(content).body
        assertTrue(body.contains("1路调整走向"))
        assertFalse("全局公告(空列表)不应进入通勤推送", body.contains("全局公告-空列表"))
        assertFalse("全局公告(空 scope)不应进入通勤推送", body.contains("全局公告-空scope"))
    }

    @Test
    fun `运营变动全局开关关闭_不带公告内容`() = runTest {
        val backend = backend()
        backend.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    items = listOf(
                        Notice(
                            id = "scoped",
                            title = "1路调整走向",
                            body = "忽略",
                            scopes = listOf(NoticeScope(routeIds = setOf(RouteId("r-1")))),
                        ),
                    ),
                ),
            )
        }
        val composer = CommutePushComposer(context, client(backend), ServiceChangeSwitch { flowOf(false) })

        assertNull("只剩运营变动内容且全局开关关闭时应不推送", composer.compose(task(), Instant.parse("2026-12-16T00:00:00Z")))
    }

    @Test
    fun `站点作用域公告命中_也进推送`() = runTest {
        val backend = backend()
        backend.noticesHandler = { _, _ ->
            TransitOutcome.Ok(
                Page(
                    items = listOf(
                        Notice(
                            id = "stop-scoped",
                            title = "科技园总站临时改停",
                            body = "忽略",
                            scopes = listOf(NoticeScope(stopIds = setOf(io.allbus.core.model.StopId("s-1")))),
                        ),
                    ),
                ),
            )
        }
        val composer = CommutePushComposer(context, client(backend), ServiceChangeSwitch { flowOf(true) })

        val body = requireNotNull(composer.compose(task(), Instant.parse("2026-12-16T00:00:00Z"))).body

        assertEquals(1, body.lines().size)
        assertTrue(body.contains("科技园总站临时改停"))
    }
}
