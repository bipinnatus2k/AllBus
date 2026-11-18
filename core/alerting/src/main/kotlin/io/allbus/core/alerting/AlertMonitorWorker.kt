package io.allbus.core.alerting

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AllBusDatabase
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 空闲期粗轮询(docs/architecture.md §10):每 15 分钟醒来一次,
 * 规则窗口内有车(eta<=15min)才拉起前台 Service 细轮询;否则保持后台。
 *
 * WorkManager 周期任务的最小间隔是 15 分钟,这是平台约束;文档里的 2–5 分钟
 * 空闲间隔无法在不常驻前台的情况下保证,以 15 分钟为实际下界。
 */
class AlertMonitorWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params), KoinComponent {

    private val transit: TransitClient by inject()
    private val db: AllBusDatabase by inject()
    private val navigation: AlertNavigation by inject()

    override suspend fun doWork(): Result {
        val rules = db.alertRuleDao().enabledRules().first()
        if (rules.isEmpty()) return Result.success()
        val controller = ArrivalAlertController(transit)
        val approach = AlertCycleGate.mutex.withLock { runCycle(controller, rules) }
        if (approach) {
            // Android 12+ 后台启动 FGS 可能被系统拒绝;失败时本轮仍已发通知,
            // 下一次 15 分钟粗轮询会继续尝试。
            runCatching { startArrivalAlertService(applicationContext) }
        } else {
            stopArrivalAlertService(applicationContext)
        }
        return Result.success()
    }

    private suspend fun runCycle(
        controller: ArrivalAlertController,
        rules: List<io.allbus.core.database.AlertRuleEntity>,
    ): Boolean {
        var approach = false
        for (rule in rules) {
            val observation = controller.observe(rule, rule.lastNotifiedVehicleId).first()
            approach = approach ||
                AlertSchedulerPolicy.modeFor(observation.snapshot) == PollMode.APPROACH_FAST
            when (val decision = observation.decision) {
                is AlertDecision.Notify -> {
                    AlertNotifications.notify(
                        context = applicationContext,
                        ruleId = rule.id,
                        stopName = observation.snapshot?.stop?.name ?: rule.stopId,
                        routeLabel = rule.routeId
                            ?: applicationContext.getString(R.string.alert_default_route),
                        minutes = decision.minutes,
                        contentIntent = navigation.contentIntent(applicationContext, rule),
                    )
                    db.alertRuleDao().upsert(rule.copy(lastNotifiedVehicleId = decision.vehicleId))
                }
                AlertDecision.Rearm ->
                    db.alertRuleDao().upsert(rule.copy(lastNotifiedVehicleId = null))
                AlertDecision.KeepWatching -> Unit
            }
        }
        return approach
    }

    companion object {
        private const val UNIQUE_NAME = "arrival-alert-monitor"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<AlertMonitorWorker>(15, TimeUnit.MINUTES).build(),
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}
