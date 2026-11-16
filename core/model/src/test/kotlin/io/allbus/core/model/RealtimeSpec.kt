package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RealtimeSpec {

    @Test
    fun `dataOrNull_Ready 取 data_Error 取 last_其余 null`() {
        assertEquals(1, (Realtime.Ready<Int>(1, fetchedAtMs = 100L) as Realtime<Int>).dataOrNull)
        assertEquals(1, (Realtime.Error<Int>(TransitError.Network(), last = 1) as Realtime<Int>).dataOrNull)
        assertNull((Realtime.Loading as Realtime<Int>).dataOrNull)
        assertNull((Realtime.Empty as Realtime<Int>).dataOrNull)
        assertNull((Realtime.Error<Int>(TransitError.Network()) as Realtime<Int>).dataOrNull)
    }

    @Test
    fun `Ready 默认非刷新态`() {
        val ready = Realtime.Ready(1, fetchedAtMs = 0L)
        assertEquals(false, ready.refreshing)
    }
}
