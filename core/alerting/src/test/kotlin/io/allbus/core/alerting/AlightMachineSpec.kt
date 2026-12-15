package io.allbus.core.alerting

import org.junit.Assert.assertEquals
import org.junit.Test

class AlightMachineSpec {

    private fun machine(
        mode: AlightTriggerMode = AlightTriggerMode.STOPS,
        stops: Int = 2,
        minutes: Int = 3,
    ) = AlightMachine(mode = mode, stopThreshold = stops, minuteThreshold = minutes)

    private fun decide(
        machine: AlightMachine,
        seen: Boolean = true,
        stopsAway: Int? = 3,
        minutes: Int? = 5,
        msSinceLastSeen: Long = 0L,
    ) = machine.decide(seen, stopsAway, minutes, msSinceLastSeen)

    @Test
    fun `按站数_未到阈值继续跟踪`() {
        assertEquals(AlightDecision.Continue, decide(machine(), stopsAway = 3))
    }

    @Test
    fun `按站数_达到阈值提醒`() {
        assertEquals(AlightDecision.Notify(2, 5), decide(machine(), stopsAway = 2))
        assertEquals(AlightDecision.Notify(1, 5), decide(machine(), stopsAway = 1))
    }

    @Test
    fun `按站数_到下车站立即提醒`() {
        assertEquals(AlightDecision.Notify(0, 5), decide(machine(), stopsAway = 0))
    }

    @Test
    fun `按时间_未到阈值继续跟踪`() {
        assertEquals(
            AlightDecision.Continue,
            decide(machine(mode = AlightTriggerMode.TIME), minutes = 4),
        )
    }

    @Test
    fun `按时间_达到阈值提醒`() {
        assertEquals(
            AlightDecision.Notify(3, 3),
            decide(machine(mode = AlightTriggerMode.TIME), minutes = 3),
        )
    }

    @Test
    fun `任一条件_站数满足时间不满足也提醒`() {
        assertEquals(
            AlightDecision.Notify(1, 8),
            decide(machine(mode = AlightTriggerMode.EITHER), stopsAway = 1, minutes = 8),
        )
    }

    @Test
    fun `任一条件_时间满足站数不满足也提醒`() {
        assertEquals(
            AlightDecision.Notify(6, 2),
            decide(machine(mode = AlightTriggerMode.EITHER), stopsAway = 6, minutes = 2),
        )
    }

    @Test
    fun `任一条件_两个都不满足继续跟踪`() {
        assertEquals(
            AlightDecision.Continue,
            decide(machine(mode = AlightTriggerMode.EITHER), stopsAway = 6, minutes = 8),
        )
    }

    @Test
    fun `条件数据缺失_继续跟踪而非误提醒`() {
        // 按站数的规则拿不到站数、按时间的规则拿不到预计时间
        assertEquals(AlightDecision.Continue, decide(machine(), stopsAway = null))
        assertEquals(
            AlightDecision.Continue,
            decide(machine(mode = AlightTriggerMode.TIME), minutes = null),
        )
    }

    @Test
    fun `车辆消失未超时_继续跟踪`() {
        assertEquals(
            AlightDecision.Continue,
            decide(machine(), seen = false, stopsAway = null, minutes = null, msSinceLastSeen = 9 * 60 * 1000L),
        )
    }

    @Test
    fun `车辆消失超时_结束跟踪`() {
        assertEquals(
            AlightDecision.Finish,
            decide(machine(), seen = false, stopsAway = null, minutes = null, msSinceLastSeen = 10 * 60 * 1000L),
        )
    }

    @Test
    fun `车辆已过下车站_结束跟踪`() {
        assertEquals(AlightDecision.Finish, decide(machine(), stopsAway = -1))
    }

    @Test
    fun `看到车时不受消失超时影响`() {
        assertEquals(
            AlightDecision.Continue,
            decide(machine(), seen = true, stopsAway = 5, msSinceLastSeen = 60 * 60 * 1000L),
        )
    }
}
