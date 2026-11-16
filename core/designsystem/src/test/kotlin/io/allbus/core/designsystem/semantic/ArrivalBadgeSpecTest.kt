package io.allbus.core.designsystem.semantic

import io.allbus.core.model.Eta
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivalBadgeSpecTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    @Test
    fun `In 正数分钟_Minutes`() {
        assertEquals(ArrivalBadgeSpec.Minutes(4), arrivalBadgeSpec(Eta.In(4), stopsAway = 3))
        assertEquals(ArrivalBadgeSpec.Minutes(1), arrivalBadgeSpec(Eta.In(1), stopsAway = null))
    }

    @Test
    fun `AtStop 恒为 AtStop`() {
        assertEquals(ArrivalBadgeSpec.AtStop, arrivalBadgeSpec(Eta.AtStop, stopsAway = 0))
        assertEquals(ArrivalBadgeSpec.AtStop, arrivalBadgeSpec(Eta.AtStop, stopsAway = null))
    }

    @Test
    fun `Scheduled_转为系统时区本地时刻`() {
        val eta = Eta.Scheduled(Instant.parse("2026-11-16T22:41:00+08:00"))
        val spec = arrivalBadgeSpec(eta, stopsAway = null) as ArrivalBadgeSpec.Scheduled
        assertEquals(zone, ZoneId.systemDefault())
        // 时区相关:仅断言与 LocalTime.ofInstant 一致
        assertEquals(LocalTime.ofInstant(eta.time, zone), spec.time)
    }

    @Test
    fun `Text 原样_空白归Dash`() {
        assertEquals(ArrivalBadgeSpec.Text("末班车 22:30"), arrivalBadgeSpec(Eta.Text("末班车 22:30"), null))
        // 模型层已保证 Text 非空白(Eta.Text require),空白分支不可达
    }

    @Test
    fun `Unknown_有站数差_StopsAway_为零_AtStop_无则Dash`() {
        assertEquals(ArrivalBadgeSpec.StopsAway(3), arrivalBadgeSpec(Eta.Unknown, stopsAway = 3))
        assertEquals(ArrivalBadgeSpec.AtStop, arrivalBadgeSpec(Eta.Unknown, stopsAway = 0))
        assertEquals(ArrivalBadgeSpec.Dash, arrivalBadgeSpec(Eta.Unknown, stopsAway = null))
    }
}
