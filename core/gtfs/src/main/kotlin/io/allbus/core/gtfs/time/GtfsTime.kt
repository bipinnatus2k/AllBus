package io.allbus.core.gtfs.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * GTFS 服务日时间(docs/gtfs-native.md §7):GTFS 的时刻以「服务日 + 当日秒数」表达,
 * 可超过 24h(跨夜班次 25:10 = 次日 01:10);DST 由 ZoneId 归一——服务日可只有 23/25 小时。
 */
object GtfsTime {

    /** "HH:mm:ss"(宽容缺前导零)→ 当日秒数;可 >86400;结构非法 → null。 */
    fun seconds(hhmmss: String): Int? {
        val parts = hhmmss.split(':')
        if (parts.size != 3) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val s = parts[2].toIntOrNull() ?: return null
        val negative = h < 0 || m < 0 || s < 0
        val outOfRange = m >= 70 || s >= 70
        if (negative || outOfRange) return null
        return h * 3600 + m * 60 + s
    }

    /** 服务日 + 当日秒数(可 >86400)→ 绝对时刻;DST 由 ZoneId 处理(服务日可 23/25 小时)。 */
    fun instant(serviceDay: LocalDate, seconds: Int, zone: ZoneId): Instant {
        val dayStart = serviceDay.atStartOfDay(zone).toInstant()
        return dayStart.plusSeconds(seconds.toLong())
    }
}
