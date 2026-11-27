package io.allbus.core.alerting

import io.allbus.core.data.StopRef
import io.allbus.core.data.TransitClient
import io.allbus.core.data.observeStopArrivals
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.Eta
import io.allbus.core.model.Realtime
import io.allbus.core.model.StopArrivals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

/** 提醒规则机的纯函数内核(JVM 虚拟时间测试覆盖,docs/architecture.md §10)。 */
sealed interface AlertDecision {
    /** 继续观测,不发通知。 */
    data object KeepWatching : AlertDecision

    /** 触发通知:该车 eta 已进入提前量窗口且未提醒过。 */
    data class Notify(val vehicleId: String?, val minutes: Int) : AlertDecision

    /** 该车已到站/过窗:重置提醒(armed → 等下一辆)。 */
    data object Rearm : AlertDecision
}

data class AlertMachine(
    val leadMinutes: Int,
    val notifiedVehicleId: String?,
) {
    /**
     * 观测一次到站快照,产出决策。状态转移:
     * armed(busId=null/他车) → 某车 eta≤lead 且 id≠已通知 → Notify(busId) → notified(busId)
     * → 该车到站(AtStop 已提醒后消失/过窗) → re-arm。
     * [ruleNotifiedVehicleId] 为持久化的 armed 状态(防进程重启重复提醒)。
     */
    fun decide(
        arrivals: StopArrivals,
        ruleNotifiedVehicleId: String?,
    ): AlertDecision {
        val notified = ruleNotifiedVehicleId ?: notifiedVehicleId
        val candidates = arrivals.routes.flatMap { it.arrivals }
        // 已通知车辆仍在列表且 eta>0:保持安静直到它进站/消失
        val notifiedStillVisible = notified != null && candidates.any { it.vehicleId?.raw == notified }
        if (notifiedStillVisible) {
            val notifiedArrival = candidates.first { it.vehicleId?.raw == notified }
            // 已提醒的车到站了 → 重置
            if (notifiedArrival.eta is Eta.AtStop) return AlertDecision.Rearm
            return AlertDecision.KeepWatching
        }
        // 找第一辆 eta 进入窗口的车(AtStop 视作 0 分钟)
        for (arrival in candidates) {
            // 无车辆 id 的行无法去重,跳过以免每轮重复通知(文案行/无 id 后端)
            val vid = arrival.vehicleId?.raw ?: continue
            if (vid == notified) continue
            val eta = arrival.eta
            val minutes = when (eta) {
                is Eta.In -> eta.minutes
                Eta.AtStop -> 0
                else -> null
            }
            if (minutes != null && minutes <= leadMinutes) {
                return AlertDecision.Notify(vehicleId = vid, minutes = minutes)
            }
        }
        // 已通知车辆消失(到站/过窗)且窗口内没有替代车辆 → 重置,等下一辆
        return if (notified != null) AlertDecision.Rearm else AlertDecision.KeepWatching
    }
}

/** 决策 + 决策依据的快照(供通知文案取站名);error 非空表示本轮取数失败。 */
data class AlertObservation(
    val decision: AlertDecision,
    val snapshot: StopArrivals?,
    val error: io.allbus.core.model.TransitError? = null,
)

/**
 * 到站提醒控制器:消费与 UI 同一条缝(docs/architecture.md §8),规则机为纯函数。
 * 自适应节流的调度(WorkManager/前台 Service)由 :app 侧驱动;本类只负责观测与决策。
 */
class ArrivalAlertController(private val transit: TransitClient) {

    /**
     * 只产出可决策的观测:首帧 [Realtime.Loading] 被过滤,空/错误状态各自产出一条终态观测。
     * 调用方 `first()` 时因此不会误消费 Loading 而错过真正的 Ready。
     */
    fun observe(
        rule: AlertRuleEntity,
        armedVehicleId: String?,
    ): Flow<AlertObservation> {
        val stopId = io.allbus.core.model.StopId(rule.stopId)
        val routeId = rule.routeId?.let { io.allbus.core.model.RouteId(it) }
        // 规则自带站点(docs/multi-backend.md §10.1):跨后端/跨城市的同 id 站不会观测错。
        // 旧规则(两列为 NULL)→ site=null → 主站点兜底,不违反不变量 A。
        val site = io.allbus.core.data.SiteId.of(rule.backendId, rule.cityId)
        val arrivals = site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId) }
            ?: transit.observeStopArrivals(stopId, routeId)
        return arrivals.mapNotNull { realtime ->
            observationFor(rule, armedVehicleId, realtime)
        }
    }

    private fun observationFor(
        rule: AlertRuleEntity,
        armedVehicleId: String?,
        realtime: Realtime<StopArrivals>,
    ): AlertObservation? = when (realtime) {
        is Realtime.Ready -> AlertObservation(
            decision = AlertMachine(rule.leadMinutes, armedVehicleId).decide(realtime.data, armedVehicleId),
            snapshot = realtime.data,
        )
        Realtime.Loading -> null
        // 空/错误不基于旧数据发提醒;产出一条终态观测让调用方结束本次等待
        Realtime.Empty -> AlertObservation(AlertDecision.KeepWatching, null)
        is Realtime.Error -> AlertObservation(AlertDecision.KeepWatching, null, realtime.error)
    }
}
