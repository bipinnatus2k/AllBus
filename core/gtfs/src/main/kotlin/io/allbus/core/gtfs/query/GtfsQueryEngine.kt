package io.allbus.core.gtfs.query

import io.allbus.core.gtfs.fare.FareEngine
import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.gtfs.index.ScheduledDeparture
import io.allbus.core.gtfs.rt.RtAlert
import io.allbus.core.gtfs.rt.RtEntitySelector
import io.allbus.core.gtfs.rt.RtModification
import io.allbus.core.gtfs.rt.RtReplacementStop
import io.allbus.core.gtfs.rt.RtStopSelector
import io.allbus.core.gtfs.rt.RtStopTime
import io.allbus.core.gtfs.rt.RtTimeRange
import io.allbus.core.gtfs.rt.RtTrip
import io.allbus.core.gtfs.rt.RtTripModifications
import io.allbus.core.gtfs.rt.RtTripUpdate
import io.allbus.core.gtfs.rt.RtVehicle
import io.allbus.core.gtfs.time.GtfsTime
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.CarriageOccupancy
import io.allbus.core.model.Congestion
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Occupancy
import io.allbus.core.model.Page
import io.allbus.core.model.ReplacementStop
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TimeRange
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.TripModification
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.WheelchairAccessibility
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.ceil

/** 实体需求(L8 按 PollKey 取 feed:routeRealtime→VEHICLES、stopArrivals→TRIP_UPDATES、notices→ALERTS)。 */
enum class RtNeed { VEHICLES, TRIP_UPDATES, ALERTS }

/** RT 快照注入点(docs/gtfs-native.md §7/§8):设备=按需 TTL 缓存 / devserver=主动轮询 / 测试=脚本序列。 */
fun interface RtSource {
    suspend fun snapshot(needs: Set<RtNeed>): GtfsRtSnapshot?
}

class GtfsRtSnapshot(
    val vehicles: List<RtVehicle>,
    val tripUpdates: List<RtTripUpdate>,
    val alerts: List<RtAlert>,
    val fetchedAtMs: Long,
    val stale: Boolean,
    /** FeedEntity.trip_modifications(field 8);空 = feed 未携带或后端不支持。 */
    val tripModifications: List<RtTripModifications> = emptyList(),
) {
    /** SEVERE(severity_raw=4)置顶、发布时间降序、id 升序;排序只随快照做一次(分页复用)。 */
    val sortedAlerts: List<RtAlert> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        alerts.sortedWith(
            compareByDescending<RtAlert> { it.severityRaw == 4 }
                .thenByDescending { it.activeStartMs ?: Long.MIN_VALUE }
                .thenBy { it.id },
        )
    }
}

/**
 * 六 op GTFS 语义的唯一所在(docs/gtfs-native.md §7):全部映射决策与错误矩阵集中于此;
 * GtfsBackend(设备壳)与 devserver 的 GtfsTransitApi 都是它外面的薄适配器。
 * 时间归宿主:引擎只读注入的 [clock],无定时器;RT 新鲜度由壳(stale 标记)裁定。
 */
@Suppress("TooManyFunctions") // 六 op + 票价试算 + RT 映射集中一处,语义单点优先于函数数
class GtfsQueryEngine(
    private val index: GtfsStaticIndex,
    private val rt: RtSource,
    private val clock: Clock,
    private val arrivalsHorizon: Duration = Duration.ofMinutes(180),
) {

    // ── 静态类 op(工单 18:直读索引的三个包装已删;壳/devserver 各自直读 [GtfsStaticIndex]) ──

    /**
     * 起终点票价试算(Fares v2 优先,无规则命中回落 v1):
     * - feed 没有票价表 → Unsupported(FARE_QUOTE);
     * - 未知站点/线路 → Empty;
     * - 有票价表但无匹配规则 → Empty。
     */
    fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> {
        val tables = index.fareTables ?: return TransitOutcome.Err(TransitError.Unsupported(Capability.FARE_QUOTE))
        if (index.stopIdxByRawId[query.fromStopId.raw] == null ||
            index.stopIdxByRawId[query.toStopId.raw] == null
        ) {
            return TransitOutcome.Err(TransitError.Empty)
        }
        val routeId = query.routeId
        if (routeId != null && index.routeIdxByRawId[routeId.raw] == null) {
            return TransitOutcome.Err(TransitError.Empty)
        }
        val zone = index.feedInfo.timezone
        val engine = FareEngine(tables, index.calendar, zone)
        val resolvedRoute = routeId ?: resolveRouteFor(query)
        val quote = engine.quote(query.copy(routeId = resolvedRoute))
            ?: return TransitOutcome.Err(TransitError.Empty)
        return TransitOutcome.Ok(quote)
    }

    /** routeId 缺省时:找同时经停起终点的线路(有方向时校验站序,and to 在 from 之后)。 */
    private fun resolveRouteFor(query: FareQuery): RouteId? {
        val fromRoutes = index.routesServing(query.fromStopId)
        val toRoutes = index.routesServing(query.toStopId)
        val candidates = fromRoutes.map { it.routeId }.distinct()
            .filter { r -> toRoutes.any { it.routeId == r } }
        if (candidates.isEmpty()) return null
        for (candidate in candidates) {
            val detail = index.routeDetail(candidate) ?: continue
            val directionId = query.directionId
            val directions = if (directionId != null) {
                detail.directions.filter { it.id == directionId }
            } else {
                detail.directions
            }
            if (directions.any { d ->
                    val from = d.stop(query.fromStopId)
                    val to = d.stop(query.toStopId)
                    from != null && to != null && from.seq < to.seq
                }
            ) {
                return candidate
            }
        }
        return candidates.firstOrNull()
    }

    // ── routeRealtime:VP → BusOnRoute(投影/剔除/映射) ──

    suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime> {
        val routeIdx = index.routeIdxByRawId[routeId.raw] ?: return TransitOutcome.Err(TransitError.Empty)
        val dirIdx = index.routes[routeIdx].directions.indexOfFirst { it.label == directionId.raw }
        if (dirIdx < 0) return TransitOutcome.Err(TransitError.Empty)
        val snap = rt.snapshot(setOf(RtNeed.VEHICLES)) ?: return errRealtimeUnavailable()
        if (snap.stale) return errRealtimeUnavailable()
        val nowMs = clock.millis()
        val vehicles = snap.vehicles.mapNotNull { v -> mapVehicle(v, routeId.raw, directionId.raw, nowMs) }
        val modifications = mapTripModificationsForDirection(snap, routeId, directionId)
        return TransitOutcome.Ok(RouteRealtime(routeId, directionId, vehicles, modifications))
    }

    private fun errRealtimeUnavailable(): TransitOutcome<RouteRealtime> =
        TransitOutcome.Err(TransitError.Network(retryAfterMs = 30_000))

    private fun mapVehicle(v: RtVehicle, routeId: String, directionId: String, nowMs: Long): BusOnRoute? {
        val trip = v.trip ?: return null
        val tripId = trip.tripId ?: return null
        val tripIdx = index.tripIdxByRawId[tripId] ?: return null
        val rec = index.trips[tripIdx]
        // TripDescriptor 的 route_id/direction_id 可选(GTFS-RT spec):缺失时回退静态行程解析
        val resolvedRouteId = trip.routeId ?: index.dict[index.routes[rec.routeIdx].idRef]
        if (resolvedRouteId != routeId) return null
        if (rec.directionIdx < 0) return null
        val resolvedDir = trip.directionId?.toString() ?: index.routes[rec.routeIdx].directions[rec.directionIdx].label
        if (resolvedDir != directionId) return null
        // 过期车剔除(docs §7.2:timestamp 超 10 分钟)
        val tsMs = v.timestampMs
        if (tsMs != null && nowMs - tsMs > 10 * 60_000) return null
        val status = when (v.statusRaw) {
            1 -> VehicleStatus.AT_STOP // STOPPED_AT
            0, 2, null -> VehicleStatus.MOVING // INCOMING_AT / IN_TRANSIT_TO(proto 缺省)
            else -> VehicleStatus.OFFLINE
        }
        // 优先 current_stop_sequence;只有 stop_id 的 feed 经静态索引投影到众数 pattern
        val atStopSeq = projectToPattern(tripId, v.currentStopSeq)
            ?: v.stopId?.let { projectStopIdToPattern(tripId, it) }
            ?: return null // 两种定位都缺失/未命中 → 跳过
        val position = v.position
        return BusOnRoute(
            vehicleId = io.allbus.core.model.VehicleId(v.vehicleId ?: tripId),
            label = v.vehicleLabel ?: tripId,
            atStopSeq = atStopSeq,
            status = status,
            occupancy = mapOccupancy(v.occupancyRaw),
            eta = null,
            position = position?.let { GeoPoint(it.latitude.toDouble(), it.longitude.toDouble()) },
            bearing = position?.bearing,
            speedMps = position?.speed,
            stopId = v.stopId?.let(::StopId),
            congestion = mapCongestion(v.congestionRaw),
            occupancyPercent = v.occupancyPercent?.coerceIn(0, 100),
            licensePlate = v.licensePlate,
            wheelchairAccessible = mapWheelchair(v.wheelchairRaw),
            carriages = v.carriages.map { CarriageOccupancy(it.label, it.occupancyPercent?.coerceIn(0, 100)) },
        )
    }

    // ── TripModifications:feed 原始记录 → 领域改道(按所选静态行程的线路/方向过滤) ──

    private fun mapTripModificationsForDirection(
        snap: GtfsRtSnapshot,
        routeId: RouteId,
        directionId: DirectionId,
    ): List<TripModification> {
        if (snap.tripModifications.isEmpty()) return emptyList()
        val directionStops = index.routeDetail(routeId)?.direction(directionId)?.stops.orEmpty()
        val alerts = snap.alerts.associateBy { it.id }
        val out = ArrayList<TripModification>()
        for (entity in snap.tripModifications) {
            val matchingTrips = resolveSelectedTrips(entity)
                .filter { (_, tripIdx) ->
                    val rec = index.trips[tripIdx]
                    rec.directionIdx >= 0 &&
                        index.dict[index.routes[rec.routeIdx].idRef] == routeId.raw &&
                        index.directionLabel(rec.routeIdx, rec.directionIdx) == directionId.raw
                }
            if (matchingTrips.isEmpty()) continue
            val tripIds = matchingTrips.map { it.first }
            val sampleTripIdx = matchingTrips.first().second
            for (m in entity.modifications) {
                out.add(
                    buildDomainModification(
                        m = m,
                        alerts = alerts,
                        fallbackAlertId = entity.modifications.firstNotNullOfOrNull { it.serviceAlertId },
                        tripIds = tripIds,
                        routeId = routeId,
                        directionId = directionId,
                        directionStops = directionStops,
                        sampleTripIdx = sampleTripIdx,
                    ),
                )
            }
        }
        return out
    }

    /** 影响某站的改道(选中站被替换/新增):StopArrivals 角标/详情可用的最小投影。 */
    private fun mapTripModificationsForStop(
        snap: GtfsRtSnapshot,
        stopId: StopId,
        filterRouteId: RouteId?,
    ): List<TripModification> {
        if (snap.tripModifications.isEmpty()) return emptyList()
        val alerts = snap.alerts.associateBy { it.id }
        val out = ArrayList<TripModification>()
        for (entity in snap.tripModifications) {
            val allResolved = resolveSelectedTrips(entity)
            val resolved = if (filterRouteId == null) {
                allResolved
            } else {
                allResolved.filter { (_, tripIdx) ->
                    val rec = index.trips[tripIdx]
                    index.dict[index.routes[rec.routeIdx].idRef] == filterRouteId.raw
                }
            }
            if (filterRouteId != null && resolved.isEmpty()) continue
            for (m in entity.modifications) {
                val replaced = listOfNotNull(
                    selectorStopId(m.startStopSelector, resolved.firstOrNull()?.second),
                    selectorStopId(m.endStopSelector, resolved.firstOrNull()?.second),
                ).distinct()
                val affectsStop = replaced.any { it == stopId } ||
                    m.replacementStops.any { it.stopId == stopId.raw }
                if (!affectsStop) continue
                val rec = resolved.firstOrNull()?.let { index.trips[it.second] }
                val routeId = rec?.let { index.routeSummary(it.routeIdx).id }
                val directionId = rec?.takeIf { it.directionIdx >= 0 }?.let {
                    DirectionId(index.directionLabel(it.routeIdx, it.directionIdx))
                }
                val directionStops = if (routeId != null && directionId != null) {
                    index.routeDetail(routeId)?.direction(directionId)?.stops.orEmpty()
                } else {
                    emptyList()
                }
                out.add(
                    buildDomainModification(
                        m = m,
                        alerts = alerts,
                        fallbackAlertId = entity.modifications.firstNotNullOfOrNull { it.serviceAlertId },
                        tripIds = resolved.map { it.first },
                        routeId = routeId,
                        directionId = directionId,
                        directionStops = directionStops,
                        sampleTripIdx = resolved.firstOrNull()?.second,
                    ),
                )
            }
        }
        return out
    }

    private fun resolveSelectedTrips(entity: RtTripModifications): List<Pair<String, Int>> =
        entity.selectedTrips.asSequence()
            .flatMap { it.tripIds.asSequence() }
            .distinct()
            .mapNotNull { id -> index.tripIdxByRawId[id]?.let { id to it } }
            .toList()

    @Suppress("LongParameterList") // 改道投影的上下文全部来自同一 feed 实体,拆对象反而增加噪音
    private fun buildDomainModification(
        m: RtModification,
        alerts: Map<String, RtAlert>,
        fallbackAlertId: String?,
        tripIds: List<String>,
        routeId: RouteId?,
        directionId: DirectionId?,
        directionStops: List<StopOnRoute>,
        sampleTripIdx: Int?,
    ): TripModification {
        val alert = (m.serviceAlertId ?: fallbackAlertId)?.let(alerts::get)
        val replaced = listOfNotNull(
            selectorStopId(m.startStopSelector, sampleTripIdx),
            selectorStopId(m.endStopSelector, sampleTripIdx),
        ).distinct()
        val replacements = m.replacementStops.mapIndexedNotNull { seq, rs ->
            replacementStopAt(rs, seq, directionStops)
        }
        return TripModification(
            id = m.serviceAlertId ?: tripIds.firstOrNull(),
            routeId = routeId,
            directionId = directionId,
            tripIds = tripIds,
            title = cleanAlertText(alert?.title),
            description = cleanAlertText(alert?.body),
            replacedStopIds = replaced,
            replacementStops = replacements,
            startsAt = m.lastModifiedTimeMs?.let(Instant::ofEpochMilli),
        )
    }

    /** StopSelector:stop_id 优先;仅给 stop_sequence 时按行程行解析回 stop_id。 */
    private fun selectorStopId(selector: RtStopSelector?, tripIdx: Int?): StopId? {
        if (selector == null) return null
        selector.stopId?.takeIf { it.isNotBlank() }?.let { return StopId(it) }
        val seq = selector.stopSequence ?: return null
        val ti = tripIdx ?: return null
        val row = tripRowForSequence(ti, seq) ?: return null
        return StopId(index.dict[index.rowStop[row]])
    }

    /** ReplacementStop:优先方向内静态 StopOnRoute(站名/坐标),未知站回退 stops.txt 摘要或原始 id。 */
    private fun replacementStopAt(
        rs: RtReplacementStop,
        seq: Int,
        directionStops: List<StopOnRoute>,
    ): ReplacementStop? {
        val raw = rs.stopId?.takeIf { it.isNotBlank() } ?: return null
        val base = directionStops.firstOrNull { it.stopId.raw == raw }
            ?: index.stopByRawId(StopId(raw))?.let { s ->
                StopOnRoute(
                    stopId = s.id,
                    name = s.name,
                    seq = seq,
                    position = s.position,
                    parentStationId = s.parentStationId,
                    platformCode = s.platformCode,
                    stopCode = s.stopCode,
                    locationType = s.locationType,
                    wheelchairBoarding = s.wheelchairBoarding,
                )
            }
            ?: StopOnRoute(StopId(raw), raw, seq)
        return ReplacementStop(stop = base.copy(seq = seq), travelTimeToStopSeconds = rs.travelTimeToStopSec)
    }

    /** feed stop_id → 众数 pattern 下标(无 current_stop_sequence 的 feed;不在 pattern → null)。 */
    private fun projectStopIdToPattern(tripId: String, stopId: String): Int? {
        val tripIdx =
            index.tripIdxByRawId[tripId] ?: return null
        val rec = index.trips[tripIdx]
        if (rec.directionIdx < 0) return null
        val stopIdx = index.stopIdxByRawId[stopId] ?: return null
        return index.routes[rec.routeIdx].directions[rec.directionIdx].positionOf(stopIdx).takeIf { it >= 0 }
    }

    /** feed stop_sequence → 众数 pattern 下标(输入序 = seq 序;环线取最近出现,v1 文档口径)。 */
    private fun projectToPattern(tripId: String?, feedSeq: Int?): Int? {
        if (tripId == null || feedSeq == null || feedSeq < 0) return null
        val tripIdx = index.tripIdxByRawId[tripId] ?: return null
        val rec = index.trips[tripIdx]
        if (rec.directionIdx < 0) return null
        val from = index.tripStart[tripIdx]
        val row = tripRowForSequence(tripIdx, feedSeq) ?: return null
        val stopIdx = index.rowStop[row]
        // 环线多次出现:取距 trip 自身位置最近的出现(docs §7.1)
        var best = -1
        var bestDist = Int.MAX_VALUE
        val modal = index.routes[rec.routeIdx].directions[rec.directionIdx].modalStops
        for (i in modal.indices) {
            if (modal[i] == stopIdx) {
                val d = Math.abs(i - (row - from))
                if (d < bestDist) {
                    bestDist = d
                    best = i
                }
            }
        }
        return best.takeIf { it >= 0 }
    }

    /** GTFS stop_sequence 原值 → 行程行下标(1 基/非连续安全);无匹配时退化为段内下标。 */
    private fun tripRowForSequence(tripIdx: Int, seq: Int): Int? {
        val from = index.tripStart[tripIdx]
        val to = index.tripStart[tripIdx + 1]
        for (r in from until to) if (index.rowSeq[r] == seq) return r
        val byIndex = from + seq
        return byIndex.takeIf { it in from until to }
    }

    private fun mapOccupancy(raw: Int?): Occupancy? = when (raw) {
        0, 1 -> Occupancy.EMPTY // EMPTY / MANY_SEATS_AVAILABLE
        2 -> Occupancy.FEW // FEW_SEATS_AVAILABLE
        3 -> Occupancy.MANY // STANDING_ROOM_ONLY
        4, 5 -> Occupancy.FULL // CRUSHED / FULL
        else -> null // 6/7/8/未知 → null
    }

    /** CongestionLevel{0 UNKNOWN,1 RUNNING_SMOOTHLY,2 STOP_AND_GO,3 CONGESTION,4 SEVERE}。 */
    private fun mapCongestion(raw: Int?): Congestion? = when (raw) {
        1 -> Congestion.LOW
        2 -> Congestion.MODERATE
        3 -> Congestion.HEAVY
        4 -> Congestion.SEVERE
        else -> null
    }

    /** VehicleDescriptor.wheelchair_accessible{0 UNKNOWN,1 ACCESSIBLE,2 NOT_ACCESSIBLE}。 */
    private fun mapWheelchair(raw: Int?): WheelchairAccessibility? = when (raw) {
        0 -> WheelchairAccessibility.UNKNOWN
        1 -> WheelchairAccessibility.ACCESSIBLE
        2 -> WheelchairAccessibility.NOT_ACCESSIBLE
        else -> null
    }

    // ── stopArrivals:TU 预测 → 降级时刻表 → 空/收班裁定 ──

    @Suppress("CyclomaticComplexMethod", "LongMethod") // 预测/时刻表/收班三段降级的集中判定
    suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals> {
        val stopIdx = index.stopIdxByRawId[stopId.raw] ?: return TransitOutcome.Err(TransitError.Empty)
        val now = clock.instant()
        val nowMs = clock.millis()
        val stop = index.stopByRawId(stopId)
            ?: StopSummary(stopId, stopId.raw)

        class Group(val route: RouteSummary, val directionId: DirectionId) {
            val arrivals = LinkedHashMap<String, Arrival>() // tripId → 最早
        }
        // 分组数 = 该站线路数(通常 < 20):线性查表,避免每个 TU 拼字符串键。
        val groups = ArrayList<Group>()

        fun groupFor(route: RouteSummary, dir: DirectionId): Group {
            groups.firstOrNull { it.route.id == route.id && it.directionId == dir }?.let { return it }
            return Group(route, dir).also { groups.add(it) }
        }

        val snap = rt.snapshot(setOf(RtNeed.TRIP_UPDATES))
        val modifications = if (snap != null && !snap.stale) {
            mapTripModificationsForStop(snap, stopId, routeId)
        } else {
            emptyList()
        }
        if (snap != null && !snap.stale) {
            val vByTrip = HashMap<String, RtVehicle>()
            val vPosByTrip = HashMap<String, Int>()
            val vByInstance = HashMap<String, RtVehicle>()
            val vPosByInstance = HashMap<String, Int>()
            for (v in snap.vehicles) {
                val tid = v.trip?.tripId ?: continue
                val trip = v.trip
                val instance = instanceKey(tid, trip.startTime, trip.startDate)
                vByTrip[tid] = v
                vByInstance[instance] = v
                // 位置投影:current_stop_sequence 优先;只有 stop_id 的 feed 按静态索引解析
                val pos = projectToPattern(tid, v.currentStopSeq)
                    ?: v.stopId?.let { projectStopIdToPattern(tid, it) }
                if (pos != null) {
                    vPosByTrip[tid] = pos
                    vPosByInstance[instance] = pos
                }
            }
            for (tu in snap.tripUpdates) {
                val trip = tu.trip ?: continue
                if (trip.scheduleRelationshipRaw == 3) continue // CANCELED 整行程跳过(§7.2)
                val tripId = trip.tripId
                val tripIdx = tripId?.let { index.tripIdxByRawId[it] }
                val routeIdx: Int
                val dirIdx: Int
                if (tripIdx != null) {
                    val rec = index.trips[tripIdx]
                    routeIdx = rec.routeIdx
                    // route_id 可选:缺失时回退静态行程
                    val resolvedRouteId = trip.routeId ?: index.dict[index.routes[routeIdx].idRef]
                    if (routeId != null && resolvedRouteId != routeId.raw) continue
                    // direction_id 可选:缺失时回退静态行程方向
                    dirIdx = trip.directionId
                        ?.let { d -> index.routes[routeIdx].directions.indexOfFirst { it.label == d.toString() } }
                        ?: rec.directionIdx
                } else {
                    // 静态未知 trip(如 feed 版本漂移):退回 descriptor 的 route/direction,
                    // 仍可按 stop_id 展示绝对时刻预测;delay-only/投影/stopsAway 不可用。
                    val descriptorRouteId = trip.routeId ?: continue
                    if (routeId != null && descriptorRouteId != routeId.raw) continue
                    routeIdx = index.routeIdxByRawId[descriptorRouteId] ?: continue
                    dirIdx = trip.directionId
                        ?.let { d -> index.routes[routeIdx].directions.indexOfFirst { it.label == d.toString() } }
                        ?: -1
                }
                if (dirIdx < 0) continue
                val route = index.routeSummary(routeIdx)
                val dir = DirectionId(index.routes[routeIdx].directions[dirIdx].label)
                val g = groupFor(route, dir)
                // 频率制实例以 start_time/start_date 区分;VP join 优先匹配同实例,再回退 trip。
                val instance = tripId?.let { instanceKey(it, trip.startTime, trip.startDate) }
                val vp = instance?.let { vByInstance[it] } ?: tripId?.let { vByTrip[it] }
                val serviceDay = serviceDayOf(trip, now)
                for (st in tu.stopTimes) {
                    if (st.scheduleRelationshipRaw == 1) continue // SKIPPED 跳过
                    // 站点匹配:stop_id 优先;仅给 stop_sequence 的 feed(Ełk)按行程行映射
                    val matches = when {
                        st.stopId != null -> st.stopId == stopId.raw
                        st.stopSequence != null && tripIdx != null -> {
                            val row = tripRowForSequence(tripIdx, st.stopSequence)
                            row != null && index.rowStop[row] == stopIdx
                        }
                        else -> false
                    }
                    if (!matches) continue
                    val predictedMs = predictedTimeMs(st, trip, serviceDay) ?: continue
                    val eta = etaFrom(predictedMs, nowMs)
                    // 命中后才查 pattern 位置(方向内 O(1) 预计算表),不匹配的 TU 零成本
                    val stopPatternPos = index.routes[routeIdx].directions[dirIdx].positionOf(stopIdx)
                        .takeIf { it >= 0 }
                    val vehiclePos = instance?.let { vPosByInstance[it] } ?: tripId?.let { vPosByTrip[it] }
                    val key = instance ?: "unknown"
                    val existing = g.arrivals[key]
                    if (existing == null || etaOrder(eta) < etaOrder(existing.eta)) {
                        g.arrivals[key] = Arrival(
                            vehicleId = (tu.vehicle?.vehicleId ?: vp?.vehicleId ?: tripId)
                                ?.let { io.allbus.core.model.VehicleId(it) },
                            vehicleLabel = tu.vehicle?.vehicleLabel ?: vp?.vehicleLabel,
                            eta = eta,
                            stopsAway = stopsAway(stopPatternPos, vehiclePos),
                            occupancy = mapOccupancy(st.departureOccupancyRaw) ?: mapOccupancy(vp?.occupancyRaw),
                            uncertaintyMinutes = uncertaintyMinutesOf(st),
                            vehiclePlate = tu.vehicle?.licensePlate ?: vp?.licensePlate,
                            wheelchairAccessible = mapWheelchair(tu.vehicle?.wheelchairRaw)
                                ?: mapWheelchair(vp?.wheelchairRaw),
                            occupancyPercent = vp?.occupancyPercent?.coerceIn(0, 100),
                            congestion = mapCongestion(vp?.congestionRaw),
                            carriages = vp?.carriages.orEmpty().map {
                                CarriageOccupancy(it.label, it.occupancyPercent?.coerceIn(0, 100))
                            },
                            // assigned_stop_id 优先解析为静态站台码,未知站回退原始 id
                            platformCode = st.assignedStopId?.let { assigned ->
                                index.stopPlatformCode(assigned) ?: assigned
                            },
                            headsign = st.stopHeadsign ?: tu.tripProperties?.tripHeadsign,
                            tripShortName = tu.tripProperties?.tripShortName,
                            delaySeconds = delaySecondsOf(st, tripIdx, stopIdx, predictedMs, serviceDay),
                            frequency = null, // 仅 TripDescriptor.start_time 无法还原 headway
                        )
                    }
                }
            }
        }
        // 降级时刻表:RT 缺失/过期,或全部预测落空时补齐时刻表班次
        if (groups.all { it.arrivals.isEmpty() }) {
            val deps: List<ScheduledDeparture> = index.scheduledDepartures(stopId, now, arrivalsHorizon, 100)
            val filtered = routeId?.let { r -> deps.filter { it.route.id == r } } ?: deps
            for (d in filtered) {
                val g = groupFor(d.route, d.directionId)
                g.arrivals["sched-${d.at}"] = Arrival(eta = Eta.Scheduled(d.at), frequency = d.frequency)
            }
        }
        // 空/收班裁定:当日仍有班次(窗外) → Ok 空(此刻暂无);全天无 → Empty(已收班)
        if (groups.none { it.arrivals.isNotEmpty() }) {
            val anyToday = index.hasDeparture(stopId, now, Duration.ofHours(23))
            if (anyToday) return TransitOutcome.Ok(StopArrivals(stop, emptyList(), modifications))
            return TransitOutcome.Err(TransitError.Empty)
        }
        val cap = limit ?: 6
        val routeArrivals = groups
            .filter { it.arrivals.isNotEmpty() } // 预测全部落空的分组(仅匹配到站但 eta 不可算)不展示空卡
            .map { g ->
                RouteArrivals(
                    route = g.route,
                    directionId = g.directionId,
                    arrivals = g.arrivals.values.take(cap),
                )
            }
        return TransitOutcome.Ok(StopArrivals(stop, routeArrivals, modifications))
    }

    /** 频率制实例键:trip_id + start_time + start_date(同一 trip 的多次发车不互相覆盖)。 */
    private fun instanceKey(tripId: String, startTime: String?, startDate: String?): String =
        if (startTime == null && startDate == null) tripId else "$tripId@${startDate.orEmpty()}T${startTime.orEmpty()}"

    /** 服务日:TripDescriptor.start_date(yyyyMMdd)优先,缺省/非法回退今天。 */
    private fun serviceDayOf(trip: RtTrip, now: Instant): LocalDate {
        val raw = trip.startDate?.trim()
        if (raw != null && raw.length == 8) {
            runCatching {
                LocalDate.of(raw.substring(0, 4).toInt(), raw.substring(4, 6).toInt(), raw.substring(6, 8).toInt())
            }.getOrNull()?.let { return it }
        }
        return now.atZone(index.feedInfo.timezone).toLocalDate()
    }

    private fun predictedTimeMs(st: RtStopTime, trip: RtTrip, serviceDay: LocalDate): Long? =
        st.arrivalTimeMs ?: st.departureTimeMs ?: predictedFromDelay(st, trip, serviceDay)

    private fun etaFrom(predictedMs: Long, nowMs: Long): Eta {
        val minutes = ceil((predictedMs - nowMs) / 60_000.0).toInt().coerceAtLeast(0)
        return if (minutes <= 0) Eta.AtStop else Eta.In(minutes)
    }

    /** StopTimeEvent.uncertainty 为秒;领域用 ±分钟(向上取整)。 */
    private fun uncertaintyMinutesOf(st: RtStopTime): Int? {
        val sec = st.arrivalUncertaintySec ?: st.departureUncertaintySec ?: return null
        return ceil(sec / 60.0).toInt().coerceAtLeast(0)
    }

    /**
     * 延误秒数:StopTimeEvent.delay 优先;缺失时用预测绝对时刻与静态时刻之差(docs §7.2 同源)。
     * 静态未知 trip / 非服务日 / 无时刻 → null。
     */
    private fun delaySecondsOf(
        st: RtStopTime,
        tripIdx: Int?,
        stopIdx: Int,
        predictedMs: Long,
        serviceDay: LocalDate,
    ): Int? {
        st.arrivalDelaySec?.let { return it }
        st.departureDelaySec?.let { return it }
        if (tripIdx == null) return null
        val rec = index.trips[tripIdx]
        if (rec.serviceIdx < 0) return null
        val row = st.stopSequence?.let { tripRowForSequence(tripIdx, it) }
            ?: tripRowForStop(tripIdx, stopIdx)
            ?: return null
        val sec = index.rowDep[row].takeIf { it >= 0 } ?: index.rowArr[row]
        if (sec < 0) return null
        val zone = index.feedInfo.timezone
        if (!index.calendar.operates(rec.serviceIdx, serviceDay)) return null
        val scheduledMs = GtfsTime.instant(serviceDay, sec, zone).toEpochMilli()
        return ((predictedMs - scheduledMs) / 1000).toInt()
    }

    /** 行程内按站点行查找(仅给 stop_id 的 TripUpdate 从未知 stop_sequence 时用)。 */
    private fun tripRowForStop(tripIdx: Int, stopIdx: Int): Int? {
        val from = index.tripStart[tripIdx]
        val to = index.tripStart[tripIdx + 1]
        for (r in from until to) if (index.rowStop[r] == stopIdx) return r
        return null
    }

    /** 预测缺绝对时间 → 静态时刻 + delay(docs §7.2);无服务日/无时刻 → null。 */
    private fun predictedFromDelay(st: RtStopTime, trip: RtTrip, serviceDay: LocalDate): Long? {
        val delay = st.arrivalDelaySec ?: st.departureDelaySec ?: return null
        val tripId = trip.tripId ?: return null
        val tripIdx = index.tripIdxByRawId[tripId] ?: return null
        val rec = index.trips[tripIdx]
        if (rec.serviceIdx < 0 || st.stopSequence == null || st.stopSequence < 0) return null
        val row = tripRowForSequence(tripIdx, st.stopSequence) ?: return null
        val sec = index.rowDep[row].takeIf { it >= 0 } ?: index.rowArr[row]
        if (sec < 0) return null
        val zone = index.feedInfo.timezone
        if (!index.calendar.operates(rec.serviceIdx, serviceDay)) return null
        return GtfsTime.instant(serviceDay, sec, zone).toEpochMilli() + delay * 1000L
    }

    private fun etaOrder(eta: Eta): Int = when (eta) {
        is Eta.In -> eta.minutes
        Eta.AtStop -> 0
        is Eta.Scheduled -> Int.MAX_VALUE / 2
        else -> Int.MAX_VALUE
    }

    /** stopsAway = 站在众数 pattern 的位置 − 车当前投影位置(VP join 可得时)。 */
    private fun stopsAway(stopPatternPos: Int?, vehiclePos: Int?): Int? {
        if (stopPatternPos == null || vehiclePos == null) return null
        return (stopPatternPos - vehiclePos).takeIf { it > 0 }
    }

    // ── notices:Alerts → Notice(过期过滤/SEVERE 置顶/稳定排序/内存分页) ──

    suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>> =
        noticesFrom(rt.snapshot(setOf(RtNeed.ALERTS)), clock, cursor, pageSize)

    /** 公告不依赖静态索引(设备壳未就绪时也可调用;devserver 同用)。 */
    companion object {
        @Suppress("CyclomaticComplexMethod") // 公告时段/作用域/分类映射集中于此
        suspend fun noticesFrom(
            snapshot: GtfsRtSnapshot?,
            clock: Clock,
            cursor: Int,
            pageSize: Int,
        ): TransitOutcome<Page<Notice>> {
            val nowMs = clock.millis()
            val active = snapshot?.sortedAlerts.orEmpty().filter { a -> isAlertActive(a, nowMs) }
            val pageSizeSafe = pageSize.coerceAtLeast(1)
            val from = cursor.coerceAtLeast(0)
            val items = ArrayList<Notice>(minOf(pageSizeSafe, active.size))
            var i = from
            while (i < active.size && items.size < pageSizeSafe) {
                items.add(active[i++].toNotice())
            }
            val next = from + pageSizeSafe
            return TransitOutcome.Ok(Page(items, if (next < active.size) next else null))
        }

        /** active_period 任一覆盖 now 即有效;无 active_period → 保留(旧全局公告)。 */
        private fun isAlertActive(alert: RtAlert, nowMs: Long): Boolean {
            val periods = effectivePeriods(alert)
            return periods.isEmpty() || periods.any { it.contains(nowMs) }
        }

        /** 解码器多时段为准;手写旧记录(只有兼容字段)退化为单时段。 */
        private fun effectivePeriods(alert: RtAlert): List<RtTimeRange> = when {
            alert.activePeriods.isNotEmpty() -> alert.activePeriods
            alert.activeStartMs != null || alert.activeEndMs != null ->
                listOf(RtTimeRange(alert.activeStartMs, alert.activeEndMs))
            else -> emptyList()
        }

        private fun RtAlert.toNotice(): Notice {
            val periods = effectivePeriods(this)
            return Notice(
                id = id,
                title = cleanAlertText(title).orEmpty(),
                body = cleanAlertText(body).orEmpty(),
                publishedAt = activeStartMs?.let { Instant.ofEpochMilli(it) },
                pinned = severityRaw == 4,
                severity = severityOf(severityRaw),
                cause = causeOf(causeRaw),
                effect = effectOf(effectRaw),
                url = url?.takeIf { it.isNotBlank() },
                imageUrl = imageUrl?.takeIf { it.isNotBlank() },
                imageAlt = cleanAlertText(imageAlt),
                ttsTitle = cleanAlertText(ttsHeader),
                ttsBody = cleanAlertText(ttsDescription),
                scope = scopeOf(informedEntities),
                activePeriods = periods.map {
                    TimeRange(
                        start = it.startMs?.let(Instant::ofEpochMilli),
                        end = it.endMs?.let(Instant::ofEpochMilli),
                    )
                },
            )
        }

        /**
         * EntitySelector 多值展开为 NoticeScope 的维度集合(同维度 OR)。
         * 注意:GTFS-RT 多个 informed_entity 之间是 OR,而 NoticeScope 是跨维度 AND;
         * 这里做并集展开,与既有模型能力保持一致(单实体公告完全精确)。
         */
        private fun scopeOf(entities: List<RtEntitySelector>): NoticeScope {
            if (entities.isEmpty()) return NoticeScope()
            val agencyIds = LinkedHashSet<String>()
            val routeIds = LinkedHashSet<RouteId>()
            val routeTypes = LinkedHashSet<Int>()
            val directionIds = LinkedHashSet<DirectionId>()
            val tripIds = LinkedHashSet<String>()
            val stopIds = LinkedHashSet<StopId>()
            for (entity in entities) {
                entity.agencyId?.takeIf { it.isNotBlank() }?.let(agencyIds::add)
                (entity.routeId ?: entity.trip?.routeId)?.takeIf { it.isNotBlank() }?.let { routeIds.add(RouteId(it)) }
                entity.routeTypeRaw?.let(routeTypes::add)
                (entity.directionIdRaw ?: entity.trip?.directionId)?.let { directionIds.add(DirectionId(it.toString())) }
                entity.trip?.tripId?.takeIf { it.isNotBlank() }?.let(tripIds::add)
                entity.stopId?.takeIf { it.isNotBlank() }?.let { stopIds.add(StopId(it)) }
            }
            return NoticeScope(agencyIds, routeIds, routeTypes, directionIds, tripIds, stopIds)
        }

        private fun severityOf(raw: Int?): NoticeSeverity = when (raw) {
            2 -> NoticeSeverity.INFO
            3 -> NoticeSeverity.WARNING
            4 -> NoticeSeverity.SEVERE
            else -> NoticeSeverity.UNKNOWN
        }

        private fun causeOf(raw: Int?): NoticeCause = when (raw) {
            2 -> NoticeCause.OTHER
            3 -> NoticeCause.TECHNICAL_PROBLEM
            4 -> NoticeCause.STRIKE
            5 -> NoticeCause.DEMONSTRATION
            6 -> NoticeCause.ACCIDENT
            7 -> NoticeCause.HOLIDAY
            8 -> NoticeCause.WEATHER
            9 -> NoticeCause.MAINTENANCE
            10 -> NoticeCause.CONSTRUCTION
            11 -> NoticeCause.POLICE_ACTIVITY
            12 -> NoticeCause.MEDICAL_EMERGENCY
            else -> NoticeCause.UNKNOWN
        }

        private fun effectOf(raw: Int?): NoticeEffect = when (raw) {
            1 -> NoticeEffect.NO_SERVICE
            2 -> NoticeEffect.REDUCED_SERVICE
            3 -> NoticeEffect.SIGNIFICANT_DELAYS
            4 -> NoticeEffect.DETOUR
            5 -> NoticeEffect.ADDITIONAL_SERVICE
            6 -> NoticeEffect.MODIFIED_SERVICE
            7 -> NoticeEffect.OTHER
            9 -> NoticeEffect.STOP_MOVED
            10 -> NoticeEffect.NO_EFFECT
            11 -> NoticeEffect.ACCESSIBILITY_ISSUE
            else -> NoticeEffect.UNKNOWN
        }
    }
}

/** Alert 文案净化(§7.2):去 HTML 标签、压缩空白。正则预编译,避免每个告警每次分页重复编译。 */
private val ALERT_TAG_RE = Regex("<[^>]*>")
private val ALERT_WS_RE = Regex("\\s+")

private fun cleanAlertText(raw: String?): String? = raw
    ?.replace(ALERT_TAG_RE, " ")
    ?.replace(ALERT_WS_RE, " ")
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
