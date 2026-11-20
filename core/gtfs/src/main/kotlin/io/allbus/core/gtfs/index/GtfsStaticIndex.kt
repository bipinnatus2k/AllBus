package io.allbus.core.gtfs.index

import io.allbus.core.gtfs.time.ServiceCalendar
import io.allbus.core.model.DirectionId
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.distanceMetersTo
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * GTFS 静态包不可变紧凑索引(docs/gtfs-native.md §7/§17):
 * 字典 arena + 平行 IntArray + 众数 pattern 预构建 RouteDetail + 服务日 bitset +
 * stop→trip 倒排(CSR) + 小写搜索键预计算。快照编解码(SnapshotCodec)为独立内部件。
 */
class GtfsStaticIndex internal constructor(
    val feedInfo: GtfsFeedInfo,
    internal val dict: StringDictionary,
    internal val routes: Array<RouteRec>,
    internal val stops: Array<StopRec>,
    internal val trips: Array<TripRec>,
    internal val routeDetailByRawId: Map<String, RouteDetail>,
    internal val routeIdxByRawId: Map<String, Int>,
    internal val stopIdxByRawId: Map<String, Int>,
    internal val tripIdxByRawId: Map<String, Int>,
    internal val calendar: ServiceCalendar,
    // stop_times CSR:按 trip 分段的平行数组(输入序)
    internal val tripStart: IntArray, // tripCount+1
    internal val rowStop: IntArray, // 每行 stopIdx
    internal val rowSeq: IntArray, // 每行 GTFS stop_sequence 原值(-1 缺)
    internal val rowArr: IntArray, // 服务日秒;缺 → -1
    internal val rowDep: IntArray,
    // stop → (tripIdx, posInTrip) 倒排 CSR
    internal val invOffsets: IntArray, // stopCount+1
    internal val invTrip: IntArray,
    internal val invPos: IntArray,
) {

    // ── 查询面(公开接口) ──

    /** 线路目录;query=null 全量(文件序),否则小写子串过滤。 */
    fun routes(query: String?): List<RouteSummary> {
        val out = ArrayList<RouteSummary>(routes.size)
        val q = query?.lowercase()
        for (r in routes) {
            if (q != null && !r.searchKey.contains(q)) continue
            out.add(RouteSummary(RouteId(dict[r.idRef]), r.name, r.longName))
        }
        return out
    }

    /** 预构建线路详情:全部方向 + 各方向众数 pattern 有序站点(seq == 下标)。 */
    fun routeDetail(id: RouteId): RouteDetail? = routeDetailByRawId[id.raw]

    /** 站点搜索:名称小写子串;≤50 条;携带途经线路(去重)。 */
    fun stops(query: String): List<StopSummary> {
        val q = query.lowercase()
        val out = ArrayList<StopSummary>(minOf(50, stops.size))
        for (s in stops) {
            if (out.size >= 50) break
            if (!s.searchKey.contains(q)) continue
            val rawId = dict[s.idRef]
            out.add(
                StopSummary(
                    id = StopId(rawId),
                    name = s.name,
                    position = s.position,
                    routeIds = routesServing(StopId(rawId)).map { it.routeId }.distinct(),
                ),
            )
        }
        return out
    }

    /** 就近站点:携带坐标的站点按到 [center] 距离升序取前 [limit](null=全部);无坐标站点剔除。 */
    fun nearby(center: GeoPoint, limit: Int?): List<StopSummary> =
        stops.asSequence()
            .mapNotNull { s -> s.position?.let { pos -> center.distanceMetersTo(pos) to s } }
            .sortedBy { (distance, _) -> distance }
            .let { seq -> if (limit == null) seq else seq.take(limit) }
            .map { (_, s) ->
                val rawId = dict[s.idRef]
                StopSummary(
                    id = StopId(rawId),
                    name = s.name,
                    position = s.position,
                    routeIds = routesServing(StopId(rawId)).map { it.routeId }.distinct(),
                )
            }
            .toList()

    /** 按原始 id 取站点摘要(供引擎组 StopArrivals 站名;免 stops("") 的 50 截断)。 */
    fun stopByRawId(id: StopId): StopSummary? {
        val idx = stopIdxByRawId[id.raw] ?: return null
        val s = stops[idx]
        return StopSummary(StopId(dict[s.idRef]), s.name, s.position)
    }

    /** 某站经停的(线路,方向)——按众数 pattern;线路文件序、方向按标签序。 */
    fun routesServing(stopId: StopId): List<RouteDirectionKey> {
        val stopIdx = stopIdxByRawId[stopId.raw] ?: return emptyList()
        val out = ArrayList<RouteDirectionKey>()
        var i = invOffsets[stopIdx]
        val end = invOffsets[stopIdx + 1]
        var lastRoute = -1
        var lastDir = -1
        while (i < end) {
            val tripIdx = invTrip[i]
            val rec = trips[tripIdx]
            if (rec.routeIdx != lastRoute || rec.directionIdx != lastDir) {
                lastRoute = rec.routeIdx
                lastDir = rec.directionIdx
                out.add(
                    RouteDirectionKey(
                        RouteId(dict[routes[rec.routeIdx].idRef]),
                        DirectionId(directionLabel(rec.routeIdx, rec.directionIdx)),
                    ),
                )
            }
            i++
        }
        return out
    }

    /**
     * 时刻表回退:扫描 [now-1d, now+1d] 的服务日,该站出发时刻落在 [now, now+horizon] 的班次,
     * 按 [at] 升序、[limit] 截断;跨夜(>24h)随服务日归一(§17 L5 bitset O(1))。
     */
    @Suppress("NestedBlockDepth") // 服务日 × 班次的嵌套扫描
    fun scheduledDepartures(stopId: StopId, now: Instant, horizon: Duration, limit: Int): List<ScheduledDeparture> {
        val stopIdx = stopIdxByRawId[stopId.raw] ?: return emptyList()
        val zone = feedInfo.timezone
        val today = now.atZone(zone).toLocalDate()
        val end = now.plus(horizon)
        val out = ArrayList<ScheduledDeparture>()
        var d = today.minusDays(1)
        val last = today.plusDays(1)
        while (!d.isAfter(last)) {
            var i = invOffsets[stopIdx]
            val e = invOffsets[stopIdx + 1]
            while (i < e) {
                val tripIdx = invTrip[i]
                val pos = invPos[i]
                val rec = trips[tripIdx]
                if (calendar.operates(rec.serviceIdx, d)) {
                    val row = tripStart[tripIdx] + pos
                    val sec = if (rowDep[row] >= 0) rowDep[row] else rowArr[row]
                    if (sec >= 0) {
                        val at = io.allbus.core.gtfs.time.GtfsTime.instant(d, sec, zone)
                        if (!at.isBefore(now) && !at.isAfter(end)) {
                            val r = routes[rec.routeIdx]
                            out.add(
                                ScheduledDeparture(
                                    route = RouteSummary(RouteId(dict[r.idRef]), r.name, r.longName),
                                    directionId = DirectionId(directionLabel(rec.routeIdx, rec.directionIdx)),
                                    at = at,
                                ),
                            )
                        }
                    }
                }
                i++
            }
            d = d.plusDays(1)
        }
        out.sortBy { it.at }
        return if (out.size > limit) out.subList(0, limit).toList() else out
    }

    // ── 供 RT 映射使用的内部接缝(query 引擎同模块,不外泄) ──

    /** 方向标签(不透明 DirectionId 原文):显式 direction_id 或派生 "0"/"1"。 */
    internal fun directionLabel(routeIdx: Int, directionIdx: Int): String =
        routes[routeIdx].directions[directionIdx].label

    internal fun routeSummary(routeIdx: Int): RouteSummary =
        RouteSummary(RouteId(dict[routes[routeIdx].idRef]), routes[routeIdx].name, routes[routeIdx].longName)

    // ── 快照编解码(docs/gtfs-native.md §17 L4 内存映像;SnapshotCodec 同模块内部件) ──

    fun writeTo(out: java.io.DataOutput) = SnapshotCodec.write(this, out)

    companion object {
        /** 损坏/版本不符抛 IllegalArgumentException(由 StaticStore 捕获 → 从缓存 zip 重摄入)。 */
        fun readFrom(input: java.io.DataInput): GtfsStaticIndex = SnapshotCodec.read(input)
    }
}

/** ingest 与快照加载共用的 RouteDetail 构建(众数 pattern → seq==下标;≥24h 归一 LocalTime)。 */
internal fun buildRouteDetail(dict: StringDictionary, routeRec: RouteRec, stops: Array<StopRec>): RouteDetail =
    RouteDetail(
        route = RouteSummary(RouteId(dict[routeRec.idRef]), routeRec.name, routeRec.longName),
        directions = routeRec.directions.map { d ->
            RouteDirection(
                id = DirectionId(d.label),
                name = d.name,
                firstBus = if (d.firstSec >= 0) gtfsLocalTime(d.firstSec) else null,
                lastBus = if (d.lastSec >= 0) gtfsLocalTime(d.lastSec) else null,
                stops = d.modalStops.mapIndexed { seq, stopIdx ->
                    val s = stops[stopIdx]
                    StopOnRoute(stopId = StopId(dict[s.idRef]), name = s.name, seq = seq, position = s.position)
                },
            )
        },
    )

/** 服务日秒(可 >86400)→ 当日 LocalTime(25:00 → 01:00)。 */
internal fun gtfsLocalTime(sec: Int): java.time.LocalTime {
    val s = ((sec % 86400) + 86400) % 86400
    return java.time.LocalTime.of(s / 3600, (s % 3600) / 60)
}

data class GtfsFeedInfo(
    val agencyName: String?,
    val timezone: ZoneId,
    val feedVersion: String?,
    val routeCount: Int,
    val stopCount: Int,
    val tripCount: Int,
)

data class ScheduledDeparture(
    val route: RouteSummary,
    val directionId: DirectionId,
    val at: Instant,
)

data class RouteDirectionKey(
    val routeId: RouteId,
    val directionId: DirectionId,
)

// ── 内部记录(平行数组形态,docs/gtfs-native.md §17 L1) ──

internal class RouteRec(
    val idRef: Int,
    val name: String,
    val longName: String?,
    val searchKey: String,
    val directions: MutableList<DirectionRec> = mutableListOf(),
)

internal class DirectionRec(
    val label: String,
    val name: String,
    val modalStops: IntArray, // stopIdx 序列(seq == 下标)
    val firstSec: Int, // 众数 pattern 首站 min 出发秒(可 >86400)
    val lastSec: Int, // max
)

internal class StopRec(
    val idRef: Int,
    val name: String,
    val searchKey: String,
    val position: GeoPoint?,
)

internal data class TripRec(
    val idRef: Int,
    val routeIdx: Int,
    val directionIdx: Int, // 指向 routes[routeIdx].directions
    val serviceIdx: Int, // 服务日历稠密索引(-1 = 无服务;ingest 期暂存 service_id 字典引用)
)
