package io.allbus.core.alerting

import android.app.PendingIntent
import android.content.Context

/**
 * 通勤推送通知的导航入口:由 :app 组合根提供,语义同 [AlightNavigation]。
 * 返回 null = 通知仍可显示、点击无动作;通勤任务页建成后由 :app 接上深链。
 */
fun interface CommuteNavigation {
    fun contentIntent(context: Context, task: CommuteTask): PendingIntent?
}
