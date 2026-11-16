package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitErrorSpec {

    @Test
    fun `可重试分类_Network 与 Backend 可重试`() {
        assertTrue(TransitError.Network().retryable)
        assertTrue(TransitError.Backend("upstream-broken").retryable)
        assertFalse(TransitError.Auth().retryable)
        assertFalse(TransitError.Parse("bad").retryable)
        assertFalse(TransitError.Empty.retryable)
        assertFalse(TransitError.Unsupported(Capability.NOTICES).retryable)
    }

    @Test
    fun `retryAfterMs 只允许出现在 Network 与 Backend 上`() {
        assertNull(TransitError.Auth().retryAfterMs)
        assertNull(TransitError.Parse().retryAfterMs)
        assertNull(TransitError.Empty.retryAfterMs)
        assertNull(TransitError.Unsupported(Capability.STOP_SEARCH).retryAfterMs)
        assertEquals(30_000L, TransitError.Network(retryAfterMs = 30_000).retryAfterMs)
        assertEquals(30_000L, TransitError.Backend("x", retryAfterMs = 30_000).retryAfterMs)
    }

    @Test
    fun `消息透传`() {
        assertEquals("key rejected", TransitError.Auth("key rejected").message)
        assertNull(TransitError.Empty.message)
    }
}
