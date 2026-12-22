package io.allbus.feature.alert

import io.allbus.core.alerting.CommuteRepeat
import io.allbus.core.alerting.CommuteRoute
import io.allbus.core.alerting.CommuteTask
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.SiteId
import java.util.Locale

/** 新建通勤任务的默认时刻(设计稿「推送时间」右侧取值未取到,取常见通勤时刻 08:00)。 */
internal const val DEFAULT_COMMUTE_HOUR = 8
internal const val DEFAULT_COMMUTE_MINUTE = 0

/** 任务摘要的时刻部分:`HH:mm`(补零)。 */
fun formatCommuteTime(hour: Int, minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

/** 任务摘要的重复标签资源(文案由界面用资源拼,不在纯逻辑里写死语言)。 */
fun commuteRepeatLabelRes(repeat: CommuteRepeat): Int = when (repeat) {
    CommuteRepeat.DAILY -> R.string.commute_repeat_daily
    CommuteRepeat.WEEKDAYS -> R.string.commute_repeat_weekdays
    CommuteRepeat.ONCE -> R.string.commute_repeat_once
}

/** 编辑页「重复」分段的顺序与标签(每天/工作日/仅一次,照设计稿)。 */
internal val CommuteRepeatOrder: List<CommuteRepeat> = listOf(
    CommuteRepeat.DAILY,
    CommuteRepeat.WEEKDAYS,
    CommuteRepeat.ONCE,
)

/** 可选关注站点(编辑页从收藏流里取站点条目;线路条目不在此列)。 */
fun favoritesToCommuteStops(entries: List<FavoriteEntry>): List<FavoriteEntry> =
    entries.filter { it.type == FavoriteKind.STOP }

/** 可选关注线路(收藏流里的线路条目 → 推送线路)。 */
fun favoritesToCommuteRoutes(entries: List<FavoriteEntry>): List<CommuteRoute> =
    entries.filter { it.type == FavoriteKind.ROUTE }
        .map { CommuteRoute(routeId = it.refId, name = it.name) }

/**
 * 草稿站点为空时绑定首个收藏站点(设计稿编辑页不再展示推送站点选择);
 * 已有站点或无收藏站点时原样返回,由界面保留校验提示。
 */
fun CommuteTaskDraft.bindDefaultStop(favoriteStops: List<FavoriteEntry>): CommuteTaskDraft {
    if (!stopId.isNullOrBlank() && !stopName.isNullOrBlank()) return this
    if (stopId.isNullOrBlank()) {
        val first = favoriteStops.firstOrNull() ?: return this
        return copy(stopId = first.refId, stopName = first.name, site = first.site)
    }
    val matched = favoriteStops.firstOrNull { it.refId == stopId } ?: return this
    return copy(stopName = matched.name, site = site ?: matched.site)
}

/**
 * 编辑页草稿(纯状态,可单测)。
 *
 * [base] 是原任务:编辑时保留 id 与 [CommuteTask.lastTriggeredAtMs],不重置已触发状态。
 * 新建默认:08:00 / 工作日 / 启用 / 三项内容默认开,站点与线路待选。
 */
data class CommuteTaskDraft(
    val id: Long = 0,
    val lastTriggeredAtMs: Long? = null,
    val stopId: String? = null,
    val stopName: String? = null,
    val site: SiteId? = null,
    val routes: List<CommuteRoute> = emptyList(),
    val hour: Int = DEFAULT_COMMUTE_HOUR,
    val minute: Int = DEFAULT_COMMUTE_MINUTE,
    val repeat: CommuteRepeat = CommuteRepeat.WEEKDAYS,
    val pushArrivals: Boolean = true,
    val pushFirstLast: Boolean = true,
    val pushServiceChanges: Boolean = true,
    val enabled: Boolean = true,
) {
    /** 是否可保存:至少选一个站点与一条线路(否则保存按钮禁用并说明)。 */
    val canSave: Boolean get() = !stopId.isNullOrBlank() && !stopName.isNullOrBlank() && routes.isNotEmpty()

    /** 折叠成领域任务(校验通过才调用):保留 id/lastTriggeredAtMs —— 编辑不重置触发状态。 */
    fun toTask(): CommuteTask = CommuteTask(
        id = id,
        site = site,
        stopId = requireNotNull(stopId),
        stopName = requireNotNull(stopName),
        routes = routes,
        hour = hour.coerceIn(0, 23),
        minute = minute.coerceIn(0, 59),
        repeat = repeat,
        pushArrivals = pushArrivals,
        pushFirstLast = pushFirstLast,
        pushServiceChanges = pushServiceChanges,
        enabled = enabled,
        lastTriggeredAtMs = lastTriggeredAtMs,
    )

    companion object {
        /** 新建草稿(默认值见类注释)。 */
        fun create() = CommuteTaskDraft()

        /** 编辑已有任务:逐项带入,尤其保留 lastTriggeredAtMs。 */
        fun fromTask(task: CommuteTask) = CommuteTaskDraft(
            id = task.id,
            lastTriggeredAtMs = task.lastTriggeredAtMs,
            stopId = task.stopId,
            stopName = task.stopName,
            site = task.site,
            routes = task.routes,
            hour = task.hour,
            minute = task.minute,
            repeat = task.repeat,
            pushArrivals = task.pushArrivals,
            pushFirstLast = task.pushFirstLast,
            pushServiceChanges = task.pushServiceChanges,
            enabled = task.enabled,
        )
    }
}
