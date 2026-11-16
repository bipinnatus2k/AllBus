package io.allbus.widget.glance.details

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Button
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.database.ArrivalCacheEntity
import kotlinx.serialization.json.Json

/** 钉选站到站小组件:缓存 + 相对更新时间 + 手动刷新(系统下限 15 分钟)。 */
class RouteDetailsGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = widgetId(context, id)
        val db = AllBusDatabase.create(context)
        val pin = db.widgetPinDao().byWidgetId(appWidgetId)
        val cache: ArrivalCacheEntity? = pin?.let {
            db.arrivalCacheDao().byKey("${pin.stopId}:${pin.routeId ?: ""}")
        }
        val data = cache?.json?.let {
            runCatching { Json.decodeFromString(WidgetCacheData.serializer(), it) }.getOrNull()
        }
        provideContent { Content(data, appWidgetId) }
    }

    /** GlanceId → 稳定序号映射(pins 以此键存储)。 */
    private suspend fun widgetId(context: Context, id: GlanceId): Int {
        val manager = androidx.glance.appwidget.GlanceAppWidgetManager(context)
        val ids = manager.getGlanceIds(RouteDetailsGlanceWidget::class.java)
        return ids.indexOfFirst { it == id }
    }

    @Composable
    private fun Content(data: WidgetCacheData?, appWidgetId: Int) {
        GlanceTheme {
            Box(
                modifier = GlanceModifier.fillMaxSize().padding(8.dp).background(GlanceTheme.colors.surface),
            ) {
                if (data == null) {
                    Text("暂无钉选站点", style = TextStyle(color = GlanceTheme.colors.onSurface))
                } else {
                    Column(modifier = GlanceModifier.fillMaxSize()) {
                        Row {
                            Text(
                                data.stopName,
                                style = TextStyle(fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface),
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Text(
                                android.text.format.DateUtils.getRelativeTimeSpanString(data.fetchedAt).toString(),
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                            )
                            Spacer(modifier = GlanceModifier.defaultWeight())
                            Button(
                                text = "刷新",
                                onClick = actionRunCallback<RefreshAction>(
                                    actionParametersOf(RefreshAction.WIDGET_ID to appWidgetId),
                                ),
                            )
                        }
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        if (data.lines.isEmpty()) {
                            Text("暂无到站", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant))
                        } else {
                            data.lines.forEach { line ->
                                Text(
                                    "${line.routeName} · ${line.badge}",
                                    style = TextStyle(color = GlanceTheme.colors.onSurface),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 手动刷新动作。 */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val appWidgetId = parameters[WIDGET_ID] ?: return
        ArrivalCacheWorker.refreshNow(context, appWidgetId)
    }

    companion object {
        val WIDGET_ID = ActionParameters.Key<Int>("appWidgetId")
    }
}

class RouteDetailsGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = RouteDetailsGlanceWidget()
}
