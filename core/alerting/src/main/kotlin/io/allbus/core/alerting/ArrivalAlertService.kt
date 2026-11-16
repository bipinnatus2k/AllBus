package io.allbus.core.alerting

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import io.allbus.core.data.TransitClient
import io.allbus.core.database.AllBusDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * 前台 Service(dataSync):细粒度轮询的「跟随班车」消费者(docs/architecture.md §10)。
 * 决策经 [ArrivalAlertController](与 UI 同一条缝);节流经 [AlertSchedulerPolicy]。
 * 生命周期:启用中的规则为空时自动 stopSelf;每轮按快照模式选择 45s/3min 节拍。
 */
class ArrivalAlertService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val transit: TransitClient by inject()
    private val db: AllBusDatabase by inject()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(FOREGROUND_ID, buildForegroundNotification())
        scope.launch { runAlertLoop() }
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
            var latestSnapshot: io.allbus.core.model.StopArrivals? = null
            for (rule in rules) {
                val observation = controller.observe(rule, rule.lastNotifiedVehicleId).first()
                latestSnapshot = observation.snapshot ?: latestSnapshot
                when (val decision = observation.decision) {
                    is AlertDecision.Notify -> {
                        AlertNotifications.notify(
                            context = this@ArrivalAlertService,
                            ruleId = rule.id,
                            stopName = latestSnapshot?.stop?.name ?: rule.stopId,
                            routeLabel = rule.routeId ?: getString(R.string.alert_default_route),
                            minutes = decision.minutes,
                            contentIntent = null, // 深链由 :app 组合根提供
                        )
                        db.alertRuleDao().upsert(rule.copy(lastNotifiedVehicleId = decision.vehicleId))
                    }
                    AlertDecision.Rearm ->
                        db.alertRuleDao().upsert(rule.copy(lastNotifiedVehicleId = null))
                    AlertDecision.KeepWatching -> Unit
                }
            }
            val mode = AlertSchedulerPolicy.modeFor(latestSnapshot)
            delay(if (mode == PollMode.APPROACH_FAST) 45_000L else 3 * 60_000L)
        }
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
