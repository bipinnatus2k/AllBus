package io.allbus.core.alerting

import android.app.PendingIntent
import android.content.Context
import io.allbus.core.database.AlertRuleEntity

/**
 * 通知点击的导航入口:由 :app 组合根提供(alerting 不能依赖 app 的 Activity)。
 * 返回 null 表示当前构建不提供深链(通知仍可显示,点击无动作)。
 */
fun interface AlertNavigation {
    fun contentIntent(context: Context, rule: AlertRuleEntity): PendingIntent?
}
