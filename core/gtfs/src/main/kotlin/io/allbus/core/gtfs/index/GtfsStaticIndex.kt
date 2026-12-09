package io.allbus.core.gtfs.index

import io.allbus.core.gtfs.fare.FareTables
import io.allbus.core.gtfs.time.ServiceCalendar
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FrequencyInfo
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Pathway
import io.allbus.core.model.PathwayMode
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteMode
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StationLevel
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import io.allbus.core.model.distanceMetersTo
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * GTFS 静态包不可变紧凑索引(docs/gtfs-native.md §7/§17):
 * 字典 arena + 平行 IntArray + 众数 pattern 预构建 RouteDetail + 服务日 bitset +
 * stop→trip 倒排(CSR) + 小写搜索键预计算。快照编解码(SnapshotCodec)为独立内部件。
 */
@Suppress("TooManyFunctions") // 查询面(线路/站点/时刻表)+ RT 映射接缝 + 快照写出;语义单点优先
class GtfsStaticIndex internal constructor(
    val feedInfo: GtfsFeedInfo,
    internal val dict: StringDictionary,
    internal val routes: Array<RouteRec>,
    internal val stops: Array<StopRec>,
    internal val pathways: Array<PathwayRec> = emptyArray(),
    internal val levels: Array<LevelRec> = emptyArray(),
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
    /** GTFS Fares v1/v2 原始表;null = feed 完全没有票价文件(旧行为逐位不变)。 */
    val fareTables: FareTables? = null,
    /** frequencies.txt 紧凑记录(按 tripIdx/startSec 排序);空 = 非频率制 feed。 */
    internal val frequencies: Array<FrequencyRec> = emptyArray(),
) {

    /** feed 是否含任何有效频率行(能力派生/UI 门控用);不参与快照格式,由记录推导。 */
    val hasFrequencies: Boolean get() = frequencies.isNotEmpty()

    /** tripIdx → 频率行;懒构建一次(频率表通常很小;无频率 feed 零分配)。 */
    private val frequenciesByTrip: Map<Int, List<FrequencyRec>> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        frequencies.groupBy { it.tripIdx }
    }

    /** stopIdx → 编码后的 (routeIdx, dirIdx) 列表;倒排去重结果按需构建并缓存。 */
    private val stopRouteKeys = arrayOfNulls<IntArray>(stops.size)

    /**
     * 覆盖包围盒(docs/multi-backend.md §6.4):顺带 O(n) 扫一遍 stops 坐标,按需算一次并缓存。
     * 无坐标站点全部剔除;一个坐标都没有 → null(无覆盖信息,不是零覆盖)。
     * 不进快照格式:冷启动后第一次问到时重算(数万站点的量级可忽略)。
     */
    private val derivedBounds: GeoBounds? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var any = false
        for (s in stops) {
            val p = s.position ?: continue
            any = true
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lon < minLon) minLon = p.lon
            if (p.lon > maxLon) maxLon = p.lon
        }
        if (any) GeoBounds(minLon, minLat, maxLon, maxLat) else null
    }

    /** 静态索引的坐标包围盒;无任何一个带坐标的站点时为 null。 */
    fun coverageBounds(): GeoBounds? = derivedBounds

    /**
     * 站点层级派生索引:父站 → 直接子站(文件序)。扁平 feed 无任何 parentRef,
     * 懒加载时零分配;首次查询车站详情时构建一次。
     */
    private val childrenByParent: Map<Int, IntArray> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val acc = HashMap<Int, IntList>()
        for (i in stops.indices) {
            val parent = stops[i].parentRef
            if (parent >= 0) acc.getOrPut(parent) { IntList(4) }.add(i)
        }
        acc.mapValues { it.value.toArray() }
    }

    /** 端点 → pathway 下标(路径表通常很小;车站详情按站 + 站台并集查询)。 */
    private val pathwaysByStopIdx: Map<Int, IntArray> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val acc = HashMap<Int, IntList>()
        for (i in pathways.indices) {
            val p = pathways[i]
            if (p.fromStopIdx >= 0) acc.getOrPut(p.fromStopIdx) { IntList(2) }.add(i)
            if (p.toStopIdx >= 0 && p.toStopIdx != p.fromStopIdx) {
                acc.getOrPut(p.toStopIdx) { IntList(2) }.add(i)
            }
        }
        acc.mapValues { it.value.toArray() }
    }

    private val levelById: Map<String, LevelRec> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        levels.associateBy { it.id }
    }

    // ── 查询面(公开接口) ──

    /** 线路目录;query=null 全量(文件序),否则小写子串过滤。 */
    fun routes(query: String?): List<RouteSummary> {
        val out = ArrayList<RouteSummary>(routes.size)
        val q = query?.lowercase()
        for (idx in routes.indices) {
            val r = routes[idx]
            if (q != null && !r.searchKey.contains(q)) continue
            out.add(routeSummary(idx))
        }
        return out
    }

    /** 预构建线路详情:全部方向 + 各方向众数 pattern 有序站点(seq == 下标)。 */
    fun routeDetail(id: RouteId): RouteDetail? = routeDetailByRawId[id.raw]

    /**
     * 站点搜索:名称/站牌号/id 小写子串;≤50 条;携带途经线路(去重)。
     * 车站记录优先返回(稳定文件序),其后普通站点;父子站不做跨层去重(分组由 [stationDetail] 表达)。
     */
    fun stops(query: String): List<StopSummary> {
        val q = query.lowercase()
        val stations = ArrayList<Int>(minOf(50, stops.size))
        val others = ArrayList<Int>(minOf(50, stops.size))
        for (i in stops.indices) {
            if (!stops[i].searchKey.contains(q)) continue
            if (stops[i].locationType == LOCATION_STATION) {
                if (stations.size < 50) stations.add(i)
            } else if (others.size < 50) {
                others.add(i)
            }
        }
        val out = ArrayList<StopSummary>(minOf(50, stations.size + others.size))
        for (i in stations) {
            if (out.size >= 50) break
            out.add(stopSummaryOf(i))
        }
        for (i in others) {
            if (out.size >= 50) break
            out.add(stopSummaryOf(i))
        }
        return out
    }

    /** 就近站点:携带坐标的站点按到 [center] 距离升序取前 [limit](null=全部);无坐标站点剔除。 */
    fun nearby(center: GeoPoint, limit: Int?): List<StopSummary> {
        if (limit != null && limit <= 0) return emptyList()
        val k = (limit ?: stops.size).coerceAtMost(stops.size)
        if (k == 0) return emptyList()
        // 固定容量最大堆:O(N log k) 且零 Pair 分配(替代全量 sortedBy + 每站装箱)
        val heap = NearestStopsHeap(k)
        for (i in stops.indices) {
            val pos = stops[i].position ?: continue
            heap.offer(i, center.distanceMetersTo(pos))
        }
        return heap.sortedSlots().map { slot -> stopSummaryOf(heap.stopIdxAt(slot)) }
    }

    /** 按原始 id 取站点摘要(供引擎组 StopArrivals 站名;免 stops("") 的 50 截断)。 */
    fun stopByRawId(id: StopId): StopSummary? {
        val idx = stopIdxByRawId[id.raw] ?: return null
        return stopSummaryOf(idx)
    }

    /**
     * 站点层级(docs/gtfs-native.md §7):站台/出入口/上客点向上解析到所属车站;
     * 返回车站摘要、直属站台(location_type=0)、出入口(2)、触及车站/站台的站内路径、被引用的楼层。
     * 无层级数据的站点返回仅含自身的 StationInfo;未知 stopId → null。
     */
    fun stationDetail(stopId: StopId): StationInfo? {
        val startIdx = stopIdxByRawId[stopId.raw] ?: return null
        val stationIdx = resolveStationIdx(startIdx)
        val stationRec = stops[stationIdx]
        val children = childrenByParent[stationIdx] ?: IntArray(0)
        val platformIdxs = children.filter { stops[it].locationType == LOCATION_STOP }
        val entranceIdxs = children.filter { stops[it].locationType == LOCATION_ENTRANCE }
        val platforms = platformIdxs.map { stopSummaryOf(it) }
        val entrances = entranceIdxs.map { stopSummaryOf(it) }

        // 路径:车站 + 直属站台端点的并集(文件序);出入口端点由站台侧自然带入
        val pathwayIdxs = sortedSetOf<Int>()
        pathwaysByStopIdx[stationIdx]?.let { for (p in it) pathwayIdxs.add(p) }
        for (platformIdx in platformIdxs) {
            pathwaysByStopIdx[platformIdx]?.let { for (p in it) pathwayIdxs.add(p) }
        }
        val stationPathways = pathwayIdxs.map { pathwayToDomain(pathways[it]) }

        // 楼层:车站/站台/出入口引用的 level_id 去重;levels.txt 缺失 → 空
        val levelIds = LinkedHashSet<String>()
        stationRec.levelId?.let(levelIds::add)
        for (idx in platformIdxs + entranceIdxs) stops[idx].levelId?.let(levelIds::add)
        val referencedLevels = levelIds.mapNotNull { levelById[it] }
            .map { StationLevel(id = it.id, index = it.index, name = it.name) }

        // 车站摘要的线路:车站自身(少见)+ 站台并集,保证头部「N 条线路」有意义
        val stationSummary = stopSummaryOf(stationIdx, extraRouteStopIdxs = platformIdxs)
        return StationInfo(
            station = stationSummary,
            platforms = platforms,
            entrances = entrances,
            pathways = stationPathways,
            levels = referencedLevels,
        )
    }

    /** 站记录 → 领域摘要(层级字段全量映射;可附加站台线路并集)。 */
    private fun stopSummaryOf(idx: Int, extraRouteStopIdxs: List<Int> = emptyList()): StopSummary {
        val s = stops[idx]
        val routeIds = LinkedHashSet<RouteId>()
        routesServing(StopId(dict[s.idRef])).forEach { routeIds.add(it.routeId) }
        for (p in extraRouteStopIdxs) {
            routesServing(StopId(dict[stops[p].idRef])).forEach { routeIds.add(it.routeId) }
        }
        return StopSummary(
            id = StopId(dict[s.idRef]),
            name = s.name,
            position = s.position,
            routeIds = routeIds.toList(),
            parentStationId = if (s.parentRawRef >= 0) StopId(dict[s.parentRawRef]) else null,
            locationType = stopLocationTypeOf(s.locationType),
            platformCode = s.platformCode,
            stopCode = s.stopCode,
            description = s.description,
            url = s.url,
            ttsName = s.ttsName,
            wheelchairBoarding = wheelchairOf(s.wheelchair),
            levelId = s.levelId,
            zoneId = s.zoneId,
        )
    }

    /** 站台/出入口/上客点/换乘节点向上解析到所属车站;无父站或父站缺失 → 自身。 */
    private fun resolveStationIdx(start: Int): Int {
        var cur = start
        var guard = 0
        while (stops[cur].locationType != LOCATION_STATION && guard++ <= stops.size) {
            val parent = stops[cur].parentRef
            if (parent < 0) return start
            cur = parent
        }
        return if (stops[cur].locationType == LOCATION_STATION) cur else start
    }

    private fun pathwayToDomain(p: PathwayRec): Pathway = Pathway(
        id = p.id,
        fromStopId = StopId(dict[p.fromIdRef]),
        toStopId = StopId(dict[p.toIdRef]),
        mode = pathwayModeOf(p.mode),
        isBidirectional = p.isBidirectional,
        lengthMeters = p.lengthMeters,
        traversalTimeSeconds = p.traversalTimeSeconds,
        stairCount = p.stairCount,
        maxSlope = p.maxSlope,
        minWidth = p.minWidth,
        signpostedAs = p.signpostedAs,
        reversedSignpostedAs = p.reversedSignpostedAs,
    )

    /** 某站经停的(线路,方向)——按众数 pattern;线路文件序、方向按标签序。 */
    fun routesServing(stopId: StopId): List<RouteDirectionKey> {
        val stopIdx = stopIdxByRawId[stopId.raw] ?: return emptyList()
        return routeKeysAt(stopIdx).map { key ->
            val routeIdx = key ushr 16
            val dirIdx = key and 0xFFFF
            RouteDirectionKey(
                RouteId(dict[routes[routeIdx].idRef]),
                DirectionId(routes[routeIdx].directions[dirIdx].label),
            )
        }
    }

    /**
     * 倒排按 trip 文件序填充;同一 (route,dir) 的行程连续,去重后编码为 `routeIdx shl 16 | dirIdx`。
     * 首次访问该站时 O(该站 trip 数) 构建并缓存,后续查询 O(1) 取数组。
     */
    private fun routeKeysAt(stopIdx: Int): IntArray {
        stopRouteKeys[stopIdx]?.let { return it }
        synchronized(stopRouteKeys) {
            stopRouteKeys[stopIdx]?.let { return it }
            val out = IntList()
            var lastRoute = -1
            var lastDir = -1
            var i = invOffsets[stopIdx]
            val end = invOffsets[stopIdx + 1]
            while (i < end) {
                val rec = trips[invTrip[i]]
                if (rec.routeIdx != lastRoute || rec.directionIdx != lastDir) {
                    lastRoute = rec.routeIdx
                    lastDir = rec.directionIdx
                    if (lastDir >= 0) out.add((lastRoute shl 16) or lastDir)
                }
                i++
            }
            val keys = out.toArray()
            stopRouteKeys[stopIdx] = keys
            return keys
        }
    }

    /**
     * 时刻表回退:扫描 [now-1d, now+1d] 的服务日,该站出发时刻落在 [now, now+horizon] 的班次,
     * 按 [at] 升序、[limit] 截断;跨夜(>24h)随服务日归一(§17 L5 bitset O(1))。
     * 频率制行程(frequencies.txt)按窗口展开:windowStart + k*headway + 该站相对首站偏移,
     * 模板 stop_time 不再作为单班次出现。
     */
    fun scheduledDepartures(stopId: StopId, now: Instant, horizon: Duration, limit: Int): List<ScheduledDeparture> {
        val stopIdx = stopIdxByRawId[stopId.raw] ?: return emptyList()
        val out = ArrayList<ScheduledDeparture>()
        scanDepartures(stopIdx, now, horizon) { atSec, routeIdx, dirIdx, frequency ->
            out.add(
                ScheduledDeparture(
                    route = routeSummary(routeIdx),
                    directionId = DirectionId(directionLabel(routeIdx, dirIdx)),
                    at = Instant.ofEpochSecond(atSec),
                    frequency = frequency,
                ),
            )
            false
        }
        out.sortBy { it.at }
        return if (out.size > limit) out.subList(0, limit).toList() else out
    }

    /**
     * 同窗口内是否还有班次(收班裁定):首个命中即返回,不排序、不构造 [ScheduledDeparture]。
     * 语义与 `scheduledDepartures(..., limit = 1).isNotEmpty()` 相同(含频率展开)。
     */
    fun hasDeparture(stopId: StopId, now: Instant, horizon: Duration): Boolean {
        val stopIdx = stopIdxByRawId[stopId.raw] ?: return false
        return scanDepartures(stopIdx, now, horizon) { _, _, _, _ -> true }
    }

    /**
     * 服务日 × 站倒排 × 班次扫描;[onDeparture] 返回 true 表示提前终止。
     * 普通行程用模板 stop_time;有频率行的行程只展开窗口(模板单班次被抑制)。
     */
    @Suppress("NestedBlockDepth") // 服务日 × 班次 × 频率窗口的嵌套扫描
    private fun scanDepartures(
        stopIdx: Int,
        now: Instant,
        horizon: Duration,
        onDeparture: (atSec: Long, routeIdx: Int, dirIdx: Int, frequency: FrequencyInfo?) -> Boolean,
    ): Boolean {
        val zone = feedInfo.timezone
        val today = now.atZone(zone).toLocalDate()
        val nowSec = now.epochSecond
        val endSec = now.plus(horizon).epochSecond
        var d = today.minusDays(1)
        val last = today.plusDays(1)
        while (!d.isAfter(last)) {
            // 服务日零点 + 当日秒数 == GtfsTime.instant;先比 epoch 秒,命中才构造 Instant
            val dayStartSec = d.atStartOfDay(zone).toEpochSecond()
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
                        val frequencyRows = frequenciesByTrip[tripIdx]
                        if (frequencyRows == null) {
                            val atSec = dayStartSec + sec.toLong()
                            if (atSec in nowSec..endSec) {
                                val hit = onDeparture(atSec, rec.routeIdx, rec.directionIdx, null)
                                if (hit) return true
                            }
                        } else {
                            val firstSec = firstDepartureSec(tripIdx)
                            val offset = if (firstSec >= 0) (sec - firstSec).coerceAtLeast(0) else 0
                            for (f in frequencyRows) {
                                if (f.headwaySec <= 0 || f.endSec <= f.startSec) continue
                                if (scanFrequencyWindow(f, offset, dayStartSec, nowSec, endSec) { atSec ->
                                        onDeparture(
                                            atSec,
                                            rec.routeIdx,
                                            rec.directionIdx,
                                            FrequencyInfo(headwaySeconds = f.headwaySec),
                                        )
                                    }
                                ) {
                                    return true
                                }
                            }
                        }
                    }
                }
                i++
            }
            d = d.plusDays(1)
        }
        return false
    }

    /**
     * 频率窗口内 [now, horizonEnd] 的班次;返回 true 表示被 [emit] 提前终止。
     * GTFS 语义:end_time 约束**首站发车实例**(start + k·headway < end),本站到达再叠加
     * 站内偏移——先定实例数,再加 offset 逐个判定是否落在查询窗内。
     */
    private fun scanFrequencyWindow(
        f: FrequencyRec,
        offset: Int,
        dayStartSec: Long,
        nowSec: Long,
        endSec: Long,
        emit: (atSec: Long) -> Boolean,
    ): Boolean {
        val headway = f.headwaySec.toLong()
        val firstBase = dayStartSec + f.startSec // 首站发车锚点
        val windowEnd = dayStartSec + f.endSec // end 独占:约束首站发车,不含本站偏移
        if (firstBase >= windowEnd) return false
        val instanceCount = (windowEnd - firstBase + headway - 1) / headway // start + k·headway < end
        var k = if (nowSec <= firstBase + offset) {
            0L
        } else {
            (nowSec - firstBase - offset + headway - 1) / headway
        }
        while (k < instanceCount) {
            val at = firstBase + offset + k * headway // 本站到达/出发时刻
            if (at > endSec) return false // 已超出查询窗(到达时刻随 k 单调递增)
            if (at >= nowSec && emit(at)) return true
            k++
        }
        return false
    }

    /** 行程首站出发秒(可 >86400);无时刻 → -1。 */
    private fun firstDepartureSec(tripIdx: Int): Int {
        val row = tripStart[tripIdx]
        if (row >= tripStart[tripIdx + 1]) return -1
        return if (rowDep[row] >= 0) rowDep[row] else rowArr[row]
    }

    // ── 供 RT 映射使用的内部接缝(query 引擎同模块,不外泄) ──

    /** 方向标签(不透明 DirectionId 原文):显式 direction_id 或派生 "0"/"1"。 */
    internal fun directionLabel(routeIdx: Int, directionIdx: Int): String =
        routes[routeIdx].directions[directionIdx].label

    internal fun routeSummary(routeIdx: Int): RouteSummary {
        val rec = routes[routeIdx]
        return RouteSummary(
            id = RouteId(dict[rec.idRef]),
            name = rec.name,
            longName = rec.longName,
            routeTypeCode = rec.routeTypeCode,
            mode = rec.routeTypeCode?.let(::routeModeOf),
            agencyId = rec.agencyId,
            agencyName = rec.agencyName,
        )
    }

    /** GTFS route_type → 领域模式(见文件尾 [routeModeOfCode])。 */
    private fun routeModeOf(code: Int): RouteMode? = routeModeOfCode(code)

    /** 原始 stop_id → 静态 platform_code(站台变更时 RT assigned_stop_id 的展示解析);无则 null。 */
    internal fun stopPlatformCode(rawStopId: String): String? =
        stopIdxByRawId[rawStopId]?.let { stops[it].platformCode }

    // ── 快照编解码(docs/gtfs-native.md §17 L4 内存映像;SnapshotCodec 同模块内部件) ──

    fun writeTo(out: java.io.DataOutput) = SnapshotCodec.write(this, out)

    /** 生产路径:流式写文件,峰值内存不随索引大小翻倍。 */
    fun writeTo(file: java.io.File) = SnapshotCodec.write(this, file)

    companion object {
        /** 损坏/版本不符抛 IllegalArgumentException(由 StaticStore 捕获 → 从缓存 zip 重摄入)。 */
        fun readFrom(input: java.io.DataInput): GtfsStaticIndex = SnapshotCodec.read(input)
    }
}

/** 固定容量最大堆:堆顶 = 当前候选里最差(距离更大;同距 stopIdx 更大),最终取距离升序。 */
private class NearestStopsHeap(private val capacity: Int) {
    private val stopIdxs = IntArray(capacity)
    private val distances = DoubleArray(capacity)
    private var size = 0

    fun offer(stopIdx: Int, distance: Double) {
        if (size < capacity) {
            stopIdxs[size] = stopIdx
            distances[size] = distance
            siftUp(size)
            size++
        } else if (distance < distances[0] || (distance == distances[0] && stopIdx < stopIdxs[0])) {
            stopIdxs[0] = stopIdx
            distances[0] = distance
            siftDown(0)
        }
    }

    fun stopIdxAt(slot: Int): Int = stopIdxs[slot]

    fun sortedSlots(): List<Int> = (0 until size).sortedWith(compareBy({ distances[it] }, { stopIdxs[it] }))

    private fun worse(i: Int, j: Int): Boolean =
        distances[i] > distances[j] || (distances[i] == distances[j] && stopIdxs[i] > stopIdxs[j])

    private fun swap(i: Int, j: Int) {
        val ti = stopIdxs[i]
        stopIdxs[i] = stopIdxs[j]
        stopIdxs[j] = ti
        val td = distances[i]
        distances[i] = distances[j]
        distances[j] = td
    }

    private fun siftUp(start: Int) {
        var pos = start
        while (pos > 0) {
            val parent = (pos - 1) / 2
            if (!worse(pos, parent)) break
            swap(pos, parent)
            pos = parent
        }
    }

    private fun siftDown(start: Int) {
        var pos = start
        while (true) {
            val left = pos * 2 + 1
            if (left >= size) break
            val right = left + 1
            val worst = if (right < size && worse(right, left)) right else left
            if (!worse(worst, pos)) break
            swap(pos, worst)
            pos = worst
        }
    }
}

/** GTFS route_type → 领域模式(扩展值/未知 → null,保留 routeTypeCode)。ingest/快照/查询共用。 */
internal fun routeModeOfCode(code: Int): RouteMode? = when (code) {
    0 -> RouteMode.TRAM
    1 -> RouteMode.SUBWAY
    2 -> RouteMode.RAIL
    3 -> RouteMode.BUS
    4 -> RouteMode.FERRY
    5 -> RouteMode.CABLE_TRAM
    6 -> RouteMode.AERIAL_LIFT
    7 -> RouteMode.FUNICULAR
    11, 12 -> RouteMode.TROLLEYBUS
    else -> null
}

/** ingest 与快照加载共用的 RouteDetail 构建(众数 pattern → seq==下标;≥24h 归一 LocalTime)。 */
internal fun buildRouteDetail(dict: StringDictionary, routeRec: RouteRec, stops: Array<StopRec>): RouteDetail =
    RouteDetail(
        route = RouteSummary(
            id = RouteId(dict[routeRec.idRef]),
            name = routeRec.name,
            longName = routeRec.longName,
            routeTypeCode = routeRec.routeTypeCode,
            mode = routeRec.routeTypeCode?.let(::routeModeOfCode),
            agencyId = routeRec.agencyId,
            agencyName = routeRec.agencyName,
        ),
        directions = routeRec.directions.map { d ->
            val fareInfo = d.fareInfo ?: routeRec.fareInfo
            RouteDirection(
                id = DirectionId(d.label),
                name = d.name,
                firstBus = if (d.firstSec >= 0) gtfsLocalTime(d.firstSec) else null,
                lastBus = if (d.lastSec >= 0) gtfsLocalTime(d.lastSec) else null,
                // 旧 UI 的 fare 字符串:有结构化票价时给可读文案,否则保持 null
                fare = fareInfo?.let {
                    io.allbus.core.gtfs.fare.FareEngine.legacyFareText(it.amountText, it.amount, it.currency)
                },
                fareInfo = fareInfo,
                frequency = d.frequency,
                stops = d.modalStops.mapIndexed { seq, stopIdx ->
                    val s = stops[stopIdx]
                    StopOnRoute(
                        stopId = StopId(dict[s.idRef]),
                        name = s.name,
                        seq = seq,
                        position = s.position,
                        parentStationId = if (s.parentRawRef >= 0) StopId(dict[s.parentRawRef]) else null,
                        platformCode = s.platformCode,
                        stopCode = s.stopCode,
                        locationType = stopLocationTypeOf(s.locationType),
                        wheelchairBoarding = wheelchairOf(s.wheelchair),
                    )
                },
            )
        },
    )

/** GTFS location_type 0..4 → 领域枚举;非法值按普通站点(摄入期已过滤)。 */
internal fun stopLocationTypeOf(code: Int): StopLocationType = when (code) {
    LOCATION_STATION -> StopLocationType.STATION
    LOCATION_ENTRANCE -> StopLocationType.ENTRANCE
    LOCATION_GENERIC_NODE -> StopLocationType.GENERIC_NODE
    LOCATION_BOARDING_AREA -> StopLocationType.BOARDING_AREA
    else -> StopLocationType.STOP
}

/** GTFS wheelchair_boarding 0/1/2 → 领域枚举。 */
internal fun wheelchairOf(code: Int): WheelchairAccessibility = when (code) {
    1 -> WheelchairAccessibility.ACCESSIBLE
    2 -> WheelchairAccessibility.NOT_ACCESSIBLE
    else -> WheelchairAccessibility.UNKNOWN
}

/** GTFS pathway_mode 1..7 → 领域枚举;0/未知 → UNKNOWN。 */
internal fun pathwayModeOf(code: Int): PathwayMode = when (code) {
    1 -> PathwayMode.WALKWAY
    2 -> PathwayMode.STAIRS
    3 -> PathwayMode.MOVING_SIDEWALK
    4 -> PathwayMode.ESCALATOR
    5 -> PathwayMode.ELEVATOR
    6 -> PathwayMode.FARE_GATE
    7 -> PathwayMode.EXIT_GATE
    else -> PathwayMode.UNKNOWN
}

/** 领域枚举 → GTFS pathway_mode(快照稳定编码)。 */
internal fun pathwayModeCode(mode: PathwayMode): Int = when (mode) {
    PathwayMode.WALKWAY -> 1
    PathwayMode.STAIRS -> 2
    PathwayMode.MOVING_SIDEWALK -> 3
    PathwayMode.ESCALATOR -> 4
    PathwayMode.ELEVATOR -> 5
    PathwayMode.FARE_GATE -> 6
    PathwayMode.EXIT_GATE -> 7
    PathwayMode.UNKNOWN -> 0
}

internal const val LOCATION_STOP = 0
internal const val LOCATION_STATION = 1
internal const val LOCATION_ENTRANCE = 2
internal const val LOCATION_GENERIC_NODE = 3
internal const val LOCATION_BOARDING_AREA = 4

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
    /** 频率制班次的 headway;null = 普通模板班次。 */
    val frequency: FrequencyInfo? = null,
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
    /** GTFS route_type 原值(公告 route_type 实体命中/线路模式);缺行 → null。 */
    val routeTypeCode: Int? = null,
    /** routes.agency_id 原值;null = 未提供。 */
    val agencyId: String? = null,
    /** agency.txt 解析的机构名(优先线路 agency_id 命中,回退首行);null = 未提供。 */
    val agencyName: String? = null,
    /** v1 线路级票价摘要(ingest 期计算;快照原样持久化)。 */
    val fareInfo: FareInfo? = null,
    val directions: MutableList<DirectionRec> = mutableListOf(),
)

internal class DirectionRec(
    val label: String,
    val name: String,
    val modalStops: IntArray, // stopIdx 序列(seq == 下标)
    val firstSec: Int, // 众数 pattern 首站 min 出发秒(可 >86400)
    val lastSec: Int, // max
    /** 与线路级摘要一致;保留独立字段以便将来方向级票价规则。 */
    val fareInfo: FareInfo? = null,
    /** 方向内频率行的 headway 摘要(单一 headway 或 min/max);null = 无频率制行程。 */
    val frequency: FrequencyInfo? = null,
) {
    /** stopIdx → 众数 pattern 下标;首次查询时构建(方向总量小,热路径免 indexOf 线性扫)。 */
    private val stopPositions: Map<Int, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        HashMap<Int, Int>(modalStops.size * 2).apply {
            for (i in modalStops.indices) put(modalStops[i], i)
        }
    }

    /** 站在该方向众数 pattern 中的位置;不在 pattern → -1。 */
    fun positionOf(stopIdx: Int): Int = stopPositions[stopIdx] ?: -1
}

internal class StopRec(
    val idRef: Int,
    val name: String,
    val searchKey: String,
    val position: GeoPoint?,
    val locationType: Int = 0,
    /** 父站 stopIdx;-1 = 无父站或父站缺失。 */
    val parentRef: Int = -1,
    /** parent_station 原始 id 的字典引用;-1 = 未提供。父站缺失时仍可回退展示。 */
    val parentRawRef: Int = -1,
    val platformCode: String? = null,
    val stopCode: String? = null,
    val description: String? = null,
    val url: String? = null,
    val ttsName: String? = null,
    val zoneId: String? = null,
    val timezone: String? = null,
    /** GTFS wheelchair_boarding: 0 unknown / 1 accessible / 2 not accessible。 */
    val wheelchair: Int = 0,
    val levelId: String? = null,
    val stopAccess: String? = null,
)

/** pathways.txt:端点同时保留原始 id 字典引用与解析后的 stopIdx(-1 = 未知站点)。 */
internal class PathwayRec(
    val id: String,
    val fromIdRef: Int,
    val toIdRef: Int,
    val fromStopIdx: Int,
    val toStopIdx: Int,
    val mode: Int,
    val isBidirectional: Boolean,
    val lengthMeters: Double?,
    val traversalTimeSeconds: Int?,
    val stairCount: Int?,
    val maxSlope: Double?,
    val minWidth: Double?,
    val signpostedAs: String?,
    val reversedSignpostedAs: String?,
)

internal class LevelRec(
    val id: String,
    val index: Double?,
    val name: String?,
)

internal data class TripRec(
    val idRef: Int,
    val routeIdx: Int,
    val directionIdx: Int, // 指向 routes[routeIdx].directions
    val serviceIdx: Int, // 服务日历稠密索引(-1 = 无服务;ingest 期暂存 service_id 字典引用)
)

/** frequencies.txt 单行(服务日秒可 >86400;end 独占;exact_times 无消费方,按 headway 语义)。 */
internal class FrequencyRec(
    val tripIdx: Int,
    val startSec: Int,
    val endSec: Int,
    val headwaySec: Int,
)
