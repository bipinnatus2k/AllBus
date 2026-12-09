@file:Suppress("TooManyFunctions") // 协议 codec:每 op 一个公开入口 + wire 映射,函数数随能力集增长

package io.allbus.core.backend

import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.CarriageOccupancy
import io.allbus.core.model.CityInfo
import io.allbus.core.model.Congestion
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FareProduct
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.FrequencyInfo
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Occupancy
import io.allbus.core.model.Page
import io.allbus.core.model.Pathway
import io.allbus.core.model.PathwayMode
import io.allbus.core.model.ReplacementStop
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteMode
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StationLevel
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TimeRange
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.TripModification
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.WheelchairAccessibility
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
                RouteDetail(
                    route = d.route.toSummary(),
                    directions = d.directions.map { it.toDirection(pluginId) },
                    modifications = d.modifications.map { it.toModification() },
                )
            }
        }

    fun routeRealtime(raw: JsonObject, pluginId: String): TransitOutcome<RouteRealtime> =
        envelope(Capability.ROUTE_REALTIME, pluginId, raw).flatMap { data ->
            decode(Capability.ROUTE_REALTIME, pluginId) {
                val d = json.decodeFromJsonElement<RealtimeData>(data)
                RouteRealtime(
                    RouteId(d.routeId),
                    DirectionId(d.directionId),
                    d.vehicles.map { it.toVehicle() },
                    modifications = d.modifications.map { it.toModification() },
                )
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
                    modifications = d.modifications.map { it.toModification() },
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

    /** 站点层级/站台/站内路径(GTFS STATION_DETAIL 或自定义后端同形响应)。 */
    fun stationDetail(raw: JsonObject, pluginId: String): TransitOutcome<StationInfo> =
        envelope(Capability.STATION_DETAIL, pluginId, raw).flatMap { data ->
            decode(Capability.STATION_DETAIL, pluginId) {
                val d = json.decodeFromJsonElement<StationDetailData>(data)
                StationInfo(
                    station = d.station.toStop(),
                    platforms = d.platforms.map { it.toStop() },
                    entrances = d.entrances.map { it.toStop() },
                    pathways = d.pathways.map { it.toPathway() },
                    levels = d.levels.map { it.toLevel() },
                )
            }
        }

    /** 起终点票价试算(GTFS Fares v2 或自定义后端同形响应)。 */
    fun fareQuote(raw: JsonObject, pluginId: String): TransitOutcome<FareQuote> =
        envelope(Capability.FARE_QUOTE, pluginId, raw).flatMap { data ->
            decode(Capability.FARE_QUOTE, pluginId) {
                val d = json.decodeFromJsonElement<FareQuoteData>(data)
                FareQuote(
                    amount = d.amount,
                    amountText = d.amountText,
                    currency = d.currency,
                    products = d.products.map { it.toProduct() },
                    transferCount = d.transferCount,
                    description = d.description,
                )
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
internal data class RouteWire(
    val id: String,
    val name: String,
    val longName: String? = null,
    val mode: String? = null,
    val routeType: Int? = null,
    val color: String? = null,
    val textColor: String? = null,
    val agencyId: String? = null,
    val agencyName: String? = null,
    val sortOrder: Int? = null,
    val description: String? = null,
)

@Serializable
internal data class DetailData(
    val route: RouteWire,
    val directions: List<DirectionWire>,
    val modifications: List<TripModificationWire> = emptyList(),
)

@Serializable
internal data class DirectionWire(
    val id: String,
    val name: String,
    val headsign: String? = null,
    val firstBus: String? = null,
    val lastBus: String? = null,
    val fare: String? = null,
    val fareInfo: FareInfoWire? = null,
    val frequency: FrequencyWire? = null,
    val stops: List<StopOnRouteWire>,
)

@Serializable
internal data class FareInfoWire(
    val productName: String? = null,
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val description: String? = null,
    val paymentMethod: String? = null,
    val transfers: Int? = null,
    val transferDurationMinutes: Int? = null,
    val riderCategory: String? = null,
    val media: String? = null,
)

@Serializable
internal data class FrequencyWire(
    val headwaySeconds: Int? = null,
    val headwayMinSeconds: Int? = null,
    val headwayMaxSeconds: Int? = null,
    val isFrequencyBased: Boolean = true,
)

@Serializable
internal data class StopOnRouteWire(
    val id: String,
    val name: String,
    val seq: Int,
    val lat: Double? = null,
    val lon: Double? = null,
    val parentStationId: String? = null,
    val platformCode: String? = null,
    val stopCode: String? = null,
    val locationType: String? = null,
    val wheelchairBoarding: String? = null,
)

@Serializable
internal data class TripModificationWire(
    val id: String? = null,
    val routeId: String? = null,
    val directionId: String? = null,
    val tripIds: List<String> = emptyList(),
    val title: String? = null,
    val description: String? = null,
    val replacedStopIds: List<String> = emptyList(),
    val replacementStops: List<ReplacementStopWire> = emptyList(),
    val startsAt: String? = null,
    val endsAt: String? = null,
)

@Serializable
internal data class ReplacementStopWire(
    val id: String,
    val name: String,
    val seq: Int,
    val lat: Double? = null,
    val lon: Double? = null,
    val travelTimeToStopSeconds: Int? = null,
)

@Serializable
internal data class RealtimeData(
    val routeId: String,
    val directionId: String,
    val vehicles: List<VehicleWire>,
    /** 可选:实时改道/甩站/替换站点;缺省 = 空(旧后端逐位不变)。 */
    val modifications: List<TripModificationWire> = emptyList(),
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
    val lat: Double? = null,
    val lon: Double? = null,
    val bearing: Float? = null,
    val speedMps: Float? = null,
    val congestion: String? = null,
    val occupancyPercent: Int? = null,
    val licensePlate: String? = null,
    val wheelchairAccessible: String? = null,
    val carriages: List<CarriageWire> = emptyList(),
)

@Serializable
internal data class CarriageWire(
    val label: String? = null,
    val occupancyPercent: Int? = null,
)

@Serializable
internal data class ArrivalsData(
    val stop: StopWire,
    val routes: List<RouteArrivalsWire>,
    val modifications: List<TripModificationWire> = emptyList(),
)

@Serializable
internal data class StopWire(
    val id: String,
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val parentStationId: String? = null,
    val locationType: String? = null,
    val platformCode: String? = null,
    val stopCode: String? = null,
    val description: String? = null,
    val url: String? = null,
    val ttsName: String? = null,
    val wheelchairBoarding: String? = null,
    val levelId: String? = null,
    val zoneId: String? = null,
)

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
    val uncertaintyMinutes: Int? = null,
    val plate: String? = null,
    val wheelchairAccessible: String? = null,
    val occupancyPercent: Int? = null,
    val congestion: String? = null,
    val carriages: List<CarriageWire> = emptyList(),
    val platformCode: String? = null,
    val headsign: String? = null,
    val tripShortName: String? = null,
    val delaySeconds: Int? = null,
    val frequency: FrequencyWire? = null,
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
    val severity: String? = null,
    val cause: String? = null,
    val effect: String? = null,
    val url: String? = null,
    val imageUrl: String? = null,
    val imageAlt: String? = null,
    val ttsTitle: String? = null,
    val ttsBody: String? = null,
    /** 旧字段(保留兼容):单作用域对象。 */
    val scope: NoticeScopeWire? = null,
    /** 作用域选择器,元素之间 OR(GTFS-RT informed_entity 多实体语义);空 = 全局公告。 */
    val scopes: List<NoticeScopeWire> = emptyList(),
    val activePeriods: List<TimeRangeWire> = emptyList(),
)

@Serializable
internal data class NoticeScopeWire(
    val agencyIds: List<String> = emptyList(),
    val routeIds: List<String> = emptyList(),
    val routeTypes: List<Int> = emptyList(),
    val directionIds: List<String> = emptyList(),
    val tripIds: List<String> = emptyList(),
    val stopIds: List<String> = emptyList(),
)

@Serializable
internal data class TimeRangeWire(val start: String? = null, val end: String? = null)

@Serializable
internal data class StationDetailData(
    val station: StopWire,
    val platforms: List<StopWire> = emptyList(),
    val entrances: List<StopWire> = emptyList(),
    val pathways: List<PathwayWire> = emptyList(),
    val levels: List<LevelWire> = emptyList(),
)

@Serializable
internal data class PathwayWire(
    val id: String,
    val fromStopId: String,
    val toStopId: String,
    val mode: String? = null,
    val isBidirectional: Boolean = false,
    val lengthMeters: Double? = null,
    val traversalTimeSeconds: Int? = null,
    val stairCount: Int? = null,
    val maxSlope: Double? = null,
    val minWidth: Double? = null,
    val signpostedAs: String? = null,
    val reversedSignpostedAs: String? = null,
)

@Serializable
internal data class LevelWire(val id: String, val index: Double? = null, val name: String? = null)

@Serializable
internal data class FareQuoteData(
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val products: List<FareProductWire> = emptyList(),
    val transferCount: Int? = null,
    val description: String? = null,
)

@Serializable
internal data class FareProductWire(
    val id: String,
    val name: String? = null,
    val amount: Double? = null,
    val amountText: String? = null,
    val currency: String? = null,
    val mediaId: String? = null,
    val riderCategoryId: String? = null,
)

// ── wire → 领域(file 级私有,避免嵌套类访问外部成员) ────────────────────────────

private fun RouteWire.toSummary() = RouteSummary(
    id = RouteId(id),
    name = name,
    longName = longName,
    routeTypeCode = routeType,
    mode = routeModeOf(mode),
    color = color?.takeIf { it.isNotBlank() },
    textColor = textColor?.takeIf { it.isNotBlank() },
    agencyId = agencyId,
    agencyName = agencyName,
    sortOrder = sortOrder,
    description = description,
)

/** 经度/纬度必须成对出现;只给一个视为坏数据(不能拿 0 兜底,否则城市中心跑偏到几内亚湾)。 */
private fun CityWire.toCity() = CityInfo(
    id = id,
    name = name,
    region = region?.takeIf { it.isNotBlank() },
    center = if (lat != null && lon != null) GeoPoint(lat, lon) else null,
)

private fun StopWire.toStop() = StopSummary(
    id = StopId(id),
    name = name,
    position = latLon(lat, lon),
    parentStationId = parentStationId?.let(::StopId),
    locationType = stopLocationTypeOf(locationType),
    platformCode = platformCode,
    stopCode = stopCode,
    description = description,
    url = url,
    ttsName = ttsName,
    wheelchairBoarding = wheelchairOf(wheelchairBoarding),
    levelId = levelId,
    zoneId = zoneId,
)

private fun DirectionWire.toDirection(pluginId: String): RouteDirection {
    val domainStops: List<StopOnRoute> = stops.map { w ->
        StopOnRoute(
            stopId = StopId(w.id),
            name = w.name,
            seq = w.seq,
            position = latLon(w.lat, w.lon),
            parentStationId = w.parentStationId?.let(::StopId),
            platformCode = w.platformCode,
            stopCode = w.stopCode,
            locationType = stopLocationTypeOf(w.locationType),
            wheelchairBoarding = wheelchairOf(w.wheelchairBoarding),
        )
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
        fareInfo = fareInfo?.toFareInfo(),
        frequency = frequency?.toFrequencyInfo(),
        stops = domainStops,
    )
}

private fun FareInfoWire.toFareInfo() = FareInfo(
    productName = productName,
    amount = amount,
    amountText = amountText,
    currency = currency,
    description = description,
    paymentMethod = farePaymentMethodOf(paymentMethod),
    transfers = transfers,
    transferDurationMinutes = transferDurationMinutes,
    riderCategory = riderCategory,
    media = media,
)

private fun FrequencyWire.toFrequencyInfo() = FrequencyInfo(
    headwaySeconds = headwaySeconds,
    headwayMinSeconds = headwayMinSeconds,
    headwayMaxSeconds = headwayMaxSeconds,
    isFrequencyBased = isFrequencyBased,
)

private fun VehicleWire.toVehicle() = BusOnRoute(
    vehicleId = VehicleId(id),
    label = label,
    atStopSeq = atStopSeq,
    status = statusOf(status),
    occupancy = occupancyOf(occupancy),
    eta = etaOf(etaMinutes, scheduledAt, null),
    position = latLon(lat, lon),
    bearing = bearing,
    speedMps = speedMps,
    stopId = stopId?.let(::StopId),
    congestion = congestionOf(congestion),
    occupancyPercent = occupancyPercent?.coerceIn(0, 100),
    licensePlate = licensePlate,
    wheelchairAccessible = wheelchairOf(wheelchairAccessible),
    carriages = carriages.map { it.toCarriage() },
)

private fun ArrivalWire.toArrival() = Arrival(
    vehicleId = id?.let(::VehicleId),
    vehicleLabel = label,
    eta = etaOf(etaMinutes, scheduledAt, etaText) ?: Eta.Unknown,
    stopsAway = stopsAway,
    occupancy = occupancyOf(occupancy),
    uncertaintyMinutes = uncertaintyMinutes?.coerceAtLeast(0),
    vehiclePlate = plate,
    wheelchairAccessible = wheelchairOf(wheelchairAccessible),
    occupancyPercent = occupancyPercent?.coerceIn(0, 100),
    congestion = congestionOf(congestion),
    carriages = carriages.map { it.toCarriage() },
    platformCode = platformCode,
    headsign = headsign,
    tripShortName = tripShortName,
    delaySeconds = delaySeconds,
    frequency = frequency?.toFrequencyInfo(),
)

private fun NoticeWire.toNotice() = Notice(
    id = id,
    title = title,
    body = body,
    publishedAt = publishedAt?.let { parseInstant(it) },
    pinned = isPinned,
    severity = severityOf(severity),
    cause = causeOf(cause),
    effect = effectOf(effect),
    url = url,
    imageUrl = imageUrl,
    imageAlt = imageAlt,
    ttsTitle = ttsTitle,
    ttsBody = ttsBody,
    // 新 scopes 优先;旧单 scope 字段视为唯一实体(major 内 additive,双字段并存期)。
    // 空 scope 对象 = 全局公告(transit-api-v1 §Notices),解码期丢弃空元素,不进作用域匹配。
    scopes = (scopes.ifEmpty { listOfNotNull(scope) })
        .map { it.toScope() }
        .filterNot { it.isEmpty },
    activePeriods = activePeriods.map { it.toTimeRange() },
)

private fun CarriageWire.toCarriage() = CarriageOccupancy(
    label = label,
    occupancyPercent = occupancyPercent?.coerceIn(0, 100),
)

private fun NoticeScopeWire.toScope() = NoticeScope(
    agencyIds = agencyIds.toSet(),
    routeIds = routeIds.map(::RouteId).toSet(),
    routeTypes = routeTypes.toSet(),
    directionIds = directionIds.map(::DirectionId).toSet(),
    tripIds = tripIds.toSet(),
    stopIds = stopIds.map(::StopId).toSet(),
)

private fun TimeRangeWire.toTimeRange() = TimeRange(
    start = start?.let { parseInstant(it) },
    end = end?.let { parseInstant(it) },
)

private fun PathwayWire.toPathway() = Pathway(
    id = id,
    fromStopId = StopId(fromStopId),
    toStopId = StopId(toStopId),
    mode = pathwayModeOf(mode),
    isBidirectional = isBidirectional,
    lengthMeters = lengthMeters,
    traversalTimeSeconds = traversalTimeSeconds,
    stairCount = stairCount,
    maxSlope = maxSlope,
    minWidth = minWidth,
    signpostedAs = signpostedAs,
    reversedSignpostedAs = reversedSignpostedAs,
)

private fun LevelWire.toLevel() = StationLevel(id = id, index = index, name = name)

private fun FareProductWire.toProduct() = FareProduct(
    id = id,
    name = name,
    amount = amount,
    amountText = amountText,
    currency = currency,
    mediaId = mediaId,
    riderCategoryId = riderCategoryId,
)

private fun TripModificationWire.toModification() = TripModification(
    id = id,
    routeId = routeId?.let(::RouteId),
    directionId = directionId?.let(::DirectionId),
    tripIds = tripIds,
    title = title,
    description = description,
    replacedStopIds = replacedStopIds.map(::StopId),
    replacementStops = replacementStops.map { it.toReplacementStop() },
    startsAt = startsAt?.let { parseInstant(it) },
    endsAt = endsAt?.let { parseInstant(it) },
)

private fun ReplacementStopWire.toReplacementStop() = ReplacementStop(
    stop = StopOnRoute(
        stopId = StopId(id),
        name = name,
        seq = seq,
        position = latLon(lat, lon),
    ),
    travelTimeToStopSeconds = travelTimeToStopSeconds,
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

private fun routeModeOf(raw: String?): RouteMode? = when (raw) {
    "tram" -> RouteMode.TRAM
    "subway" -> RouteMode.SUBWAY
    "rail" -> RouteMode.RAIL
    "bus" -> RouteMode.BUS
    "ferry" -> RouteMode.FERRY
    "cable_tram" -> RouteMode.CABLE_TRAM
    "aerial_lift" -> RouteMode.AERIAL_LIFT
    "funicular" -> RouteMode.FUNICULAR
    "trolleybus" -> RouteMode.TROLLEYBUS
    "monorail" -> RouteMode.MONORAIL
    "other" -> RouteMode.OTHER
    else -> null
}

private fun wheelchairOf(raw: String?): WheelchairAccessibility = when (raw) {
    "accessible" -> WheelchairAccessibility.ACCESSIBLE
    "not_accessible" -> WheelchairAccessibility.NOT_ACCESSIBLE
    else -> WheelchairAccessibility.UNKNOWN
}

private fun congestionOf(raw: String?): Congestion? = when (raw) {
    "low" -> Congestion.LOW
    "moderate" -> Congestion.MODERATE
    "heavy" -> Congestion.HEAVY
    "severe" -> Congestion.SEVERE
    else -> null
}

private fun stopLocationTypeOf(raw: String?): StopLocationType = when (raw) {
    "station" -> StopLocationType.STATION
    "entrance" -> StopLocationType.ENTRANCE
    "generic_node" -> StopLocationType.GENERIC_NODE
    "boarding_area" -> StopLocationType.BOARDING_AREA
    else -> StopLocationType.STOP
}

private fun pathwayModeOf(raw: String?): PathwayMode = when (raw) {
    "walkway" -> PathwayMode.WALKWAY
    "stairs" -> PathwayMode.STAIRS
    "moving_sidewalk" -> PathwayMode.MOVING_SIDEWALK
    "escalator" -> PathwayMode.ESCALATOR
    "elevator" -> PathwayMode.ELEVATOR
    "fare_gate" -> PathwayMode.FARE_GATE
    "exit_gate" -> PathwayMode.EXIT_GATE
    else -> PathwayMode.UNKNOWN
}

private fun farePaymentMethodOf(raw: String?): FarePaymentMethod? = when (raw) {
    "on_board" -> FarePaymentMethod.ON_BOARD
    "before_boarding" -> FarePaymentMethod.BEFORE_BOARDING
    "unknown" -> FarePaymentMethod.UNKNOWN
    else -> null
}

private fun severityOf(raw: String?): NoticeSeverity = when (raw) {
    "info" -> NoticeSeverity.INFO
    "warning" -> NoticeSeverity.WARNING
    "severe" -> NoticeSeverity.SEVERE
    else -> NoticeSeverity.UNKNOWN
}

private fun causeOf(raw: String?): NoticeCause = when (raw) {
    "other" -> NoticeCause.OTHER
    "technical_problem" -> NoticeCause.TECHNICAL_PROBLEM
    "strike" -> NoticeCause.STRIKE
    "demonstration" -> NoticeCause.DEMONSTRATION
    "accident" -> NoticeCause.ACCIDENT
    "holiday" -> NoticeCause.HOLIDAY
    "weather" -> NoticeCause.WEATHER
    "maintenance" -> NoticeCause.MAINTENANCE
    "construction" -> NoticeCause.CONSTRUCTION
    "police_activity" -> NoticeCause.POLICE_ACTIVITY
    "medical_emergency" -> NoticeCause.MEDICAL_EMERGENCY
    else -> NoticeCause.UNKNOWN
}

private fun effectOf(raw: String?): NoticeEffect = when (raw) {
    "no_service" -> NoticeEffect.NO_SERVICE
    "reduced_service" -> NoticeEffect.REDUCED_SERVICE
    "significant_delays" -> NoticeEffect.SIGNIFICANT_DELAYS
    "detour" -> NoticeEffect.DETOUR
    "additional_service" -> NoticeEffect.ADDITIONAL_SERVICE
    "modified_service" -> NoticeEffect.MODIFIED_SERVICE
    "other" -> NoticeEffect.OTHER
    "stop_moved" -> NoticeEffect.STOP_MOVED
    "no_effect" -> NoticeEffect.NO_EFFECT
    "accessibility_issue" -> NoticeEffect.ACCESSIBILITY_ISSUE
    else -> NoticeEffect.UNKNOWN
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
