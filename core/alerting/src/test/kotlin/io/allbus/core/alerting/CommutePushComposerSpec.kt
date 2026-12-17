package io.allbus.core.alerting

import android.content.Context
import io.allbus.core.backend.CapabilityResolver
import io.allbus.core.backend.RouteDetailCache
import io.allbus.core.data.BackendRegistry
import io.allbus.core.data.PollEngine
import io.allbus.core.data.RealtimeOrchestrator
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.Page
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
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

/** 通勤推送内容组装:内容开关 AND 语义、取数失败跳过、文案拼接与全局公告过滤(工单 14 补测)。 */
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

    // ── 工单 14 补测:到站/首末班文案、任务开关 AND、取数失败不崩 ────────────────

    private fun arrivalsBackend(): FakeBackend {
        val backend = FakeBackend(
            fakeManifest(
                id = "fake.commute24",
                capabilities = setOf(Capability.NOTICES, Capability.STOP_ARRIVALS, Capability.ROUTE_DETAIL),
            ),
        )
        backend.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, "科技园总站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(RouteId("r-1"), "B737"),
                            arrivals = listOf(Arrival(eta = Eta.In(3))),
                        ),
                    ),
                ),
            )
        }
        backend.detailHandler = { routeId ->
            TransitOutcome.Ok(
                RouteDetail(
                    route = RouteSummary(routeId, "B737"),
                    directions = listOf(
                        RouteDirection(
                            id = DirectionId("d1"),
                            name = "上行",
                            firstBus = java.time.LocalTime.of(6, 30),
                            lastBus = java.time.LocalTime.of(22, 30),
                            stops = listOf(StopOnRoute(io.allbus.core.model.StopId("s-1"), "科技园总站", 0)),
                        ),
                    ),
                ),
            )
        }
        return backend
    }

    @Test
    fun `到站与首末班开_文案拼接与任务开关关闭跳过`() = runTest {
        val backend = arrivalsBackend()
        val composer = CommutePushComposer(context, client(backend), ServiceChangeSwitch { flowOf(true) })
        val now = Instant.parse("2026-12-16T00:00:00Z")

        // 三项全开(无公告命中时公告行自然缺省):标题=站点·通勤推送,正文含到站分钟与首末班
        val full = composer.compose(
            task().copy(pushArrivals = true, pushFirstLast = true, pushServiceChanges = false),
            now,
        )
        val content = requireNotNull(full)
        // 文案走资源:Robolectric 默认 locale 为英文(标题 “ · Commute”、到站 “in 3 min”、
        // 首末班 “First/last …”),不断言具体语言措辞,只断言结构(站点名 + 线路名 + 时刻)。
        assertTrue(content.title.startsWith("科技园总站"))
        assertTrue(content.body.contains("B737"))
        assertTrue(content.body.contains("06:30"))
        assertTrue(content.body.contains("22:30"))

        // 任务开关关(仅到站开、首末班关):不出现首末班片段(英文 locale 下为 “First/last”)
        val arrivalsOnly = requireNotNull(
            composer.compose(
                task().copy(pushArrivals = true, pushFirstLast = false, pushServiceChanges = false),
                now,
            ),
        )
        assertFalse(arrivalsOnly.body.contains("First/last"))
        assertFalse(arrivalsOnly.body.contains("首末班"))

        // 任务开关关(仅运营变动开、实际无命中公告):组不出内容返回 null,不伪造
        val backend2 = arrivalsBackend()
        backend2.noticesHandler = { _, _ -> TransitOutcome.Ok(Page(emptyList<Notice>())) }
        val composer2 = CommutePushComposer(context, client(backend2), ServiceChangeSwitch { flowOf(true) })
        assertNull(
            composer2.compose(
                task().copy(pushArrivals = false, pushFirstLast = false, pushServiceChanges = true),
                now,
            ),
        )
    }

    @Test
    fun `取数失败跳过不崩_无数据保留线路名`() = runTest {
        val backend = arrivalsBackend()
        backend.arrivalsHandler = { _, _, _ -> TransitOutcome.Err(TransitError.Network()) }
        backend.detailHandler = { _ -> TransitOutcome.Err(TransitError.Network()) }
        val composer = CommutePushComposer(context, client(backend), ServiceChangeSwitch { flowOf(true) })
        val now = Instant.parse("2026-12-16T00:00:00Z")

        // 内容开关开但取数失败:保留线路名(「到点了」本身可见),不抛异常
        val content = composer.compose(
            task().copy(pushArrivals = true, pushFirstLast = true, pushServiceChanges = false),
            now,
        )
        assertEquals("B737", requireNotNull(content).body)
    }
}
