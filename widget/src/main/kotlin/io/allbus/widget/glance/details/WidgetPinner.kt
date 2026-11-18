package io.allbus.widget.glance.details

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.database.WidgetPinEntity
import io.allbus.core.model.StopSummary

/**
 * 把当前站点钉选到所有已添加的小组件实例,并立即取数 + 安排 15 分钟周期刷新。
 * 返回 false 表示设备上还没有该小组件(调用方应提示用户先添加)。
 */
object WidgetPinner {

    suspend fun pin(context: Context, stop: StopSummary, routeId: String?): Boolean {
        val manager = GlanceAppWidgetManager(context)
        val glanceIds = manager.getGlanceIds(RouteDetailsGlanceWidget::class.java)
        if (glanceIds.isEmpty()) return false

        val db = AllBusDatabase.create(context)
        try {
            glanceIds.forEach { glanceId ->
                db.widgetPinDao().upsert(
                    WidgetPinEntity(
                        appWidgetId = manager.getAppWidgetId(glanceId),
                        stopId = stop.id.raw,
                        routeId = routeId,
                        directionId = null,
                    ),
                )
            }
        } finally {
            db.close()
        }

        glanceIds.forEach { glanceId ->
            val appWidgetId = manager.getAppWidgetId(glanceId)
            ArrivalCacheWorker.schedulePeriodic(context, appWidgetId)
            ArrivalCacheWorker.refreshNow(context, appWidgetId)
            RouteDetailsGlanceWidget().update(context, glanceId)
        }
        return true
    }
}
