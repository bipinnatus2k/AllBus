package io.allbus.core.alerting

import io.allbus.core.model.StopArrivals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

/**
 * 「跑一轮」的唯一实现(工单 12:此前 AlertMonitorWorker 与 ArrivalAlertService 各一份,
 * Service 侧多记录的 latestSnapshot/retryableFailure 已并入结果)。
 *
 * 通知经 [notify] 回调留在消费侧(Worker/Service 各自提供 Context 与深链);
 * armed 状态写入由本类统一走 [AlertRuleRepository]。
 * 调用方须持有 [AlertCycleGate.mutex](两处消费不并发,与旧实现同一把全局闸门)。
 */
class AlertRound(
    private val controller: ArrivalAlertController,
    private val rules: AlertRuleRepository,
    private val notify: suspend (rule: AlertRule, decision: AlertDecision.Notify, stopName: String?) -> Unit,
) {

    /** 一轮观测的产出:是否进入预警窗口、是否有可重试失败(调用方据此决定轮询节奏)。 */
    data class Outcome(
        val approach: Boolean,
        val retryableFailure: Boolean,
    )

    suspend fun runOnce(): Outcome {
        val active = rules.enabledRules().first()
        var approach = false
        var retryableFailure = false
        for (rule in active) {
            val observation = controller.observe(rule, rule.lastNotifiedVehicleId).first()
            retryableFailure = retryableFailure || observation.error?.retryable == true
            approach = approach ||
                AlertSchedulerPolicy.modeFor(observation.snapshot) == PollMode.APPROACH_FAST
            when (val decision = observation.decision) {
                is AlertDecision.Notify -> {
                    // 站名只取本规则的快照(旧实现跨规则累积 latestSnapshot,会串别的站的站名);
                    // null → 退回规则里的 stopId
                    notify(rule, decision, observation.snapshot?.stop?.name)
                    rules.markNotified(rule.id, decision.vehicleId)
                }
                AlertDecision.Rearm -> rules.markNotified(rule.id, null)
                AlertDecision.KeepWatching -> Unit
            }
        }
        return Outcome(approach, retryableFailure)
    }
}
