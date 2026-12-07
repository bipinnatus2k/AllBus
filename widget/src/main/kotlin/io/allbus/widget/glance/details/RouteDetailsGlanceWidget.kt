package io.allbus.widget.glance.details

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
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
import io.allbus.core.data.SiteId
import io.allbus.widget.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** 钉选站到站小组件:缓存 + 相对更新时间 + 手动刷新 + 点击进站点详情。 */
class RouteDetailsGlanceWidget : GlanceAppWidget() {

    private val cacheJson = Json { ignoreUnknownKeys = true }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val manager = GlanceAppWidgetManager(context)
        val appWidgetId = manager.getAppWidgetId(id)
        val db = WidgetDatabase.get(context)
        val pin = db.widgetPinDao().byWidgetId(appWidgetId)
        val site = pin?.let { SiteId.of(it.backendId, it.cityId) }
        val cache = pin?.let {
            io.allbus.core.alerting.ArrivalCacheRepository(db.arrivalCacheDao())
                .read(io.allbus.core.alerting.ArrivalCacheKey(site, it.stopId, it.routeId))
        }
        val data = cache?.json?.let {
            runCatching {
                cacheJson.decodeFromString(WidgetCacheData.serializer(), it)
            }.getOrNull()
        }
        provideContent {
            Content(
                data = data,
                hasPin = pin != null,
                stopId = pin?.stopId ?: data?.stopId,
                routeId = pin?.routeId ?: data?.routeId,
                appWidgetId = appWidgetId,
                site = site,
            )
        }
    }

    @Composable
    private fun Content(
        data: WidgetCacheData?,
        hasPin: Boolean,
        stopId: String?,
        routeId: String?,
        appWidgetId: Int,
        site: SiteId?,
    ) {
        val context = LocalContext.current
        val base = GlanceModifier.fillMaxSize().padding(8.dp).background(GlanceTheme.colors.surface)
        val modifier = if (stopId != null) {
            base.clickable(
                actionRunCallback<StationOpenAction>(
                    actionParametersOf(
                        StationOpenAction.STOP_ID to stopId,
                        StationOpenAction.ROUTE_ID to (routeId ?: ""),
                        StationOpenAction.BACKEND_ID to site?.backendId?.raw.orEmpty(),
                        StationOpenAction.CITY_ID to site?.cityId.orEmpty(),
                    ),
                ),
            )
        } else {
            base
        }
        GlanceTheme {
            Box(modifier = modifier) {
                if (!hasPin) {
                    Text(
                        context.getString(R.string.widget_no_pin),
                        style = TextStyle(color = GlanceTheme.colors.onSurface),
                    )
                } else if (data == null) {
                    Text(
                        context.getString(R.string.widget_no_arrivals),
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                    )
                } else {
                    Column(modifier = GlanceModifier.fillMaxSize()) {
                        Row {
                            Text(
                                data.stopName,
                                style = TextStyle(fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface),
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Text(
                                DateUtils.getRelativeTimeSpanString(data.fetchedAt).toString(),
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                            )
                            Spacer(modifier = GlanceModifier.defaultWeight())
                            Button(
                                text = context.getString(R.string.widget_refresh),
                                onClick = actionRunCallback<RefreshAction>(
                                    actionParametersOf(RefreshAction.WIDGET_ID to appWidgetId),
                                ),
                            )
                        }
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        if (data.lines.isEmpty()) {
                            Text(
                                context.getString(R.string.widget_no_arrivals),
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                            )
                        } else {
                            data.lines.forEach { line ->
                                Text(
                                    "${line.routeName} · ${line.badge(context)}",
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

/** 点击组件进入站点详情。 */
class StationOpenAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val stopId = parameters[STOP_ID] ?: return
        val routeId = parameters[ROUTE_ID]?.takeIf { it.isNotBlank() }
        context.startActivity(
            stationIntent(
                context,
                stopId,
                routeId,
                backendId = parameters[BACKEND_ID]?.takeIf { it.isNotBlank() },
                cityId = parameters[CITY_ID]?.takeIf { it.isNotBlank() },
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    companion object {
        val STOP_ID = ActionParameters.Key<String>("stopId")
        val ROUTE_ID = ActionParameters.Key<String>("routeId")
        val BACKEND_ID = ActionParameters.Key<String>("backendId")
        val CITY_ID = ActionParameters.Key<String>("cityId")
    }
}

private fun stationIntent(context: Context, stopId: String, routeId: String?, backendId: String?, cityId: String?): Intent {
    val uri = Uri.Builder()
        .scheme("allbus")
        .authority("station")
        // 与 AllBusNavHost 的深链解析对应:path 段即 stopId
        .appendPath(stopId)
        .apply { routeId?.let { appendQueryParameter("routeId", it) } }
        // 站点归属(docs/multi-backend.md §10.2):缺省 = 旧钉选,落到主站点。与提醒通知深链同形
        .apply { backendId?.let { appendQueryParameter("backendId", it) } }
        .apply { cityId?.let { appendQueryParameter("cityId", it) } }
        .build()
    return Intent(Intent.ACTION_VIEW, uri).setPackage(context.packageName)
}

private fun WidgetCacheData.Line.badge(context: Context): String = when {
    atStop -> context.getString(R.string.widget_at_stop)
    etaMinutes != null -> context.getString(R.string.widget_minutes, etaMinutes)
    scheduledAtEpochMs != null -> Instant.ofEpochMilli(scheduledAtEpochMs)
        .atZone(ZoneId.systemDefault())
        .format(
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                .withLocale(Locale.getDefault()),
        )
    text != null -> text
    badge != null -> badge // 旧版缓存兼容
    else -> context.getString(R.string.widget_no_info)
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

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { ArrivalCacheWorker.cancel(context, it) }
        val db = WidgetDatabase.get(context)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            appWidgetIds.forEach { db.widgetPinDao().delete(it) }
        }
    }
}
