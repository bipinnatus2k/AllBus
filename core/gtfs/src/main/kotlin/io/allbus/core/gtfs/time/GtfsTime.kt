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
        // 手写索引扫描,不做 split/substring(每行 arrival/departure 两次,大 feed 百万级调用)
        val first = hhmmss.indexOf(':')
        if (first <= 0) return null
        val second = hhmmss.indexOf(':', first + 1)
        if (second <= first + 1 || second >= hhmmss.lastIndex) return null
        if (hhmmss.indexOf(':', second + 1) >= 0) return null
        val h = parseIntRange(hhmmss, 0, first) ?: return null
        val m = parseIntRange(hhmmss, first + 1, second) ?: return null
        val s = parseIntRange(hhmmss, second + 1, hhmmss.length) ?: return null
        val negative = h < 0 || m < 0 || s < 0
        val outOfRange = m >= 70 || s >= 70
        if (negative || outOfRange) return null
        return h * 3600 + m * 60 + s
    }

    /** 十进制整数(允许 +/- 前导符号;空串/非数字/超 9 位 → null);不分配子串。 */
    private fun parseIntRange(s: String, start: Int, end: Int): Int? {
        var i = start
        if (i >= end) return null
        var negative = false
        when (s[i]) {
            '-' -> {
                negative = true
                i++
            }

            '+' -> i++
        }
        if (i >= end || end - i > 9) return null
        var value = 0
        while (i < end) {
            val c = s[i]
            if (c !in '0'..'9') return null
            value = value * 10 + (c - '0')
            i++
        }
        return if (negative) -value else value
    }

    /** 服务日 + 当日秒数(可 >86400)→ 绝对时刻;DST 由 ZoneId 处理(服务日可 23/25 小时)。 */
    fun instant(serviceDay: LocalDate, seconds: Int, zone: ZoneId): Instant {
        val dayStart = serviceDay.atStartOfDay(zone).toInstant()
        return dayStart.plusSeconds(seconds.toLong())
    }
}
