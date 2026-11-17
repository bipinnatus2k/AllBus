package io.allbus.core.backend

import io.allbus.core.model.DirectionId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionAssemblerSpec {

    private val assembler = DirectionAssembler()

    private fun meta(id: String) = DirectionMeta(DirectionId(id), "方向$id", fare = "2 元")

    private fun stopsOf(prefix: String) = (0..2).map { StopOnRoute(io.allbus.core.model.StopId("$prefix-$it"), "站$it", it) }

    @Test
    fun `逐方向并行合成_顺序保持`() = runTest {
        val metas = listOf(meta("d-out"), meta("d-in"))
        val out = assembler.assemble(metas) { d ->
            TransitOutcome.Ok(stopsOf(d.raw))
        }
        val directions = out.getOrNull()!!
        assertEquals(2, directions.size)
        assertEquals("d-out", directions[0].id.raw)
        assertEquals("2 元", directions[0].fare)
        assertEquals(3, directions[0].stops.size)
        assertEquals(0, directions[0].stops[0].seq)
    }

    @Test
    fun `任一方向失败_归一透传首个Err`() = runTest {
        val metas = listOf(meta("d-out"), meta("d-in"), meta("d-extra"))
        val err = assembler.assemble(metas) { d ->
            if (d.raw == "d-in") TransitOutcome.Err(TransitError.Network()) else TransitOutcome.Ok(stopsOf(d.raw))
        }.errorOrNull()
        assertTrue(err is TransitError.Network)
    }

    @Test
    fun `fetchStops抛异常_归一为可重试Network`() = runTest {
        val err = assembler.assemble(listOf(meta("d"))) {
            throw IllegalStateException("adapter boom")
        }.errorOrNull()
        assertTrue(err is TransitError.Network)
        assertTrue(err!!.message!!.contains("adapter boom"))
    }

    @Test
    fun `空方向列表_合法空`() = runTest {
        val out = assembler.assemble(emptyList()) { TransitOutcome.Ok(emptyList()) }
        assertTrue(out.getOrNull()!!.isEmpty())
    }
}
