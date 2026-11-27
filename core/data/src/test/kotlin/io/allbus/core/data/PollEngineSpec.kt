package io.allbus.core.data

import app.cash.turbine.test
import io.allbus.core.model.Capability
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeClock
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PollEngineSpec {

    private val clock = FakeClock()
    private val engine = PollEngine(clock)
    private val site = SiteId(io.allbus.core.backend.BackendId("poll.test"))
    private val key = PollKey.Arrivals(site, StopId("s-1"))
    private val policy = RefreshPolicy(intervalMs = 10_000, initialBackoffMs = 30_000, jitterMs = 0)

    @Test
    fun `PollKey用结构化相等_不透明id含分隔符不碰撞`() {
        val a = PollKey.Arrivals(site, StopId("a:b"), RouteId("c"))
        val b = PollKey.Arrivals(site, StopId("a"), RouteId("b:c"))
        assertNotEquals(a, b)
    }

    @Test
    fun `收集即立即首拉_Loading到Ready_间隔后下一拉`() = runTest {
        var fetches = 0
        engine.observe(policy, key) {
            fetches++
            TransitOutcome.Ok(fetches)
        }.test {
            assertEquals(Realtime.Loading, awaitItem())
            val ready = awaitItem() as Realtime.Ready<Int>
            assertEquals(1, ready.data)
            assertEquals(1, fetches)
            this@runTest.advanceTimeBy(10_000.milliseconds)
            val ready2 = awaitItem() as Realtime.Ready<Int>
            assertEquals(2, ready2.data)
            assertEquals(2, fetches)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `可重试失败_Error带last_按指数退避重试`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            when (n) {
                1 -> TransitOutcome.Ok(1)
                2 -> TransitOutcome.Err(TransitError.Network())
                else -> TransitOutcome.Ok(2)
            }
        }.test {
            awaitItem() // Loading
            assertEquals(1, (awaitItem() as Realtime.Ready<Int>).data)
            this@runTest.advanceTimeBy(10_000.milliseconds)
            val err = awaitItem() as Realtime.Error<Int>
            assertTrue(err.error is TransitError.Network)
            assertEquals(1, err.last) // 保留最近一次 Ready 数据
            this@runTest.advanceTimeBy(30_000.milliseconds) // initialBackoff
            assertEquals(2, (awaitItem() as Realtime.Ready<Int>).data)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `RetryAfterMs被尊重_退避期内不发新拉取`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            when (n) {
                1 -> TransitOutcome.Ok(1)
                2 -> TransitOutcome.Err(TransitError.Network(retryAfterMs = 45_000))
                else -> TransitOutcome.Ok(2)
            }
        }.test {
            awaitItem()
            awaitItem()
            this@runTest.advanceTimeBy(10_000.milliseconds)
            awaitItem() // Error
            this@runTest.advanceTimeBy(30_000.milliseconds)
            expectNoEvents() // Retry-After 45s > 已过 30s
            this@runTest.advanceTimeBy(15_000.milliseconds)
            assertEquals(2, (awaitItem() as Realtime.Ready<Int>).data)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `不可重试失败_发一次终态后暂停_手动刷新唤醒`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            if (n <= 2) TransitOutcome.Ok(n) else TransitOutcome.Err(TransitError.Unsupported(Capability.STOP_ARRIVALS))
        }.test {
            awaitItem()
            awaitItem() // Loading, Ready(1)
            this@runTest.advanceTimeBy(10_000.milliseconds)
            awaitItem() // Ready(2)
            this@runTest.advanceTimeBy(10_000.milliseconds)
            awaitItem() // Error(Unsupported, last=2)
            this@runTest.advanceTimeBy(1_000_000.milliseconds)
            expectNoEvents() // 暂停:不自动重拉
            engine.refresh(key)
            // 有旧数据 → 先以旧数据过渡刷新态,再重拉
            val overlay = awaitItem() as Realtime.Ready<Int>
            assertTrue(overlay.refreshing)
            val retryErr = awaitItem() as Realtime.Error<Int>
            assertTrue(retryErr.error is TransitError.Unsupported)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ErrEmpty映射为RealtimeEmpty状态`() = runTest {
        engine.observe(policy, key) { TransitOutcome.Err(TransitError.Empty) }.test {
            assertEquals(Realtime.Loading, awaitItem())
            assertEquals(Realtime.Empty, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Ok空列表为Ready非Empty_此刻暂无`() = runTest {
        engine.observe(policy, key) { TransitOutcome.Ok(emptyList<Int>()) }.test {
            awaitItem()
            val ready = awaitItem() as Realtime.Ready<List<Int>>
            assertTrue(ready.data.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Ready期手动刷新_旧数据打底refreshing态_立即重拉`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            TransitOutcome.Ok(n)
        }.test {
            awaitItem()
            awaitItem() // Loading, Ready(1)
            engine.refresh(key)
            val overlay = awaitItem() as Realtime.Ready<Int>
            assertTrue(overlay.refreshing)
            assertEquals(1, overlay.data)
            val fresh = awaitItem() as Realtime.Ready<Int>
            assertEquals(2, fresh.data)
            assertEquals(false, fresh.refreshing)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `取数中收到刷新_完成后立即再拉一次`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            if (n == 1) {
                launch { engine.refresh(key) } // 取数在途时请求刷新
                kotlinx.coroutines.delay(5_000) // 虚拟时间:慢取数
            }
            TransitOutcome.Ok(n)
        }.test {
            awaitItem() // Loading
            awaitItem() // Ready(1)(取数完成后)
            // in-flight refresh → 立即第二拉
            val overlay = awaitItem() as Realtime.Ready<Int>
            assertTrue(overlay.refreshing)
            val second = awaitItem() as Realtime.Ready<Int>
            assertEquals(2, second.data)
            assertEquals(false, second.refreshing)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `取消收集_轮询停止`() = runTest {
        var fetches = 0
        val job = launch {
            engine.observe(policy, key) {
                fetches++
                TransitOutcome.Ok(1)
            }.collect { }
        }
        runCurrent()
        this@runTest.advanceTimeBy(25_000.milliseconds)
        assertEquals(3, fetches) // 立即 + 10s + 20s
        job.cancel()
        this@runTest.advanceTimeBy(600_000.milliseconds)
        assertEquals(3, fetches) // 不再轮询
    }

    @Test
    fun `手动刷新成功取数后_退避重置为初始值`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            when (n) {
                1, 5 -> TransitOutcome.Ok(1)
                else -> TransitOutcome.Err(TransitError.Network())
            }
        }.test {
            awaitItem()
            awaitItem() // Loading, Ready(1)
            this@runTest.advanceTimeBy(10_000.milliseconds)
            awaitItem() // Error1, 退避 30s
            this@runTest.advanceTimeBy(30_000.milliseconds)
            awaitItem() // Error2, 退避 60s
            engine.refresh(key)
            val overlay = awaitItem() as Realtime.Ready<Int>
            assertTrue(overlay.refreshing)
            awaitItem() // Error3(立即取数)
            // 重置后退避应为 30s;若未重置会是 120s
            this@runTest.advanceTimeBy(30_000.milliseconds)
            val fresh = awaitItem() as Realtime.Ready<Int>
            assertEquals(1, fresh.data)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ErrEmpty清空last_后续错误不再携带收班前数据`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            when (n) {
                1 -> TransitOutcome.Ok(7)
                2 -> TransitOutcome.Err(TransitError.Empty)
                else -> TransitOutcome.Err(TransitError.Network())
            }
        }.test {
            awaitItem()
            awaitItem()
            this@runTest.advanceTimeBy(10_000.milliseconds)
            assertEquals(Realtime.Empty, awaitItem())
            engine.refresh(key)
            assertEquals(Realtime.Loading, awaitItem()) // last 已清空,重新进入加载态
            val err = awaitItem() as Realtime.Error<Int>
            assertNull(err.last)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `fetch抛异常_归一为可重试Error并继续轮询`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            if (n == 1) throw IllegalStateException("adapter bug") else TransitOutcome.Ok(2)
        }.test {
            awaitItem() // Loading
            val err = awaitItem() as Realtime.Error<Int>
            assertTrue(err.error is TransitError.Backend)
            assertEquals("engine_exception", (err.error as TransitError.Backend).code)
            this@runTest.advanceTimeBy(30_000.milliseconds)
            assertEquals(Realtime.Loading, awaitItem()) // 无旧数据,重入加载态
            assertEquals(2, (awaitItem() as Realtime.Ready<Int>).data)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `取数并发受闸门限制_慢取数时后到者排队不齐射`() = runTest {
        val gated = PollEngine(clock, maxConcurrentFetches = 1)
        val otherKey = PollKey.Arrivals(site, StopId("s-2"))
        val starts = mutableListOf<Long>()
        val completes = mutableListOf<Long>()
        val jobA = launch {
            gated.observe(policy, key) {
                starts += testScheduler.currentTime
                kotlinx.coroutines.delay(5_000)
                completes += testScheduler.currentTime
                TransitOutcome.Ok(1)
            }.collect { }
        }
        val jobB = launch {
            gated.observe(policy, otherKey) {
                starts += testScheduler.currentTime
                kotlinx.coroutines.delay(5_000)
                completes += testScheduler.currentTime
                TransitOutcome.Ok(1)
            }.collect { }
        }
        runCurrent()
        // 闸门=1:先到者占住取数,后到者不得并发齐射
        assertEquals(1, starts.size)
        advanceTimeBy(3_000.milliseconds)
        assertEquals(1, starts.size) // 第一个仍在取数,第二个仍排队
        advanceTimeBy(3_000.milliseconds) // 第一个 5s 完成,第二个才放行
        assertEquals(2, starts.size)
        assertTrue(starts[1] >= completes[0])
        jobA.cancel()
        jobB.cancel()
    }

    @Test
    fun `闸门默认宽裕_既有轮询节奏不受影响`() = runTest {
        // 默认 4 并发:同屏 6 行里 4 个立即取数,2 个排队,但常规 1-2 屏行为与无闸门一致
        var fetches = 0
        engine.observe(policy, key) {
            fetches++
            TransitOutcome.Ok(1)
        }.test {
            awaitItem()
            awaitItem()
            assertEquals(1, fetches)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `last在连续失败间保留`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            when (n) {
                1 -> TransitOutcome.Ok(7)
                else -> TransitOutcome.Err(TransitError.Network())
            }
        }.test {
            awaitItem()
            awaitItem()
            this@runTest.advanceTimeBy(10_000.milliseconds)
            val err1 = awaitItem() as Realtime.Error<Int>
            assertEquals(7, err1.last)
            this@runTest.advanceTimeBy(60_000.milliseconds) // 30s 退避
            this@runTest.advanceTimeBy(120_000.milliseconds) // 60s→120s 退避
            val err2 = awaitItem() as Realtime.Error<Int>
            assertEquals(7, err2.last) // 跨多次失败仍保留旧数据
            cancelAndIgnoreRemainingEvents()
        }
    }
}
