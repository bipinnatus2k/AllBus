package io.allbus.core.alerting

import io.allbus.core.data.TransitClient
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.Eta
import io.allbus.core.model.Realtime
import io.allbus.core.model.StopArrivals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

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
            val vid = arrival.vehicleId?.raw
            if (vid != null && vid == notified) continue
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
        return AlertDecision.KeepWatching
    }
}

/** 决策 + 决策依据的快照(供通知文案取站名)。 */
data class AlertObservation(
    val decision: AlertDecision,
    val snapshot: StopArrivals?,
)

/**
 * 到站提醒控制器:消费与 UI 同一条缝(docs/architecture.md §8),规则机为纯函数。
 * 自适应节流的调度(WorkManager/前台 Service)由 :app 侧驱动;本类只负责观测与决策。
 */
class ArrivalAlertController(private val transit: TransitClient) {

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(
        rule: AlertRuleEntity,
        armedVehicleId: String?,
    ): Flow<AlertObservation> {
        val stopId = io.allbus.core.model.StopId(rule.stopId)
        val routeId = rule.routeId?.let { io.allbus.core.model.RouteId(it) }
        return transit.observeStopArrivals(stopId, routeId).flatMapLatest { realtime ->
            flowOf(
                when (realtime) {
                    is Realtime.Ready -> AlertObservation(
                        decision = AlertMachine(rule.leadMinutes, armedVehicleId).decide(realtime.data, armedVehicleId),
                        snapshot = realtime.data,
                    )
                    else -> AlertObservation(AlertDecision.KeepWatching, null)
                }
            )
        }
    }
}
