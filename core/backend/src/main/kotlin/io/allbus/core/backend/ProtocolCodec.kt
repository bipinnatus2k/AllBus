package io.allbus.core.backend

import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.CityInfo
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.Occupancy
import io.allbus.core.model.Page
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.flatMap
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * 插件协议(allbus.transit/1)的解码端(docs/plugin-authoring.md)。
 *
 * 职责:信封校验(v/ok/error)→ 每 op schema 校验(缺必填 = Parse,错误消息指明插件 id 与 op)→
 * wire DTO → 领域模型映射。`@Serializable` 协议 DTO 与注解**只**存在于本文件;
 * 未知字段忽略、未知枚举降级(status→OFFLINE / occupancy→null)、未知错误码 → Backend(可重试)。
 */
class ProtocolCodec {

    private val json = Json { ignoreUnknownKeys = true }

    private companion object {
        /** 城市目录上限(docs/multi-backend.md §6.1):超过视为上游设计异常,要求改分页。 */
        const val MAX_CITIES = 5_000
    }

    fun routeCatalog(raw: JsonObject, pluginId: String): TransitOutcome<List<RouteSummary>> =
        envelope(Capability.ROUTE_CATALOG, pluginId, raw).flatMap { data ->
            decode(Capability.ROUTE_CATALOG, pluginId) {
                json.decodeFromJsonElement<CatalogData>(data).routes.map { it.toSummary() }
            }
        }

    fun routeDetail(raw: JsonObject, pluginId: String): TransitOutcome<RouteDetail> =
        envelope(Capability.ROUTE_DETAIL, pluginId, raw).flatMap { data ->
            decode(Capability.ROUTE_DETAIL, pluginId) {
                val d = json.decodeFromJsonElement<DetailData>(data)
                RouteDetail(d.route.toSummary(), d.directions.map { it.toDirection(pluginId) })
            }
        }

    fun routeRealtime(raw: JsonObject, pluginId: String): TransitOutcome<RouteRealtime> =
        envelope(Capability.ROUTE_REALTIME, pluginId, raw).flatMap { data ->
            decode(Capability.ROUTE_REALTIME, pluginId) {
                val d = json.decodeFromJsonElement<RealtimeData>(data)
                RouteRealtime(RouteId(d.routeId), DirectionId(d.directionId), d.vehicles.map { it.toVehicle() })
            }
        }

    fun stopArrivals(raw: JsonObject, pluginId: String): TransitOutcome<StopArrivals> =
        envelope(Capability.STOP_ARRIVALS, pluginId, raw).flatMap { data ->
            decode(Capability.STOP_ARRIVALS, pluginId) {
                val d = json.decodeFromJsonElement<ArrivalsData>(data)
                StopArrivals(
                    stop = d.stop.toStop(),
                    routes = d.routes.map { r ->
                        io.allbus.core.model.RouteArrivals(
                            route = r.route.toSummary(),
                            directionId = r.directionId?.let(::DirectionId),
                            arrivals = r.arrivals.map { it.toArrival() },
                        )
                    },
                )
            }
        }

    fun stopSearch(raw: JsonObject, pluginId: String): TransitOutcome<List<StopSummary>> =
        envelope(Capability.STOP_SEARCH, pluginId, raw).flatMap { data ->
            decode(Capability.STOP_SEARCH, pluginId) {
                json.decodeFromJsonElement<SearchData>(data).stops.map { it.toStop() }
            }
        }

    /** 就近站点:响应结构与 stop_search 完全一致({stops:[…]}),按距离升序由插件保证。 */
    fun stopNearby(raw: JsonObject, pluginId: String): TransitOutcome<List<StopSummary>> =
        envelope(Capability.STOP_NEARBY, pluginId, raw).flatMap { data ->
            decode(Capability.STOP_NEARBY, pluginId) {
                json.decodeFromJsonElement<SearchData>(data).stops.map { it.toStop() }
            }
        }

    fun notices(raw: JsonObject, pluginId: String, cursor: Int): TransitOutcome<Page<Notice>> =
        envelope(Capability.NOTICES, pluginId, raw).flatMap { data ->
            decode(Capability.NOTICES, pluginId) {
                val d = json.decodeFromJsonElement<NoticesData>(data)
                Page(d.items.map { it.toNotice() }, if (d.hasMore) cursor + 1 else null)
            }
        }

    /**
     * 城市目录(docs/multi-backend.md §6.1):全量一次返回,宿主据 [MAX_CITIES] 拒绝异常大目录。
     * 目录带 `lat`/`lon` 的项可参与自动选城;缺省则 center=null(只可手选)。
     */
    fun cityDirectory(raw: JsonObject, pluginId: String): TransitOutcome<List<CityInfo>> =
        envelope(Capability.CITY_DIRECTORY, pluginId, raw).flatMap { data ->
            decode(Capability.CITY_DIRECTORY, pluginId) {
                val cities = json.decodeFromJsonElement<CityDirectoryData>(data).cities.map { it.toCity() }
                if (cities.size > MAX_CITIES) {
                    throw SerializationException("城市目录过大(${cities.size} > $MAX_CITIES),应改分页或检查上游")
                }
                cities
            }
        }

    // ── 信封与校验 ─────────────────────────────────────────────────────────────

    private fun envelope(op: Capability, pluginId: String, raw: JsonObject): TransitOutcome<JsonObject> {
        val env = runCatching { json.decodeFromJsonElement<EnvelopeWire>(raw) }.getOrElse {
            return TransitOutcome.Err(TransitError.Parse("信封不可解析: $pluginId/${op.wireName} (${it.message})"))
        }
        if (env.v != Negotiation.HOST_PROTOCOL_MAJOR) {
            return TransitOutcome.Err(
                TransitError.Parse("协议版本不匹配 v=${env.v}(宿主 ${Negotiation.HOST_PROTOCOL_MAJOR}): $pluginId/${op.wireName}"),
            )
        }
        if (!env.ok) return TransitOutcome.Err(env.error.toError(pluginId, op))
        val data = env.data
        if (data !is JsonObject) return TransitOutcome.Err(TransitError.Parse("缺少 data 对象: $pluginId/${op.wireName}"))
        return TransitOutcome.Ok(data)
    }

    private inline fun <T> decode(op: Capability, pluginId: String, block: () -> T): TransitOutcome<T> =
        runCatching(block).fold(
            onSuccess = { TransitOutcome.Ok(it) },
            onFailure = { e ->
                TransitOutcome.Err(TransitError.Parse("数据不符合 schema: $pluginId/${op.wireName}: ${e.message}"))
            },
        )

    private fun ErrorWire?.toError(pluginId: String, op: Capability): TransitError {
        val err = this ?: return TransitError.Parse("ok=false 且缺少 error: $pluginId/${op.wireName}")
        fun located(message: String?): String =
            if (message.isNullOrBlank()) {
                "$pluginId/${op.wireName}"
            } else {
                "$message ($pluginId/${op.wireName})"
            }
        return when (err.code) {
            "auth" -> TransitError.Auth(located(err.message))
            "network" -> TransitError.Network(
                retryAfterMs = err.retryAfterMs?.coerceAtLeast(0),
                message = located(err.message),
            )
            "parse" -> TransitError.Parse(located(err.message))
            "empty" -> TransitError.Empty
            "unsupported" -> TransitError.Unsupported(op, located(err.message))
            // backend 与未知错误码:视为插件自定义码,可重试(测试文档化该语义)
            else -> TransitError.Backend(err.code, err.retryAfterMs?.coerceAtLeast(0), located(err.message))
        }
    }
}

// ── 协议 DTO(仅本模块可见;零成员函数,纯数据) ─────────────────────────────────

@Serializable
internal data class EnvelopeWire(
    val v: Int,
    val ok: Boolean,
    val data: JsonElement? = null,
    val error: ErrorWire? = null,
)

@Serializable
internal data class ErrorWire(val code: String, val message: String? = null, val retryAfterMs: Long? = null)

@Serializable
internal data class CatalogData(val routes: List<RouteWire>)

@Serializable
internal data class RouteWire(val id: String, val name: String, val longName: String? = null)

@Serializable
internal data class DetailData(val route: RouteWire, val directions: List<DirectionWire>)

@Serializable
internal data class DirectionWire(
    val id: String,
    val name: String,
    val headsign: String? = null,
    val firstBus: String? = null,
    val lastBus: String? = null,
    val fare: String? = null,
    val stops: List<StopOnRouteWire>,
)

@Serializable
internal data class StopOnRouteWire(val id: String, val name: String, val seq: Int, val lat: Double? = null, val lon: Double? = null)

@Serializable
internal data class RealtimeData(
    val routeId: String,
    val directionId: String,
    val vehicles: List<VehicleWire>,
)

@Serializable
internal data class VehicleWire(
    val id: String,
    val label: String? = null,
    val stopId: String? = null,
    val atStopSeq: Int,
    val status: String,
    val occupancy: String? = null,
    val etaMinutes: Int? = null,
    val scheduledAt: String? = null,
)

@Serializable
internal data class ArrivalsData(val stop: StopWire, val routes: List<RouteArrivalsWire>)

@Serializable
internal data class StopWire(val id: String, val name: String, val lat: Double? = null, val lon: Double? = null)

@Serializable
internal data class RouteArrivalsWire(
    val route: RouteWire,
    val directionId: String? = null,
    val arrivals: List<ArrivalWire>,
)

@Serializable
internal data class ArrivalWire(
    val id: String? = null,
    val label: String? = null,
    val etaMinutes: Int? = null,
    val scheduledAt: String? = null,
    val etaText: String? = null,
    val stopsAway: Int? = null,
    val occupancy: String? = null,
)

@Serializable
internal data class SearchData(val stops: List<StopWire>)

@Serializable
internal data class NoticesData(val items: List<NoticeWire>, val hasMore: Boolean)

/** 城市目录信封 data(docs/multi-backend.md §6.1);lat/lon 双缺 → center=null。 */
@Serializable
internal data class CityDirectoryData(val cities: List<CityWire>)

@Serializable
internal data class CityWire(
    val id: String,
    val name: String,
    val region: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
)

@Serializable
internal data class NoticeWire(
    val id: String,
    val title: String,
    val body: String,
    val publishedAt: String? = null,
    val isPinned: Boolean = false,
)

// ── wire → 领域(file 级私有,避免嵌套类访问外部成员) ────────────────────────────

private fun RouteWire.toSummary() = RouteSummary(RouteId(id), name, longName)

/** 经度/纬度必须成对出现;只给一个视为坏数据(不能拿 0 兜底,否则城市中心跑偏到几内亚湾)。 */
private fun CityWire.toCity() = CityInfo(
    id = id,
    name = name,
    region = region?.takeIf { it.isNotBlank() },
    center = if (lat != null && lon != null) GeoPoint(lat, lon) else null,
)

private fun StopWire.toStop() = StopSummary(StopId(id), name, latLon(lat, lon))

private fun DirectionWire.toDirection(pluginId: String): RouteDirection {
    val domainStops: List<StopOnRoute> = stops.map { w ->
        StopOnRoute(StopId(w.id), w.name, w.seq, latLon(w.lat, w.lon))
    }
    // 协议规则:数组序即行程序,seq 必须等于下标(plugin-authoring.md §4)。违例 = Parse。
    if (domainStops.indices.any { domainStops[it].seq != it }) {
        throw SerializationException("stops 的 seq 必须严格等于下标(0..n-1): $pluginId")
    }
    return RouteDirection(
        id = DirectionId(id),
        name = name,
        headsign = headsign,
        firstBus = parseLocalTime(firstBus),
        lastBus = parseLocalTime(lastBus),
        fare = fare,
        stops = domainStops,
    )
}

private fun VehicleWire.toVehicle() = BusOnRoute(
    vehicleId = VehicleId(id),
    label = label,
    atStopSeq = atStopSeq,
    status = statusOf(status),
    occupancy = occupancyOf(occupancy),
    eta = etaOf(etaMinutes, scheduledAt, null),
)

private fun ArrivalWire.toArrival() = Arrival(
    vehicleId = id?.let(::VehicleId),
    vehicleLabel = label,
    eta = etaOf(etaMinutes, scheduledAt, etaText) ?: Eta.Unknown,
    stopsAway = stopsAway,
    occupancy = occupancyOf(occupancy),
)

private fun NoticeWire.toNotice() = Notice(
    id = id,
    title = title,
    body = body,
    publishedAt = publishedAt?.let { parseInstant(it) },
    pinned = isPinned,
)

private fun latLon(lat: Double?, lon: Double?): GeoPoint? =
    if (lat != null && lon != null) GeoPoint(lat, lon) else null

private fun statusOf(raw: String): VehicleStatus = when (raw) {
    "moving" -> VehicleStatus.MOVING
    "at_stop" -> VehicleStatus.AT_STOP
    "offline" -> VehicleStatus.OFFLINE
    // 未知枚举降级:保守视为停运,不臆造运动状态
    else -> VehicleStatus.OFFLINE
}

private fun occupancyOf(raw: String?): Occupancy? = when (raw) {
    "empty" -> Occupancy.EMPTY
    "few" -> Occupancy.FEW
    "many" -> Occupancy.MANY
    "full" -> Occupancy.FULL
    else -> null
}

/** ISO-8601 解析:支持带偏移(+08:00)与 UTC(Z);失败返回 null(可选字段容忍)。 */
internal fun parseInstant(raw: String): Instant? = runCatching { OffsetDateTime.parse(raw).toInstant() }
    .recoverCatching { Instant.parse(raw) }
    .getOrNull()

/** 本地时刻解析(协议格式 "HH:mm",如 "06:00"/"00:30");失败返回 null。 */
internal fun parseLocalTime(raw: String?): LocalTime? =
    raw?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

/**
 * wire eta 三选一(至少其一,容忍全缺 → null 由调用方落 [Eta.Unknown]):
 * etaMinutes==0 → AtStop;>0 → In;<0 视为无效忽略。
 */
internal fun etaOf(etaMinutes: Int?, scheduledAt: String?, etaText: String?): Eta? = when {
    etaMinutes == 0 -> Eta.AtStop
    etaMinutes != null && etaMinutes > 0 -> Eta.In(etaMinutes)
    scheduledAt != null -> parseInstant(scheduledAt)?.let { Eta.Scheduled(it) }
    etaText != null && etaText.isNotBlank() -> Eta.Text(etaText)
    else -> null
}
