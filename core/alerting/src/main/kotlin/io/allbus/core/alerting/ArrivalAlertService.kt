package io.allbus.core.alerting

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AllBusDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import org.koin.android.ext.android.inject

/**
 * 前台 Service(dataSync):细粒度轮询的「跟随班车」消费者(docs/architecture.md §10)。
 * 决策经 [ArrivalAlertController](与 UI 同一条缝);节流经 [AlertSchedulerPolicy]。
 * 生命周期:启用中的规则为空/无车且无网络错误时自动 stopSelf;approach 窗口内 45s、可重试错误 60s。
 */
class ArrivalAlertService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val transit: TransitClient by inject()
    private val db: AllBusDatabase by inject()
    private val navigation: AlertNavigation by inject()
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(FOREGROUND_ID, buildForegroundNotification())
        // 重复 startForegroundService(设置页每次进入/Worker 再次拉起)不得叠加轮询循环
        if (loopJob?.isActive != true) {
            loopJob = scope.launch { runAlertLoop() }
        }
        return START_STICKY
    }

    private suspend fun runAlertLoop() {
        val controller = ArrivalAlertController(transit)
        while (kotlin.coroutines.coroutineContext.isActive) {
            val rules = db.alertRuleDao().enabledRules().first()
            if (rules.isEmpty()) {
                stopSelf()
                return
            }
            val (approach, retryableFailure) = AlertCycleGate.mutex.withLock {
                runCycle(controller, rules)
            }
            // 空闲期不占用前台:交给 AlertMonitorWorker 的 15 分钟粗轮询;
            // 但可重试网络错误不是「空闲」,留在前台按短间隔重试,避免错过 5 分钟窗口。
            if (!approach && !retryableFailure) {
                stopSelf()
                return
            }
            delay(if (approach) 45_000L else 60_000L)
        }
    }

    private data class CycleResult(val approach: Boolean, val retryableFailure: Boolean)

    private suspend fun runCycle(
        controller: ArrivalAlertController,
        rules: List<io.allbus.core.database.AlertRuleEntity>,
    ): CycleResult {
        var latestSnapshot: io.allbus.core.model.StopArrivals? = null
        var approach = false
        var retryableFailure = false
        for (rule in rules) {
            val observation = controller.observe(rule, rule.lastNotifiedVehicleId).first()
            latestSnapshot = observation.snapshot ?: latestSnapshot
            retryableFailure = retryableFailure || observation.error?.retryable == true
            approach = approach ||
                AlertSchedulerPolicy.modeFor(observation.snapshot) == PollMode.APPROACH_FAST
            when (val decision = observation.decision) {
                is AlertDecision.Notify -> {
                    AlertNotifications.notify(
                        context = this,
                        ruleId = rule.id,
                        stopName = latestSnapshot?.stop?.name ?: rule.stopId,
                        routeLabel = rule.routeId ?: getString(R.string.alert_default_route),
                        minutes = decision.minutes,
                        contentIntent = navigation.contentIntent(this, rule),
                    )
                    db.alertRuleDao().upsert(rule.copy(lastNotifiedVehicleId = decision.vehicleId))
                }
                AlertDecision.Rearm ->
                    db.alertRuleDao().upsert(rule.copy(lastNotifiedVehicleId = null))
                AlertDecision.KeepWatching -> Unit
            }
        }
        return CycleResult(approach, retryableFailure)
    }

    private fun buildForegroundNotification(): android.app.Notification {
        AlertNotifications.ensureChannel(this)
        return androidx.core.app.NotificationCompat.Builder(this, AlertNotifications.CHANNEL_ID)
            .setContentTitle(getString(R.string.alert_foreground_title))
            .setSmallIcon(android.R.drawable.ic_dialog_info) // 占位:P9 换应用图标
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val FOREGROUND_ID = 42
    }
}

/** 供 :app 启动跟随轮询(API 26+ 前台 Service;低版本普通 startService)。 */
fun startArrivalAlertService(context: Context) {
    val intent = Intent(context, ArrivalAlertService::class.java)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
    } else {
        context.startService(intent)
    }
}

fun stopArrivalAlertService(context: Context) {
    context.stopService(Intent(context, ArrivalAlertService::class.java))
}
