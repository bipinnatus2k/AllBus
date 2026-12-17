package io.allbus.core.alerting

import android.content.Context
import io.allbus.core.data.RouteRef
import io.allbus.core.data.StopRef
import io.allbus.core.data.TransitClient
import io.allbus.core.model.Eta
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitOutcome
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.first

/** 一条通勤推送的最终文案(通知标题 + 正文;正文每行一条线路/公告)。 */
data class CommutePushContent(val title: String, val body: String)

/**
 * 通勤推送的内容组装(工单 14):对每条推送线路取到站、首末班与运营公告,
 * 按任务自身的内容开关拼成一条通知。取数失败的那一项跳过,不让整条推送失败。
 *
 * 运营变动要求「任务开关」与全局 [ServiceChangeSwitch] 同时为开(方案 §3.3 的 AND 关系)。
 * 公告只取作用域命中推送线路/站点的条目,全局公告不进入通勤推送(它属于公告页,不是「我的线路有变动」)。
 */
class CommutePushComposer(
    private val context: Context,
    private val transit: TransitClient,
    private val serviceChangeSwitch: ServiceChangeSwitch,
) {

    suspend fun compose(task: CommuteTask, now: Instant): CommutePushContent? {
        val lines = mutableListOf<String>()
        for (route in task.routes) {
            val parts = buildList {
                if (task.pushArrivals) arrivalText(task, route, now)?.let(::add)
                if (task.pushFirstLast) firstLastText(task, route)?.let(::add)
            }
            // 内容开关开着但取不到数据时仍保留线路名,让「到点了」这件事本身可见
            if (parts.isNotEmpty()) {
                lines += "${route.name} · ${parts.joinToString(" · ")}"
            } else if (task.pushArrivals || task.pushFirstLast) {
                lines += route.name
            }
        }
        if (task.pushServiceChanges && serviceChangeSwitch.enabled().first()) {
            noticeText(task)?.let { lines += it }
        }
        if (lines.isEmpty()) return null
        return CommutePushContent(
            title = context.getString(R.string.commute_push_title, task.stopName),
            body = lines.joinToString("\n"),
        )
    }

    /** 到站信息:取该站该线路的第一条到站。 */
    private suspend fun arrivalText(task: CommuteTask, route: CommuteRoute, now: Instant): String? {
        val stopId = StopId(task.stopId)
        val routeId = RouteId(route.routeId)
        val flow = task.site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId) }
            ?: transit.observeStopArrivals(stopId, routeId)
        val arrivals = (flow.firstSettled() as? Realtime.Ready)?.data ?: return null
        val arrival = arrivals.routes.firstOrNull { it.route.id == routeId }?.arrivals?.firstOrNull()
            ?: return null
        val minutes = arrival.eta.minutesUntil(now) ?: return null
        return if (minutes <= 0) {
            context.getString(R.string.commute_arrival_at_stop)
        } else {
            context.getString(R.string.commute_arrival_minutes, minutes)
        }
    }

    /** 首末班:取该线路第一个带首末班时刻的方向(通勤任务不区分方向)。 */
    private suspend fun firstLastText(task: CommuteTask, route: CommuteRoute): String? {
        val routeId = RouteId(route.routeId)
        val outcome = task.site?.let { transit.route(RouteRef(it, routeId)) } ?: transit.route(routeId)
        val detail = (outcome as? TransitOutcome.Ok)?.value ?: return null
        val direction = detail.directions.firstOrNull { it.firstBus != null || it.lastBus != null }
            ?: return null
        val first = direction.firstBus?.format(CLOCK)
        val last = direction.lastBus?.format(CLOCK)
        if (first == null && last == null) return null
        return context.getString(R.string.commute_first_last, first ?: "--", last ?: "--")
    }

    /** 运营公告:作用域命中推送线路或站点,取最新几条标题。 */
    private suspend fun noticeText(task: CommuteTask): String? {
        val outcome = task.site?.let { transit.notices(it, 0, NOTICE_PAGE_SIZE) }
            ?: transit.notices(0, NOTICE_PAGE_SIZE)
        val page = (outcome as? TransitOutcome.Ok)?.value ?: return null
        val routeIds = task.routes.map { RouteId(it.routeId) }
        val stopId = StopId(task.stopId)
        val titles = page.items
            .filter { notice ->
                // 空 scope 的 matches 恒真(不限定维度),必须先滤掉,否则「全局公告」会被
                // 当成命中推送线路;与 scopes 为空列表(全局公告)两条路径保持一致。
                notice.scopes.filterNot { it.isEmpty }.any { scope ->
                    routeIds.any { scope.matches(routeId = it) } || scope.matches(stopId = stopId)
                }
            }
            .map { it.title }
            .distinct()
            .take(MAX_NOTICE_TITLES)
        if (titles.isEmpty()) return null
        return context.getString(R.string.commute_notice_line, titles.joinToString("、"))
    }

    private fun Eta.minutesUntil(now: Instant): Int? = when (this) {
        is Eta.In -> minutes
        Eta.AtStop -> 0
        is Eta.Scheduled -> Duration.between(now, time).toMinutes()
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        else -> null
    }

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        const val NOTICE_PAGE_SIZE = 20
        const val MAX_NOTICE_TITLES = 2
    }
}
