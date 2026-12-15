package io.allbus.core.alerting

import io.allbus.core.data.SiteId
import io.allbus.core.database.CommuteTaskEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 通勤任务重复方式:每天、工作日、仅一次。 */
enum class CommuteRepeat {
    DAILY,
    WEEKDAYS,
    ONCE,
}

/** 推送线路(线路 id + 展示名;名字随任务一起持久化,通知组装不必再取线路详情)。 */
data class CommuteRoute(val routeId: String, val name: String)

/**
 * 定时通勤推送任务(设计稿「定时通勤推送」)的领域类型(工单 14 的界面只见它)。
 *
 * 一个任务 = 一个站点 + 一组线路 + 一个时刻。[repeat] 决定哪些日子生效;
 * 三个内容开关决定通知里放什么(运营变动还要再与全局开关同时满足)。
 * [lastTriggeredAtMs] 记录上次触发时刻,用于同一天防重复与「仅一次」任务停用。
 */
data class CommuteTask(
    val id: Long = 0,
    val site: SiteId? = null,
    val stopId: String,
    val stopName: String,
    val routes: List<CommuteRoute>,
    val hour: Int,
    val minute: Int,
    val repeat: CommuteRepeat = CommuteRepeat.WEEKDAYS,
    val pushArrivals: Boolean = true,
    val pushFirstLast: Boolean = true,
    val pushServiceChanges: Boolean = true,
    val enabled: Boolean = true,
    val lastTriggeredAtMs: Long? = null,
)

/** 线路列表的持久化形状(与 [CommuteTaskEntity.routes] 的 JSON 一一对应)。 */
@Serializable
private data class CommuteRouteJson(val id: String, val name: String)

private val commuteJson = Json { ignoreUnknownKeys = true }

internal fun CommuteTaskEntity.toTask() = CommuteTask(
    id = id,
    site = SiteId.of(backendId, cityId),
    stopId = stopId,
    stopName = stopName,
    routes = runCatching {
        commuteJson.decodeFromString<List<CommuteRouteJson>>(routes)
    }.getOrDefault(emptyList()).map { CommuteRoute(it.id, it.name) },
    hour = hour,
    minute = minute,
    repeat = repeatOf(repeatMode),
    pushArrivals = pushArrivals,
    pushFirstLast = pushFirstLast,
    pushServiceChanges = pushServiceChanges,
    enabled = enabled,
    lastTriggeredAtMs = lastTriggeredAt,
)

internal fun CommuteTask.toEntity() = CommuteTaskEntity(
    id = id,
    stopId = stopId,
    stopName = stopName,
    routes = commuteJson.encodeToString<List<CommuteRouteJson>>(
        routes.map { CommuteRouteJson(it.routeId, it.name) },
    ),
    hour = hour,
    minute = minute,
    repeatMode = repeat.name.lowercase(),
    pushArrivals = pushArrivals,
    pushFirstLast = pushFirstLast,
    pushServiceChanges = pushServiceChanges,
    enabled = enabled,
    lastTriggeredAt = lastTriggeredAtMs,
    backendId = site?.backendId?.raw,
    cityId = site?.cityId,
)

/** 列里存小写名(`daily`/`weekdays`/`once`);未知值退回默认重复方式,不让整条流崩溃。 */
private fun repeatOf(raw: String): CommuteRepeat =
    CommuteRepeat.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        ?: CommuteRepeat.WEEKDAYS
