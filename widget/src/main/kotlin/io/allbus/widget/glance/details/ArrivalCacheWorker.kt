package io.allbus.widget.glance.details

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopRef
import io.allbus.core.data.observeStopArrivals
import io.allbus.core.database.ArrivalCacheEntity
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

/** 小组件取数的领域状态(纯函数,便于 JVM 测试)。 */
internal sealed interface WidgetFetch {
    data class Ready(val snapshot: StopArrivals) : WidgetFetch
    data object Empty : WidgetFetch
    data class Failure(val retryable: Boolean) : WidgetFetch
}

/** Loading 之外的首个状态即本次结果;Loading 不应被当作终态。 */
internal fun Realtime<StopArrivals>.toWidgetFetch(): WidgetFetch = when (this) {
    Realtime.Loading -> error("Loading 不是终态")
    is Realtime.Ready -> WidgetFetch.Ready(data)
    Realtime.Empty -> WidgetFetch.Empty
    is Realtime.Error -> WidgetFetch.Failure(error.retryable)
}

/** 小部件刷新 worker:钉选站 → TransitClient → Room arrival_cache → 更新 Glance。 */
class ArrivalCacheWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val appWidgetId = inputData.getInt(KEY_WIDGET_ID, -1)
        if (appWidgetId < 0) return Result.failure()
        val db = WidgetDatabase.get(applicationContext)
        val pin = db.widgetPinDao().byWidgetId(appWidgetId) ?: return Result.success()
        val transit = WidgetGraph.transitClient(applicationContext)
        // 钉选站自带归属(docs §10.3);旧钉选(两列为 NULL)→ site=null → 主站点兜底
        val site = SiteId.of(pin.backendId, pin.cityId)
        val stopId = StopId(pin.stopId)
        val routeId = pin.routeId?.let { RouteId(it) }
        val realtime = (
            site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId) }
                ?: transit.observeStopArrivals(stopId, routeId)
            )
            .first { it !is Realtime.Loading }
        val stopKey = arrivalCacheKey(site, pin.stopId, pin.routeId)
        when (val fetch = realtime.toWidgetFetch()) {
            is WidgetFetch.Ready -> {
                val cacheData = WidgetCacheData.fromDomain(
                    snapshot = fetch.snapshot,
                    routeId = pin.routeId,
                    fetchedAt = System.currentTimeMillis(),
                )
                db.arrivalCacheDao().upsert(
                    ArrivalCacheEntity(
                        stopKey = stopKey,
                        json = Json.encodeToString(WidgetCacheData.serializer(), cacheData),
                        fetchedAt = cacheData.fetchedAt,
                    ),
                )
            }
            WidgetFetch.Empty -> db.arrivalCacheDao().deleteByKey(stopKey)
            is WidgetFetch.Failure -> {
                // 终态错误重试无益;可重试错误交给 WorkManager 退避
                if (fetch.retryable) return Result.retry()
            }
        }
        // 每个 widget 各有自己的周期 Worker:只刷新本 id,避免 N 个 Worker 各刷 N 个 widget(N²)
        val manager = androidx.glance.appwidget.GlanceAppWidgetManager(applicationContext)
        val target = manager.getGlanceIds(RouteDetailsGlanceWidget::class.java)
            .firstOrNull { manager.getAppWidgetId(it) == appWidgetId }
        if (target != null) RouteDetailsGlanceWidget().update(applicationContext, target)
        return Result.success()
    }

    companion object {
        private const val KEY_WIDGET_ID = "appWidgetId"

        /**
         * 到站缓存键(docs/multi-backend.md §10.3):`<siteToken>:<stopId>:<routeId?>`。
         * siteToken = `<backendId>/<cityId?>`;无站点时为空段(旧钉选)。
         * 必须含站点,否则两个后端的同 id 站会互相覆盖缓存。
         */
        fun arrivalCacheKey(site: SiteId?, stopId: String, routeId: String?): String {
            val token = site?.let { "${it.backendId.raw}/${it.cityId.orEmpty()}" }.orEmpty()
            return "$token:$stopId:${routeId ?: ""}"
        }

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
            val request = OneTimeWorkRequestBuilder<ArrivalCacheWorker>()
                .setInputData(workDataOf(KEY_WIDGET_ID to appWidgetId))
                // 手动刷新按 expedited 排队;配额不足时降级为普通任务
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "arrival-cache-once.$appWidgetId",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancel(context: Context, appWidgetId: Int) {
            WorkManager.getInstance(context).cancelUniqueWork("arrival-cache-periodic.$appWidgetId")
            WorkManager.getInstance(context).cancelUniqueWork("arrival-cache-once.$appWidgetId")
        }
    }
}
