package io.allbus.core.data

import kotlin.time.Duration.Companion.milliseconds
import app.cash.turbine.test
import io.allbus.core.model.Capability
import io.allbus.core.model.Realtime
import io.allbus.core.model.RefreshPolicy
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.testing.FakeClock
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PollEngineSpec {

    private val clock = FakeClock()
    private val engine = PollEngine(clock)
    private val key = PollKey.Arrivals(StopId("s-1"))
    private val policy = RefreshPolicy(intervalMs = 10_000, initialBackoffMs = 30_000, jitterMs = 0)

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
            awaitItem(); awaitItem()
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
            awaitItem(); awaitItem() // Loading, Ready(1)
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
            awaitItem(); awaitItem() // Loading, Ready(1)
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
    fun `last在连续失败间保留`() = runTest {
        var n = 0
        engine.observe(policy, key) {
            n++
            when (n) {
                1 -> TransitOutcome.Ok(7)
                else -> TransitOutcome.Err(TransitError.Network())
            }
        }.test {
            awaitItem(); awaitItem()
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
