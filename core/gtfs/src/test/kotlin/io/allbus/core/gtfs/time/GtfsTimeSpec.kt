package io.allbus.core.gtfs.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** GTFS 服务日时间(docs/gtfs-native.md §7):HH:mm:ss 可 >24h(跨夜);DST 走 ZoneId。 */
class GtfsTimeSpec {

    @Test
    fun `正常时刻`() {
        assertEquals(30600, GtfsTime.seconds("08:30:00"))
    }

    @Test
    fun `缺前导零_宽容`() {
        assertEquals(30600, GtfsTime.seconds("8:30:00"))
    }

    @Test
    fun `跨夜时刻_超86400`() {
        assertEquals(90600, GtfsTime.seconds("25:10:00"))
    }

    @Test
    fun `非法值_null`() {
        assertNull(GtfsTime.seconds(""))
        assertNull(GtfsTime.seconds("bad"))
        assertNull(GtfsTime.seconds("08:30"))
        assertNull(GtfsTime.seconds("08:30:00:00"))
    }

    @Test
    fun `秒转Instant_正常时区`() {
        val instant = GtfsTime.instant(LocalDate.of(2026, 7, 1), 30600, ZoneId.of("America/New_York"))
        assertEquals(Instant.parse("2026-07-01T12:30:00Z"), instant) // EDT -4
    }

    @Test
    fun `跨夜归一_D加1`() {
        val instant = GtfsTime.instant(LocalDate.of(2026, 7, 1), 90600, ZoneId.of("America/New_York"))
        assertEquals(Instant.parse("2026-07-02T05:10:00Z"), instant) // 07-02 01:10 EDT
    }

    @Test
    fun `DST春 Forward_服务日23小时`() {
        // 2026-03-08 美东夏令时开始;服务日 25:10 = 03-09 01:10 EST(-5)
        val instant = GtfsTime.instant(LocalDate.of(2026, 3, 8), 90600, ZoneId.of("America/New_York"))
        assertEquals(Instant.parse("2026-03-09T06:10:00Z"), instant)
    }
}
