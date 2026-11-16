package io.allbus.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitOutcomeSpec {

    @Test
    fun `fold 分派 Ok 与 Err`() {
        assertEquals(1, (TransitOutcome.Ok(1) as TransitOutcome<Int>).fold({ it }, { -1 }))
        assertEquals(-1, (TransitOutcome.Err(TransitError.Empty) as TransitOutcome<Int>).fold({ it }, { -1 }))
    }

    @Test
    fun `map 变换 Ok,保持 Err`() {
        val ok: TransitOutcome<Int> = TransitOutcome.Ok(2)
        assertEquals("2", ok.map { it.toString() }.getOrNull())

        val err: TransitOutcome<Int> = TransitOutcome.Err(TransitError.Auth())
        assertEquals(TransitError.Auth(), err.map { it.toString() }.errorOrNull())
    }

    @Test
    fun `flatMap 链式,Err 短路`() {
        val ok: TransitOutcome<Int> = TransitOutcome.Ok(2)
        val chained = ok.flatMap { TransitOutcome.Ok(it * 2) }
        assertEquals(4, chained.getOrNull())

        val err: TransitOutcome<Int> = TransitOutcome.Err(TransitError.Network())
        assertTrue(err.flatMap { TransitOutcome.Ok(9) }.errorOrNull() is TransitError.Network)
    }

    @Test
    fun `onErr 观察错误且不改值`() {
        var seen: TransitError? = null
        val err: TransitOutcome<Int> = TransitOutcome.Err(TransitError.Parse("bad"))
        err.onErr { seen = it }
        assertTrue(seen is TransitError.Parse)

        seen = null
        val ok: TransitOutcome<Int> = TransitOutcome.Ok(1)
        ok.onErr { seen = it }
        assertNull(seen)
        assertEquals(1, ok.getOrNull())
    }

    @Test
    fun `Err 可作为任意泛型`() {
        val nothing: TransitOutcome<Nothing> = TransitOutcome.Err(TransitError.Empty)
        val int: TransitOutcome<Int> = nothing
        assertNull(int.getOrNull())
    }
}
