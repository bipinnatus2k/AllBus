package io.allbus.core.data

import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.Arrival
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.dataOrNull
import java.time.Clock
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform

/**
 * 列表页/详情页行引用:key 由来源面板生成(history/favorite/nearby)。
 * 主页预览与详情页必须用同一个 key,共享 bounds 过渡才能配对(docs/architecture.md §12)。
 *
 * [site] 决定这行问哪个后端/哪座城市(docs/multi-backend.md §9.2);null = 主站点
 * (P1 的过渡形态:P3 持久化带 site 后,历史/收藏行会总是自带 site)。
 */
data class RouteRowRef(
    val key: String,
    val routeId: RouteId,
    val routeName: String,
    val refStopId: StopId? = null,
    val refDirectionId: DirectionId? = null,
    val site: SiteId? = null,
)

data class StopRowRef(
    val key: String,
    val stopId: StopId,
    val stopName: String,
    val site: SiteId? = null,
)

/**
 * 线路行静态信息:线路详情(方向/终点/首末班)+ 提醒规则 + 参照站名。
 * 与网络状态无关 —— 名称来自收集者自己的 ref,详情加载后只是补齐,UI 不做 loading 分支。
 */
data class RouteRowState(
    val key: String,
    val routeId: RouteId,
    val routeName: String,
    val refStopId: StopId? = null,
    val refStopName: String? = null,
    val headsign: String? = null,
    val stops: List<StopOnRoute> = emptyList(),
    val hasClock: Boolean = false,
    val firstBus: LocalTime? = null,
    val lastBus: LocalTime? = null,
    val site: SiteId? = null,
)

/**
 * 行实时子状态(实时槽的渲染输入,与静态信息分离):
 * [Loading] 静默不占位(列表级 loading 表现由各列表决定);[Ready] 且 arrival=null → 「暂无实时」。
 */
sealed interface RowRealtime {
    data object Loading : RowRealtime

    data class Ready(
        val routeName: String? = null,
        val arrival: Arrival? = null,
    ) : RowRealtime
}

/** 站点行里的单条线路(到站列表 + 该线路在本站是否已设提醒)。 */
data class StopArrivalRow(
    val routeId: RouteId,
    val routeName: String,
    val arrivals: List<Arrival>,
    val hasClock: Boolean = false,
)

data class StopRowState(
    val key: String,
    val stopId: StopId,
    val stopName: String,
    val routes: List<StopArrivalRow> = emptyList(),
    val loading: Boolean = true,
    val site: SiteId? = null,
)

/**
 * 主页与详情页同 key 的行标识(路由 key 前缀区分来源面板,避免同线路在两面板撞 key)。
 *
 * site 段参与 display key(docs/multi-backend.md §10.2):不同后端/城市的同 refId 必须得到
 * 不同 key——否则 LazyColumn 会因重复 key 崩溃,或两行共用同一节点显示错数据。
 * site=null 时 key 与旧格式**逐字符相同**(单后端装载零变化)。
 */
fun historyRowKey(kind: HistoryKind, refId: String, site: SiteId? = null): String =
    "history:${kind.raw}:${siteSegment(site)}$refId"

fun favoriteRowKey(type: FavoriteKind, refId: String, site: SiteId? = null): String =
    "favorite:${type.raw}:${siteSegment(site)}$refId"

fun nearbyStopRowKey(stopId: StopId, site: SiteId? = null): String =
    "nearby:stop:${siteSegment(site)}${stopId.raw}"

/** 空串 = 无 site(保持旧 key 格式);非空时以 `/` 结尾作为段分隔。 */
private fun siteSegment(site: SiteId?): String = site?.let { "$it/" }.orEmpty()

/**
 * 行数据门面(主页预览 + 历史/收藏/附近详情共用):
 * 线路行走 [RouteDetailCache][io.allbus.core.backend.RouteDetailCache] 取方向/首末班/终点,
 * 叠加提醒规则与参照站实时到站;站点行直接观察站点到站。
 *
 * 网络部件按语义键池化(与面板 display key 无关):
 * - 多个收集者共享同一条上游,首拉只发一次(弱网不齐射);
 * - 滚出 [stopTimeoutMs] 内重挂 → 续流零网络;超过后上游停轮询(「滚出即停」契约不变);
 * - 滚出 [retainTtlMs] 内重挂 → stale-while-revalidate:先发缓存快照,后台静默刷新。
 * 拼装(build*)每收集者一份:display key/名称始终来自收集者自己的 ref。
 */
class TransitRowRepository(
    private val transit: TransitClient,
    private val alertRules: AlertRuleDao,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
    private val retainTtlMs: Long = DEFAULT_RETAIN_TTL_MS,
    private val stopTimeoutMs: Long = DEFAULT_STOP_TIMEOUT_MS,
) {

    /**
     * 池键 = 语义身份(不含 display key/routeName):同站点/同站在不同面板共享上游。
     * **site 必须参与**(docs/multi-backend.md §9.2):两后端/两城的同名 stopId/routeId 若共享
     * 上游,A 面板的行会显示 B 的数据——最难排查的一类串流。
     * Primary = 主站点(工单 01:显式状态,与 Resolved 不共享池 → 旧行为保持)。
     */
    private data class ArrivalsKey(val site: SiteResolution, val stopId: StopId, val routeId: RouteId?)

    private data class DetailKey(val site: SiteResolution, val routeId: RouteId)

    private interface PoolEntry {
        /** 最近一次携带数据的发射时刻(TTL 判定只认数据,不认 Loading)。 */
        val dataAt: AtomicLong

        val lastAccess: AtomicLong

        /** 存活收集者计数(reap 只清零订阅部件,防活跃上游被误逐出产生双拉)。 */
        val subscribers: AtomicInteger
    }

    /** 到站部件:TTL 内重挂先发缓存 Ready(refreshing),重启后的 Loading 被抑制(SWR)。 */
    private inner class ArrivalsEntry(key: ArrivalsKey) : PoolEntry {
        override val dataAt = AtomicLong(0)
        override val lastAccess = AtomicLong(clock.millis())
        override val subscribers = AtomicInteger(0)

        private val state: StateFlow<Realtime<StopArrivals>> = siteStopArrivals(key)
            .onEach { if (it !is Realtime.Loading) dataAt.set(clock.millis()) }
            .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMs), Realtime.Loading)

        fun warm(): Flow<Realtime<StopArrivals>> = counted(
            flow {
                (state.value as? Realtime.Ready)
                    ?.takeIf { clock.millis() - dataAt.get() < retainTtlMs }
                    ?.let { emit(it.copy(refreshing = true)) }
                emitAll(state.filterNotFreshLoading())
            },
        )

        private fun StateFlow<Realtime<StopArrivals>>.filterNotFreshLoading(): Flow<Realtime<StopArrivals>> =
            transform { v ->
                val fresh = clock.millis() - dataAt.get() < retainTtlMs
                if (v !is Realtime.Loading || !fresh) emit(v)
            }
    }

    /** 按池键取到站流(工单 04:站点解算收拢,[resolveSite] 统一入口,分叉不再散落)。 */
    private fun siteStopArrivals(key: ArrivalsKey): Flow<Realtime<StopArrivals>> = flow {
        val site = key.site.resolveSite { transit.primarySite()?.site }
        if (site != null) {
            emitAll(transit.observeStopArrivals(StopRef(site, key.stopId), key.routeId))
        } else {
            // 无激活后端:流内等价于显式引用路径的 Unsupported 错误,由 orchestrator 报
            emitAll(transit.observeStopArrivals(key.stopId, key.routeId))
        }
    }

    private fun siteDetail(key: DetailKey): Flow<TransitOutcome<RouteDetail>> = flow {
        val site = key.site.resolveSite { transit.primarySite()?.site }
        emit(
            if (site != null) {
                transit.route(RouteRef(site, key.routeId))
            } else {
                transit.route(key.routeId)
            },
        )
    }

    /** 线路详情部件:静态信息不过期,保留值打底;重启后的「重取中」null 被抑制。 */
    private inner class DetailEntry(key: DetailKey) : PoolEntry {
        override val dataAt = AtomicLong(0)
        override val lastAccess = AtomicLong(clock.millis())
        override val subscribers = AtomicInteger(0)

        private val state: StateFlow<TransitOutcome<RouteDetail>?> = detailFlow(key)
            .onEach { if (it != null) dataAt.set(clock.millis()) }
            .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMs), null)

        fun warm(): Flow<TransitOutcome<RouteDetail>?> = counted(
            flow {
                val snapshot = state.value
                if (snapshot != null) emit(snapshot)
                emitAll(
                    state.transform { v ->
                        // 已有静态信息时,重启上游的重取中 null 不把行打回 loading
                        if (v != null || snapshot == null) emit(v)
                    },
                )
            },
        )
    }

    /** 收集者计数:onStart/onCompletion 与行收集生命周期一一对应,reap 据此判断部件是否在用。 */
    private fun <T> PoolEntry.counted(upstream: Flow<T>): Flow<T> = upstream
        .onStart { subscribers.incrementAndGet() }
        .onCompletion { subscribers.decrementAndGet() }

    private val detailPool = ConcurrentHashMap<DetailKey, DetailEntry>()
    private val arrivalsPool = ConcurrentHashMap<ArrivalsKey, ArrivalsEntry>()

    /** 提醒规则单飞共享:任意多行只挂一个 DAO Flow。 */
    private val rules: Flow<List<AlertRuleEntity>> =
        alertRules.all().shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMs), replay = 1)

    /**
     * 线路行静态部件:详情(方向/首末班/参照站名)+ 提醒规则。
     * 与实时到站拆成两条流:静态变化稀有,实时刷新只重组到站槽位。
     */
    fun routeRowStatic(ref: RouteRowRef): Flow<RouteRowState> = combine(
        pooledDetail(ref.site.toResolution(), ref.routeId),
        rules,
    ) { detail, alertList ->
        buildRouteRow(ref, detail, alertList)
    }

    /** 线路行实时部件:参照站到站(方向过滤取首条);无参照站直接空 Ready(暂无实时),不发拉取。 */
    fun routeRowRealtime(ref: RouteRowRef): Flow<RowRealtime> =
        (ref.refStopId?.let { pooledArrivals(ref.site.toResolution(), it, ref.routeId) } ?: flowOf(null))
            .map { realtime ->
                when {
                    realtime is Realtime.Loading -> RowRealtime.Loading
                    else -> RowRealtime.Ready(arrival = matchedArrival(ref, realtime))
                }
            }

    fun stopRow(ref: StopRowRef): Flow<StopRowState> = combine(
        pooledArrivals(ref.site.toResolution(), ref.stopId, routeId = null),
        rules,
    ) { realtime, alertList ->
        buildStopRow(ref, realtime, alertList)
    }

    /** 站点行实时部件(收藏/历史里的站点条目):首条线路名 + 首条到站。 */
    fun stopRowRealtime(ref: StopRowRef): Flow<RowRealtime> =
        pooledArrivals(ref.site.toResolution(), ref.stopId, routeId = null).map { realtime ->
            when (realtime) {
                is Realtime.Loading -> RowRealtime.Loading
                else -> realtime.dataOrNull?.routes?.firstOrNull()?.let { route ->
                    RowRealtime.Ready(routeName = route.route.name, arrival = route.arrivals.firstOrNull())
                } ?: RowRealtime.Ready()
            }
        }

    /** 先发 loading 快照(线路名立即可见),再发详情结果;失败时保持静态信息降级。 */
    private fun detailFlow(key: DetailKey): Flow<TransitOutcome<RouteDetail>?> = flow {
        emit(null)
        emitAll(siteDetail(key))
    }

    private fun pooledDetail(site: SiteResolution, routeId: RouteId): Flow<TransitOutcome<RouteDetail>?> {
        reap()
        val key = DetailKey(site, routeId)
        val entry = detailPool.computeIfAbsent(key) { DetailEntry(key) }
        entry.lastAccess.set(clock.millis())
        return entry.warm()
    }

    private fun pooledArrivals(
        site: SiteResolution,
        stopId: StopId,
        routeId: RouteId?,
    ): Flow<Realtime<StopArrivals>> {
        reap()
        val key = ArrivalsKey(site, stopId, routeId)
        val entry = arrivalsPool.computeIfAbsent(key) { ArrivalsEntry(key) }
        entry.lastAccess.set(clock.millis())
        return entry.warm()
    }

    /** 回收:无收集者且 TTL 内无访问无新数据的部件;有收集者的部件绝不逐出(否则双上游双拉)。 */
    private fun reap() {
        val now = clock.millis()
        detailPool.entries.removeIf { (_, entry) -> entry.evictable(now) }
        arrivalsPool.entries.removeIf { (_, entry) -> entry.evictable(now) }
    }

    private fun PoolEntry.evictable(now: Long): Boolean =
        subscribers.get() == 0 && now - max(dataAt.get(), lastAccess.get()) > retainTtlMs

    private fun buildRouteRow(
        ref: RouteRowRef,
        detail: TransitOutcome<RouteDetail>?,
        rules: List<AlertRuleEntity>,
    ): RouteRowState {
        val routeDetail = (detail as? TransitOutcome.Ok)?.value
        val direction = routeDetail?.let { d ->
            d.directions.firstOrNull { it.id == ref.refDirectionId } ?: d.directions.firstOrNull()
        }
        val refStop = ref.refStopId?.let { stopId ->
            direction?.stop(stopId)
                ?: routeDetail?.directions?.asSequence()
                    ?.flatMap { it.stops.asSequence() }
                    ?.firstOrNull { it.stopId == stopId }
        }
        return RouteRowState(
            key = ref.key,
            routeId = ref.routeId,
            routeName = ref.routeName,
            refStopId = ref.refStopId,
            refStopName = refStop?.name,
            headsign = direction?.headsign ?: direction?.stops?.lastOrNull()?.name,
            stops = direction?.stops.orEmpty(),
            hasClock = rules.hasClock(ref),
            firstBus = direction?.firstBus,
            lastBus = direction?.lastBus,
            site = ref.site,
        )
    }

    /** 参照站 + 方向过滤的首条到站(实时部件专用;静态部件不碰到站上游;null 上游 → 无到站)。 */
    private fun matchedArrival(ref: RouteRowRef, realtime: Realtime<StopArrivals>?): Arrival? =
        realtime?.dataOrNull?.routes
            ?.firstOrNull { route ->
                route.route.id == ref.routeId &&
                    (ref.refDirectionId == null || route.directionId == ref.refDirectionId)
            }
            ?.arrivals
            ?.firstOrNull()

    private fun buildStopRow(
        ref: StopRowRef,
        realtime: Realtime<StopArrivals>,
        rules: List<AlertRuleEntity>,
    ): StopRowState {
        val data = realtime.dataOrNull
        return StopRowState(
            key = ref.key,
            stopId = ref.stopId,
            stopName = data?.stop?.name ?: ref.stopName,
            routes = data?.routes.orEmpty().map { routeArrivals ->
                StopArrivalRow(
                    routeId = routeArrivals.route.id,
                    routeName = routeArrivals.route.name,
                    arrivals = routeArrivals.arrivals,
                    hasClock = rules.any {
                        it.enabled && it.stopId == ref.stopId.raw && it.routeId == routeArrivals.route.id.raw &&
                            ruleMatchesSite(it, ref.site)
                    },
                )
            },
            loading = realtime is Realtime.Loading,
            site = ref.site,
        )
    }

    /** 有参照站 → 只认该站的规则;无参照站(旧历史行)→ 线路下任一规则即视为已开启。 */
    private fun List<AlertRuleEntity>.hasClock(ref: RouteRowRef): Boolean = any { rule ->
        rule.enabled &&
            rule.routeId == ref.routeId.raw &&
            ruleMatchesSite(rule, ref.site) &&
            (ref.refStopId == null || rule.stopId == ref.refStopId.raw)
    }

    /**
     * 站点归属参与「已设提醒」判定(工单 12 核对项):跨后端/跨城市的同名 route/stop
     * 不得互相点亮——backendId 与 cityId 都要相等;旧规则(两列为 NULL)= 通配,保持旧行为。
     */
    private fun ruleMatchesSite(rule: AlertRuleEntity, site: SiteId?): Boolean =
        (rule.backendId == null && rule.cityId == null) ||
            (site?.backendId?.raw == rule.backendId && site?.cityId == rule.cityId)

    private companion object {
        /** 保留快照 TTL:与 RouteDetailCache 对齐。 */
        const val DEFAULT_RETAIN_TTL_MS = 60_000L

        /** 滚出后上游停轮询的宽限:快速滚动往返零成本续流。 */
        const val DEFAULT_STOP_TIMEOUT_MS = 3_000L
    }
}
