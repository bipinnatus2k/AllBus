package io.allbus.widget.glance.details

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.allbus.core.database.AllBusDatabase
import io.allbus.core.database.ArrivalCacheEntity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

/** 小部件刷新 worker:钉选站 → TransitClient → Room arrival_cache → 更新 Glance。 */
class ArrivalCacheWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val appWidgetId = inputData.getInt(KEY_WIDGET_ID, -1)
        if (appWidgetId < 0) return Result.failure()
        val db = AllBusDatabase.create(applicationContext)
        val pin = db.widgetPinDao().byWidgetId(appWidgetId) ?: return Result.success()
        val transit = WidgetGraph.transitClient(applicationContext)
        val outcome = transit.observeStopArrivals(
            StopId(pin.stopId),
            routeId = pin.routeId?.let { RouteId(it) },
        ).first()
        val snapshot = (outcome as? io.allbus.core.model.TransitOutcome.Ok<*>)?.value as? io.allbus.core.model.StopArrivals
            ?: return Result.retry()
        val cacheData = WidgetCacheData.fromDomain(snapshot, System.currentTimeMillis())
        db.arrivalCacheDao().upsert(
            ArrivalCacheEntity(
                stopKey = "${pin.stopId}:${pin.routeId ?: ""}",
                json = Json.encodeToString(WidgetCacheData.serializer(), cacheData),
                fetchedAt = cacheData.fetchedAt,
            ),
        )
        val manager = androidx.glance.appwidget.GlanceAppWidgetManager(applicationContext)
        manager.getGlanceIds(RouteDetailsGlanceWidget::class.java).forEach { id ->
            RouteDetailsGlanceWidget().update(applicationContext, id)
        }
        return Result.success()
    }

    companion object {
        private const val KEY_WIDGET_ID = "appWidgetId"

        fun schedulePeriodic(context: Context, appWidgetId: Int) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "arrival-cache-periodic.$appWidgetId",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<ArrivalCacheWorker>(15, TimeUnit.MINUTES)
                    .setInputData(workDataOf(KEY_WIDGET_ID to appWidgetId))
                    .build(),
            )
        }

        fun refreshNow(context: Context, appWidgetId: Int) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "arrival-cache-once.$appWidgetId",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ArrivalCacheWorker>()
                    .setInputData(workDataOf(KEY_WIDGET_ID to appWidgetId))
                    .build(),
            )
        }

        fun cancel(context: Context, appWidgetId: Int) {
            WorkManager.getInstance(context).cancelUniqueWork("arrival-cache-periodic.$appWidgetId")
        }
    }
}
