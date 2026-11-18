package io.allbus.core.gtfs.time

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 服务日历(docs/gtfs-native.md §17 L5):周掩码+范围+calendar_dates 例外,ingest 时预计算 bitset,O(1) 查询。 */
class ServiceCalendarSpec {

    private fun calendar(): ServiceCalendar {
        val b = ServiceCalendar.builder()
        // 周一至周五,2026-07-01..2026-08-31
        b.addService(
            "WKDY", monday = true, tuesday = true, wednesday = true, thursday = true,
            friday = true, saturday = false, sunday = false,
            start = LocalDate.of(2026, 7, 1), end = LocalDate.of(2026, 8, 31),
        )
        // 仅周六,更短窗口
        b.addService(
            "SAT", monday = false, tuesday = false, wednesday = false, thursday = false,
            friday = false, saturday = true, sunday = false,
            start = LocalDate.of(2026, 7, 4), end = LocalDate.of(2026, 7, 25),
        )
        // 例外:WKDY 在 2026-07-03(周五)停运;WKDY 在 2026-09-01(周二,范围外)加开
        b.addException("WKDY", LocalDate.of(2026, 7, 3), added = false)
        b.addException("WKDY", LocalDate.of(2026, 9, 1), added = true)
        return b.build()
    }

    @Test
    fun `周掩码与范围`() {
        val c = calendar()
        val wed = LocalDate.of(2026, 7, 1) // 周三,范围内
        val sat = LocalDate.of(2026, 7, 4) // 周六
        assertTrue(c.operates("WKDY", wed))
        assertFalse(c.operates("WKDY", sat))
        assertTrue(c.operates("SAT", sat))
        assertFalse(c.operates("SAT", wed))
        // 窗口外:SAT 于 07-25 结束
        assertFalse(c.operates("SAT", LocalDate.of(2026, 8, 1)))
        assertFalse(c.operates("WKDY", LocalDate.of(2026, 6, 30)))
    }

    @Test
    fun `例外_删除与加开`() {
        val c = calendar()
        assertFalse(c.operates("WKDY", LocalDate.of(2026, 7, 3))) // 周五,例外删除
        assertTrue(c.operates("WKDY", LocalDate.of(2026, 9, 1))) // 范围外,例外加开
    }

    @Test
    fun `未知服务_范围外_均不运行`() {
        val c = calendar()
        assertFalse(c.operates("GHOST", LocalDate.of(2026, 7, 1)))
        assertFalse(c.operates("WKDY", LocalDate.of(2020, 1, 1)))
    }

    @Test
    fun `仅calendar_dates的服务_按加开日期运行`() {
        // 真实 feed 常见形态:无 calendar.txt,加开日期即全部运行日(MZK Ełk)
        val b = ServiceCalendar.builder()
        b.addException("D1", LocalDate.of(2026, 11, 18), added = true)
        b.addException("D1", LocalDate.of(2026, 11, 20), added = true)
        b.addException("D2", LocalDate.of(2026, 11, 19), added = true)
        val c = b.build()
        assertTrue(c.operates("D1", LocalDate.of(2026, 11, 18)))
        assertFalse(c.operates("D1", LocalDate.of(2026, 11, 19)))
        assertTrue(c.operates("D1", LocalDate.of(2026, 11, 20)))
        assertTrue(c.operates("D2", LocalDate.of(2026, 11, 19)))
        assertTrue(c.indexOf("D1") >= 0)
        assertTrue(c.indexOf("D2") >= 0)
    }
}
