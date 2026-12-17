package io.allbus.core.alerting

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import io.allbus.core.data.TransitClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * 下车提醒的前台 Service(设计稿「单次行程」):用户已在车上,需要及时提醒,
 * 所以用与 [ArrivalAlertService] 相同的前台 Service 轮询,而不是 WorkManager 的一次性任务
 * (省电模式下不保证准时)。
 *
 * 一轮:读进行中的提醒 → 逐个观测线路实时里那辆车的位置 → 纯函数 [AlightMachine] 判定。
 * 通知后把提醒置为已提醒(停止跟踪);车辆过站或消失过久置为已结束;
 * 没有进行中的提醒时自停。轮询间隔 [POLL_INTERVAL_MS]:一趟车只剩数站,30 秒粒度足够。
 */
class AlightAlertService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val transit: TransitClient by inject()
    private val alerts: AlightAlertRepository by inject()
    private val navigation: AlightNavigation by inject()
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(FOREGROUND_ID, buildForegroundNotification())
        // 重复 startForegroundService(调度对账重入)不得叠加轮询循环
        if (loopJob?.isActive != true) {
            loopJob = scope.launch { runAlightLoop() }
        }
        return START_STICKY
    }

    private suspend fun runAlightLoop() {
        val controller = AlightAlertController(transit)
        while (kotlin.coroutines.coroutineContext.isActive) {
            try {
                val active = alerts.active().first()
                if (active.isEmpty()) {
                    stopSelf()
                    return
                }
                val now = System.currentTimeMillis()
                for (alert in active) {
                    val observation = try {
                        controller.observe(alert)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 取数抛异常:本轮跳过这条提醒,下一轮再试(不要静默吞掉,便于排查后端问题)
                        android.util.Log.w(TAG, "下车提醒观测失败: alert=${alert.id}", e)
                        null
                    } ?: continue
                    // 本轮取数失败(网络/静态数据):不推进「车辆消失」计时,也不判定,下一轮再看
                    if (observation.error != null) {
                        android.util.Log.w(TAG, "下车提醒本轮无数据: alert=${alert.id} err=${observation.error}")
                        continue
                    }
                    if (observation.vehicleSeen) alerts.markSeen(alert.id, now)
                    val msSinceLastSeen =
                        if (observation.vehicleSeen) 0L else now - (alert.lastSeenAtMs ?: alert.createdAtMs)
                    val machine = AlightMachine(alert.mode, alert.stopThreshold, alert.minuteThreshold)
                    when (
                        val decision = machine.decide(
                            vehicleSeen = observation.vehicleSeen,
                            stopsAway = observation.stopsAway,
                            minutes = observation.minutes,
                            msSinceLastSeen = msSinceLastSeen,
                        )
                    ) {
                        is AlightDecision.Notify -> {
                            AlertNotifications.notifyAlight(
                                context = this,
                                alert = alert,
                                decision = decision,
                                contentIntent = navigation.contentIntent(this, alert),
                            )
                            alerts.markTriggered(alert.id)
                        }
                        AlightDecision.Finish -> alerts.finish(alert.id)
                        AlightDecision.Continue -> Unit
                    }
                }
                // 本轮把最后一条提醒处理完(已提醒/已结束)就立即自停,不必再等一个轮询间隔
                if (alerts.active().first().isEmpty()) {
                    stopSelf()
                    return
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 单轮异常(DB/通知失败)不能杀死轮询循环:否则前台通知常驻而跟踪已死
                android.util.Log.w(TAG, "下车提醒轮询异常,下一轮重试", e)
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private fun buildForegroundNotification(): android.app.Notification {
        AlertNotifications.ensureChannel(this)
        return androidx.core.app.NotificationCompat.Builder(this, AlertNotifications.CHANNEL_ID)
            .setContentTitle(getString(R.string.alight_foreground_title))
            .setSmallIcon(android.R.drawable.ic_dialog_info) // 占位:P9 换应用图标
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "AlightAlertService"
        const val FOREGROUND_ID = 43
        const val POLL_INTERVAL_MS = 30_000L
    }
}

/** 供调度对账启动下车跟踪(API 26+ 前台 Service;低版本普通 startService)。 */
fun startAlightAlertService(context: Context) {
    val intent = Intent(context, AlightAlertService::class.java)
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
    } else {
        context.startService(intent)
    }
}

fun stopAlightAlertService(context: Context) {
    context.stopService(Intent(context, AlightAlertService::class.java))
}
