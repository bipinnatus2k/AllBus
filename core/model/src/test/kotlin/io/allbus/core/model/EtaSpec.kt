package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

class EtaSpec {

    @Test
    fun `In 的分钟数必须为正,0 语义由 AtStop 承担`() {
        assertThrows(IllegalArgumentException::class.java) { Eta.In(0) }
        assertThrows(IllegalArgumentException::class.java) { Eta.In(-3) }
        assertEquals(Eta.In(4), Eta.In(4))
    }

    @Test
    fun `Text 不能为空白`() {
        assertThrows(IllegalArgumentException::class.java) { Eta.Text(" ") }
        assertEquals("末班车 22:30", Eta.Text("末班车 22:30").raw)
    }

    @Test
    fun `AtStop 与 Unknown 是单例语义`() {
        assertEquals(Eta.AtStop, Eta.AtStop)
        assertEquals(Eta.Unknown, Eta.Unknown)
    }

    @Test
    fun `Scheduled 携带时刻`() {
        val t = Instant.parse("2026-11-16T08:35:00Z")
        assertEquals(t, Eta.Scheduled(t).time)
    }
}
