package io.allbus.core.alerting

import android.app.PendingIntent
import android.content.Context

/**
 * 下车提醒通知的导航入口:由 :app 组合根提供(alerting 不能依赖 app 的 Activity)。
 * 返回 null 表示当前构建不提供深链(通知仍可显示,点击无动作);下车提醒页建成后
 * 由 :app 换成 `allbus://alight?...` 深链即可,本模块无需改动。
 */
fun interface AlightNavigation {
    fun contentIntent(context: Context, alert: AlightAlert): PendingIntent?
}
