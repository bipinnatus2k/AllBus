package io.allbus.core.alerting

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 到站提醒通知:渠道创建 + 发送(POST_NOTIFICATIONS 13+ 运行时检查)。 */
object AlertNotifications {

    const val CHANNEL_ID = "arrival_alerts"
    const val ACTION_STOP = "io.allbus.alert.STOP"
    const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS

    /**
     * 下车提醒的两个渠道:Android 8 起震动由渠道决定,单条通知上的 setVibrate 不生效
     * (8 以下仍按通知设置),所以按每条提醒的「震动提醒」选渠道。
     */
    const val ALIGHT_CHANNEL_VIBRATE = "alight_alerts"
    const val ALIGHT_CHANNEL_SILENT = "alight_alerts_silent"

    /** 定时通勤推送渠道(与到站提醒、下车提醒分开,用户可单独关)。 */
    const val COMMUTE_CHANNEL_ID = "commute_pushes"

    private val VIBRATION_PATTERN = longArrayOf(0, 300, 200, 300)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return // API<26 无渠道概念
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.alert_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.alert_channel_desc)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** 发送到站提醒;contentIntent 由调用方提供(深链进站点详情)。 */
    fun notify(
        context: Context,
        ruleId: Long,
        stopName: String,
        routeLabel: String,
        minutes: Int,
        contentIntent: PendingIntent?,
    ) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val notificationId = notificationId(ruleId)
        val stopAction = PendingIntent.getBroadcast(
            context,
            notificationId,
            Intent(context, AlertActionReceiver::class.java).setAction(ACTION_STOP).putExtra("ruleId", ruleId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info) // 占位:P9 换应用图标
            .setContentTitle(routeLabel)
            .setContentText(context.getString(R.string.alert_notify_text, stopName, minutes))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(0, context.getString(R.string.alert_notification_stop), stopAction)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(notificationId, notification)
    }

    /** 规则通知 id 与前台 Service(42)及彼此隔离。 */
    fun notificationId(ruleId: Long): Int = 1_000 + (ruleId % 100_000).toInt()

    // ── 下车提醒 ────────────────────────────────────────────────────────────────

    /** 创建并返回下车提醒渠道 id:API<26 无渠道,统一返回带震动的常量。 */
    fun ensureAlightChannel(context: Context, vibrate: Boolean): String {
        val channelId = if (vibrate) ALIGHT_CHANNEL_VIBRATE else ALIGHT_CHANNEL_SILENT
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return channelId
        val channel = NotificationChannel(
            channelId,
            context.getString(
                if (vibrate) R.string.alight_channel_name else R.string.alight_channel_silent_name,
            ),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(
                if (vibrate) R.string.alight_channel_desc else R.string.alight_channel_silent_desc,
            )
            enableVibration(vibrate)
            if (vibrate) vibrationPattern = VIBRATION_PATTERN
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return channelId
    }

    /** 发送下车提醒;contentIntent 由 :app 的 [AlightNavigation] 提供。 */
    fun notifyAlight(
        context: Context,
        alert: AlightAlert,
        decision: AlightDecision.Notify,
        contentIntent: PendingIntent?,
    ) {
        if (!canNotify(context)) return
        val channelId = ensureAlightChannel(context, alert.vibrate)
        val text = alightText(context, decision)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info) // 占位:P9 换应用图标
            .setContentTitle(alert.routeName)
            .setContentText(text)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${alert.boardingStopName} → ${alert.alightStopName}\n$text"),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // 锁屏显示由每条提醒决定;渠道不设 lockscreenVisibility,让通知自身生效
            .setVisibility(
                if (alert.showOnLockScreen) {
                    NotificationCompat.VISIBILITY_PUBLIC
                } else {
                    NotificationCompat.VISIBILITY_PRIVATE
                },
            )
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            // API<26 无渠道,震动只能按通知设置;26+ 由渠道决定,这里设了也不生效
            .setVibrate(if (alert.vibrate) VIBRATION_PATTERN else null)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(alightNotificationId(alert.id), notification)
    }

    private fun alightText(context: Context, decision: AlightDecision.Notify): String {
        val parts = buildList {
            decision.stopsAway?.let { add(context.getString(R.string.alight_notify_stops, it)) }
            decision.minutes?.let {
                add(
                    if (it <= 0) {
                        context.getString(R.string.alight_notify_at_stop)
                    } else {
                        context.getString(R.string.alight_notify_minutes, it)
                    },
                )
            }
        }
        return if (parts.isEmpty()) {
            context.getString(R.string.alight_notify_fallback)
        } else {
            parts.joinToString(" · ")
        }
    }

    /**
     * 下车提醒通知 id 独占 200_000..299_999 段,与到站规则(1000..100_999)、
     * 前台 Service(42/43)、通勤推送(300_000..399_999)互不重叠,避免互相顶掉通知。
     */
    fun alightNotificationId(alertId: Long): Int = 200_000 + (alertId % 100_000).toInt()

    // ── 定时通勤推送 ────────────────────────────────────────────────────────────

    fun ensureCommuteChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            COMMUTE_CHANNEL_ID,
            context.getString(R.string.commute_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.commute_channel_desc)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** 发送通勤推送(多条线路拼成一条通知);contentIntent 由 :app 的 [CommuteNavigation] 提供。 */
    fun notifyCommute(
        context: Context,
        taskId: Long,
        title: String,
        body: String,
        contentIntent: PendingIntent?,
    ) {
        if (!canNotify(context)) return
        ensureCommuteChannel(context)
        val notification = NotificationCompat.Builder(context, COMMUTE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info) // 占位:P9 换应用图标
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(commuteNotificationId(taskId), notification)
    }

    /** 通勤推送通知 id 独占 300_000..399_999 段(与到站规则/下车提醒不重叠)。 */
    fun commuteNotificationId(taskId: Long): Int = 300_000 + (taskId % 100_000).toInt()
}

/** 「停止提醒」动作接收器:禁用对应规则并撤销通知。 */
class AlertActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlertNotifications.ACTION_STOP) return
        val ruleId = intent.getLongExtra("ruleId", -1)
        if (ruleId <= 0) return
        val pending = goAsync()
        val db = io.allbus.core.database.AllBusDatabase.create(context)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val rule = db.alertRuleDao().byId(ruleId)
                if (rule != null) db.alertRuleDao().upsert(rule.copy(enabled = false))
                context.getSystemService(NotificationManager::class.java)
                    .cancel(AlertNotifications.notificationId(ruleId))
            } finally {
                db.close()
                pending.finish()
            }
        }
    }
}
