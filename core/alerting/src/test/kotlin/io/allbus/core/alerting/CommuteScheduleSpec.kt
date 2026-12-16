package io.allbus.core.alerting

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommuteScheduleSpec {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(text: String): ZonedDateTime = LocalDateTime.parse(text).atZone(zone)

    private fun task(
        hour: Int = 9,
        minute: Int = 0,
        repeat: CommuteRepeat = CommuteRepeat.DAILY,
        enabled: Boolean = true,
        lastTriggeredAtMs: Long? = null,
    ) = CommuteTask(
        id = 1,
        stopId = "s-1",
        stopName = "科技园总站",
        routes = listOf(CommuteRoute("r-1", "B737")),
        hour = hour,
        minute = minute,
        repeat = repeat,
        enabled = enabled,
        lastTriggeredAtMs = lastTriggeredAtMs,
    )

    private fun next(task: CommuteTask, now: ZonedDateTime): ZonedDateTime? =
        CommuteSchedule.nextTriggerAt(task, now.toInstant(), zone)?.atZone(zone)

    @Test
    fun `每天_今天时刻未到_取今天`() {
        val now = at("2026-12-16T08:00")
        assertEquals(at("2026-12-16T09:00"), next(task(), now))
    }

    @Test
    fun `每天_今天时刻已过_取明天`() {
        val now = at("2026-12-16T10:00")
        assertEquals(at("2026-12-17T09:00"), next(task(), now))
    }

    @Test
    fun `每天_正好在触发时刻_取下一天`() {
        val now = at("2026-12-16T09:00")
        assertEquals(at("2026-12-17T09:00"), next(task(), now))
    }

    @Test
    fun `工作日_周二取当天`() {
        val now = at("2026-12-15T08:00")
        assertEquals(at("2026-12-15T09:00"), next(task(repeat = CommuteRepeat.WEEKDAYS), now))
    }

    @Test
    fun `工作日_周五错过当天_跳到下周一`() {
        val now = at("2026-12-18T10:00")
        assertEquals(at("2026-12-21T09:00"), next(task(repeat = CommuteRepeat.WEEKDAYS), now))
    }

    @Test
    fun `工作日_周六_跳到下周一`() {
        val now = at("2026-12-19T10:00")
        assertEquals(at("2026-12-21T09:00"), next(task(repeat = CommuteRepeat.WEEKDAYS), now))
    }

    @Test
    fun `仅一次_今天时刻未到_取今天`() {
        val now = at("2026-12-16T08:00")
        assertEquals(at("2026-12-16T09:00"), next(task(repeat = CommuteRepeat.ONCE), now))
    }

    @Test
    fun `仅一次_今天时刻已过_取明天`() {
        val now = at("2026-12-16T10:00")
        assertEquals(at("2026-12-17T09:00"), next(task(repeat = CommuteRepeat.ONCE), now))
    }

    @Test
    fun `仅一次_已触发过_没有下一次`() {
        val now = at("2026-12-16T10:00")
        assertNull(next(task(repeat = CommuteRepeat.ONCE, lastTriggeredAtMs = now.toInstant().toEpochMilli()), now))
    }

    @Test
    fun `未启用_没有下一次`() {
        assertNull(next(task(enabled = false), at("2026-12-16T08:00")))
    }

    @Test
    fun `时刻非法_没有下一次`() {
        assertNull(next(task(hour = 24), at("2026-12-16T08:00")))
        assertNull(next(task(minute = 60), at("2026-12-16T08:00")))
    }

    @Test
    fun `跨午夜_取次日凌晨`() {
        val now = at("2026-12-16T23:50")
        assertEquals(at("2026-12-17T00:10"), next(task(hour = 0, minute = 10), now))
    }

    @Test
    fun `工作日_跨午夜后落在周末_顺延到周一`() {
        // 2026-12-19 是周六 00:10(从周五深夜跨过来),顺延到周一 00:10
        val now = at("2026-12-18T23:50")
        assertEquals(
            at("2026-12-21T00:10"),
            next(task(hour = 0, minute = 10, repeat = CommuteRepeat.WEEKDAYS), now),
        )
    }

    @Test
    fun `同一天已触发_应跳过`() {
        val now = at("2026-12-16T09:01")
        val last = at("2026-12-16T09:00").toInstant().toEpochMilli()
        assertTrue(CommuteSchedule.alreadyTriggered(task(lastTriggeredAtMs = last), now.toInstant(), zone))
    }

    @Test
    fun `前一天触发过_不应跳过`() {
        val now = at("2026-12-16T09:01")
        val last = at("2026-12-15T09:00").toInstant().toEpochMilli()
        assertFalse(CommuteSchedule.alreadyTriggered(task(lastTriggeredAtMs = last), now.toInstant(), zone))
    }

    @Test
    fun `仅一次_触发过就跳过_与日期无关`() {
        val now = at("2026-12-16T09:01")
        val last = at("2026-12-14T09:00").toInstant().toEpochMilli()
        assertTrue(
            CommuteSchedule.alreadyTriggered(
                task(repeat = CommuteRepeat.ONCE, lastTriggeredAtMs = last),
                now.toInstant(),
                zone,
            ),
        )
    }

    @Test
    fun `从未触发_不跳过`() {
        assertFalse(CommuteSchedule.alreadyTriggered(task(), at("2026-12-16T09:01").toInstant(), zone))
    }

    @Test
    fun `迟到在容忍窗内_不算过期`() {
        val trigger = at("2026-12-16T09:00").toInstant().toEpochMilli()
        val now = at("2026-12-16T09:25").toInstant()
        assertFalse(CommuteSchedule.isStale(trigger, now))
    }

    @Test
    fun `迟到超容忍窗_算过期`() {
        val trigger = at("2026-12-16T09:00").toInstant().toEpochMilli()
        val now = at("2026-12-16T10:00").toInstant()
        assertTrue(CommuteSchedule.isStale(trigger, now))
    }

    @Test
    fun `迟到正好等于容忍窗_不算过期`() {
        val trigger = at("2026-12-16T09:00").toInstant().toEpochMilli()
        val now = at("2026-12-16T09:30").toInstant()
        assertFalse(CommuteSchedule.isStale(trigger, now))
    }
}
