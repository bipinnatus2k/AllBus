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
