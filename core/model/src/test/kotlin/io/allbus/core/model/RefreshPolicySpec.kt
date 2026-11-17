package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshPolicySpec {

    @Test
    fun `默认策略参数`() {
        val p = RefreshPolicy()
        assertEquals(15_000L, p.intervalMs)
        assertEquals(10_000L, p.timeoutMs)
    }

    @Test
    fun `指数退避且封顶`() {
        val p = RefreshPolicy(initialBackoffMs = 30_000, maxBackoffMs = 300_000)
        assertEquals(30_000L, p.backoffFor(0))
        assertEquals(60_000L, p.backoffFor(1))
        assertEquals(120_000L, p.backoffFor(2))
        assertEquals(240_000L, p.backoffFor(3))
        assertEquals(300_000L, p.backoffFor(4))
        assertEquals(300_000L, p.backoffFor(10))
    }

    @Test
    fun `极端重试次数不溢出且封顶`() {
        val p = RefreshPolicy(initialBackoffMs = 30_000, maxBackoffMs = 300_000)
        assertEquals(300_000L, p.backoffFor(49))
        assertEquals(300_000L, p.backoffFor(1_000))
        assertEquals(300_000L, p.backoffFor(Int.MAX_VALUE))
        assertTrue(p.backoffFor(63) > 0)
    }

    @Test
    fun `非法参数被拒绝`() {
        assertThrows(IllegalArgumentException::class.java) { RefreshPolicy(intervalMs = 0) }
        assertThrows(IllegalArgumentException::class.java) { RefreshPolicy(maxBackoffMs = 1_000, initialBackoffMs = 2_000) }
        assertThrows(IllegalArgumentException::class.java) { RefreshPolicy(timeoutMs = -1) }
    }
}
