package io.allbus.core.gtfs.query

import io.allbus.core.gtfs.index.GtfsStaticIndex
import io.allbus.core.gtfs.index.ScheduledDeparture
import io.allbus.core.gtfs.rt.RtAlert
import io.allbus.core.gtfs.rt.RtEntitySelector
import io.allbus.core.gtfs.rt.RtTimeRange
import io.allbus.core.gtfs.rt.RtTripUpdate
import io.allbus.core.gtfs.rt.RtVehicle
import io.allbus.core.gtfs.time.GtfsTime
import io.allbus.core.model.Arrival
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.Occupancy
import io.allbus.core.model.Page
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TimeRange
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleStatus
import java.time.Clock
import java.time.Duration
import java.time.Instant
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
class GtfsQueryEngine(
    private val index: GtfsStaticIndex,
    private val rt: RtSource,
    private val clock: Clock,
    private val arrivalsHorizon: Duration = Duration.ofMinutes(180),
) {

    // ── 静态类 op(工单 18:直读索引的三个包装已删;壳/devserver 各自直读 [GtfsStaticIndex]) ──

    // ── routeRealtime:VP → BusOnRoute(投影/剔除/映射) ──

    suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime> {
        val routeIdx = index.routeIdxByRawId[routeId.raw] ?: return TransitOutcome.Err(TransitError.Empty)
        val dirIdx = index.routes[routeIdx].directions.indexOfFirst { it.label == directionId.raw }
        if (dirIdx < 0) return TransitOutcome.Err(TransitError.Empty)
        val snap = rt.snapshot(setOf(RtNeed.VEHICLES)) ?: return errRealtimeUnavailable()
        if (snap.stale) return errRealtimeUnavailable()
        val nowMs = clock.millis()
        val vehicles = snap.vehicles.mapNotNull { v -> mapVehicle(v, routeId.raw, directionId.raw, nowMs) }
        return TransitOutcome.Ok(RouteRealtime(routeId, directionId, vehicles))
    }

    private fun errRealtimeUnavailable(): TransitOutcome<RouteRealtime> =
        TransitOutcome.Err(TransitError.Network(retryAfterMs = 30_000))

    private fun mapVehicle(v: RtVehicle, routeId: String, directionId: String, nowMs: Long): io.allbus.core.model.BusOnRoute? {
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
        val atStopSeq = projectToPattern(tripId, v.currentStopSeq) ?: return null // 未提供 stop_sequence/投影未命中 → 跳过
        return io.allbus.core.model.BusOnRoute(
            vehicleId = io.allbus.core.model.VehicleId(v.vehicleId ?: tripId),
            label = v.vehicleLabel ?: tripId,
            atStopSeq = atStopSeq,
            status = status,
            occupancy = mapOccupancy(v.occupancyRaw),
            eta = null,
        )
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

    // ── stopArrivals:TU 预测 → 降级时刻表 → 空/收班裁定 ──

    @Suppress("CyclomaticComplexMethod") // 预测/时刻表/收班三段降级的集中判定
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
        if (snap != null && !snap.stale) {
            val vPosByTrip = HashMap<String, Int>()
            for (v in snap.vehicles) {
                val tid = v.trip?.tripId ?: continue
                val pos = projectToPattern(tid, v.currentStopSeq)
                if (pos != null) vPosByTrip[tid] = pos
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
                    val eta = etaOf(st, trip, nowMs, now) ?: continue
                    // 命中后才查 pattern 位置(方向内 O(1) 预计算表),不匹配的 TU 零成本
                    val stopPatternPos = index.routes[routeIdx].directions[dirIdx].positionOf(stopIdx)
                        .takeIf { it >= 0 }
                    val key = tripId ?: "unknown"
                    val existing = g.arrivals[key]
                    if (existing == null || etaOrder(eta) < etaOrder(existing.eta)) {
                        g.arrivals[key] = Arrival(
                            vehicleId = tripId?.let { io.allbus.core.model.VehicleId(it) },
                            eta = eta,
                            stopsAway = stopsAway(tripId, stopPatternPos, vPosByTrip),
                            occupancy = null,
                        )
                    }
                }
            }
        }
        // 降级时刻表:RT 缺失/过期,或预测为空时补齐时刻表班次
        if (groups.isEmpty()) {
            val deps: List<ScheduledDeparture> = index.scheduledDepartures(stopId, now, arrivalsHorizon, 100)
            val filtered = routeId?.let { r -> deps.filter { it.route.id == r } } ?: deps
            for (d in filtered) {
                val g = groupFor(d.route, d.directionId)
                g.arrivals["sched-${d.at}"] = Arrival(eta = Eta.Scheduled(d.at))
            }
        }
        // 空/收班裁定:当日仍有班次(窗外) → Ok 空(此刻暂无);全天无 → Empty(已收班)
        if (groups.isEmpty()) {
            val anyToday = index.hasDeparture(stopId, now, Duration.ofHours(23))
            if (anyToday) return TransitOutcome.Ok(StopArrivals(stop, emptyList()))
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
        return TransitOutcome.Ok(StopArrivals(stop, routeArrivals))
    }

    private fun etaOf(
        st: io.allbus.core.gtfs.rt.RtStopTime,
        trip: io.allbus.core.gtfs.rt.RtTrip,
        nowMs: Long,
        now: Instant,
    ): Eta? {
        val predMs = st.arrivalTimeMs ?: st.departureTimeMs ?: predictedFromDelay(st, trip, now)
            ?: return null
        val minutes = ceil((predMs - nowMs) / 60_000.0).toInt().coerceAtLeast(0)
        return if (minutes <= 0) Eta.AtStop else Eta.In(minutes)
    }

    /** 预测缺绝对时间 → 静态时刻 + delay(docs §7.2);无服务日/无时刻 → null。 */
    private fun predictedFromDelay(st: io.allbus.core.gtfs.rt.RtStopTime, trip: io.allbus.core.gtfs.rt.RtTrip, now: Instant): Long? {
        val delay = st.arrivalDelaySec ?: st.departureDelaySec ?: return null
        val tripId = trip.tripId ?: return null
        val tripIdx = index.tripIdxByRawId[tripId] ?: return null
        val rec = index.trips[tripIdx]
        if (rec.serviceIdx < 0 || st.stopSequence == null || st.stopSequence < 0) return null
        val row = tripRowForSequence(tripIdx, st.stopSequence) ?: return null
        val sec = index.rowDep[row].takeIf { it >= 0 } ?: index.rowArr[row]
        if (sec < 0) return null
        val zone = index.feedInfo.timezone
        val day = now.atZone(zone).toLocalDate()
        if (!index.calendar.operates(rec.serviceIdx, day)) return null
        return GtfsTime.instant(day, sec, zone).toEpochMilli() + delay * 1000L
    }

    private fun etaOrder(eta: Eta): Int = when (eta) {
        is Eta.In -> eta.minutes
        Eta.AtStop -> 0
        is Eta.Scheduled -> Int.MAX_VALUE / 2
        else -> Int.MAX_VALUE
    }

    /** stopsAway = 站在众数 pattern 的位置 − 车当前投影位置(VP join 可得时)。 */
    private fun stopsAway(tripId: String?, stopPatternPos: Int?, vPosByTrip: Map<String, Int>): Int? {
        if (tripId == null || stopPatternPos == null) return null
        val vPos = vPosByTrip[tripId] ?: return null
        return (stopPatternPos - vPos).takeIf { it > 0 }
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
