package io.allbus.feature.home

import androidx.annotation.StringRes
import java.time.LocalTime

/** 首页顶部分段:出行 / 附近(设计稿 Home View Switch;历史面板已从首页移除,Q-d)。 */
enum class HomeTab {
    TRAVEL,
    NEARBY,
    ;

    companion object {
        val Default: HomeTab = TRAVEL

        /** 分段控件下标 → 页签;越界回落默认页签,避免索引异常打断首页。 */
        fun fromIndex(index: Int): HomeTab = entries.getOrElse(index) { Default }
    }
}

/** 时段问候分档(纯枚举 + 资源映射,便于单测)。 */
enum class Greeting {
    MORNING,
    AFTERNOON,
    EVENING,
}

@get:StringRes
val Greeting.labelRes: Int
    get() = when (this) {
        Greeting.MORNING -> R.string.home_greeting_morning
        Greeting.AFTERNOON -> R.string.home_greeting_afternoon
        Greeting.EVENING -> R.string.home_greeting_evening
    }

/** 当前时间 → 问候分档:05–11 早上,12–17 下午,其余晚上。 */
fun greetingFor(hour: Int): Greeting = when (hour) {
    in 5..11 -> Greeting.MORNING
    in 12..17 -> Greeting.AFTERNOON
    else -> Greeting.EVENING
}

/**
 * Q-a 到站双指标文案片段:时间 + 站距并排。
 * 两值齐备才拼、缺一显一、都缺时 [joined] 为 null(由 UI 回退「暂无实时」);
 * 拼接分隔符是单个空格,不含中间圆点。
 */
data class RealtimeDualText(
    val eta: String? = null,
    val stops: String? = null,
) {
    val isEmpty: Boolean get() = eta == null && stops == null

    fun joined(separator: String = " "): String? =
        listOfNotNull(eta, stops).joinToString(separator).takeIf { it.isNotEmpty() }
}

/** 空白片段归一为 null(避免出现半个分隔符或空文案)。 */
fun realtimeDualText(etaText: String?, stopsText: String?): RealtimeDualText = RealtimeDualText(
    eta = etaText?.takeIf { it.isNotBlank() },
    stops = stopsText?.takeIf { it.isNotBlank() },
)

/** 当前时刻是否在方向首末班内;跨午夜班次(末班 < 首班)按「晚于首班或早于末班」判定。 */
fun isServiceOpen(now: LocalTime, firstBus: LocalTime, lastBus: LocalTime): Boolean =
    if (firstBus <= lastBus) {
        now >= firstBus && now <= lastBus
    } else {
        now >= firstBus || now <= lastBus
    }
