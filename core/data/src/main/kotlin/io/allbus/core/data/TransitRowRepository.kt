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
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

/**
 * 列表页/详情页行引用:key 由来源面板生成(history/favorite/nearby)。
 * 主页预览与详情页必须用同一个 key,共享 bounds 过渡才能配对(docs/architecture.md §12)。
 */
data class RouteRowRef(
    val key: String,
    val routeId: RouteId,
    val routeName: String,
    val refStopId: StopId? = null,
    val refDirectionId: DirectionId? = null,
)

data class StopRowRef(
    val key: String,
    val stopId: StopId,
    val stopName: String,
)

/** 线路行渲染所需数据:线路详情(方向/终点/首末班)+ 提醒规则 + 参照站到站合并后的快照。 */
data class RouteRowState(
    val key: String,
    val routeId: RouteId,
    val routeName: String,
    val refStopId: StopId? = null,
    val refStopName: String? = null,
    val headsign: String? = null,
    val stops: List<StopOnRoute> = emptyList(),
    val hasClock: Boolean = false,
    val arrival: Arrival? = null,
    val firstBus: LocalTime? = null,
    val lastBus: LocalTime? = null,
    val loading: Boolean = true,
)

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
)

/** 主页与详情页同 key 的行标识(路由 key 前缀区分来源面板,避免同线路在两面板撞 key)。 */
fun historyRowKey(kind: HistoryKind, refId: String): String = "history:${kind.raw}:$refId"

fun favoriteRowKey(type: FavoriteKind, refId: String): String = "favorite:${type.raw}:$refId"

fun nearbyStopRowKey(stopId: StopId): String = "nearby:stop:${stopId.raw}"

/**
 * 行数据门面(主页预览 + 历史/收藏/附近详情共用):
 * 线路行走 [RouteDetailCache][io.allbus.core.backend.RouteDetailCache] 取方向/首末班/终点,
 * 叠加提醒规则与参照站实时到站;站点行直接观察站点到站。
 * 行级 collect → 轮询跟随可见性(滚出即取消,与既有 Home 设计一致)。
 */
class TransitRowRepository(
    private val transit: TransitClient,
    private val alertRules: AlertRuleDao,
) {

    fun routeRow(ref: RouteRowRef): Flow<RouteRowState> = combine(
        detailFlow(ref.routeId),
        alertRules.all(),
        arrivalFlow(ref),
    ) { detail, rules, realtime ->
        buildRouteRow(ref, detail, rules, realtime)
    }

    fun stopRow(ref: StopRowRef): Flow<StopRowState> = combine(
        transit.observeStopArrivals(ref.stopId),
        alertRules.all(),
    ) { realtime, rules ->
        buildStopRow(ref, realtime, rules)
    }

    /** 先发 loading 快照(线路名立即可见),再发详情结果;失败时保持静态信息降级。 */
    private fun detailFlow(routeId: RouteId): Flow<TransitOutcome<RouteDetail>?> = flow {
        emit(null)
        emit(transit.route(routeId))
    }

    /** 无参照站的线路历史 → 没有可观察的到站流(不伪造实时数据)。 */
    private fun arrivalFlow(ref: RouteRowRef): Flow<Realtime<StopArrivals>?> =
        ref.refStopId?.let { stopId -> transit.observeStopArrivals(stopId, ref.routeId) } ?: flowOf(null)

    private fun buildRouteRow(
        ref: RouteRowRef,
        detail: TransitOutcome<RouteDetail>?,
        rules: List<AlertRuleEntity>,
        realtime: Realtime<StopArrivals>?,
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
        val arrival = realtime?.dataOrNull?.routes
            ?.firstOrNull { route ->
                route.route.id == ref.routeId &&
                    (ref.refDirectionId == null || route.directionId == ref.refDirectionId)
            }
            ?.arrivals
            ?.firstOrNull()
        return RouteRowState(
            key = ref.key,
            routeId = ref.routeId,
            routeName = ref.routeName,
            refStopId = ref.refStopId,
            refStopName = refStop?.name,
            headsign = direction?.headsign ?: direction?.stops?.lastOrNull()?.name,
            stops = direction?.stops.orEmpty(),
            hasClock = rules.hasClock(ref),
            arrival = arrival,
            firstBus = direction?.firstBus,
            lastBus = direction?.lastBus,
            loading = detail == null,
        )
    }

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
                        it.enabled && it.stopId == ref.stopId.raw && it.routeId == routeArrivals.route.id.raw
                    },
                )
            },
            loading = realtime is Realtime.Loading,
        )
    }

    /** 有参照站 → 只认该站的规则;无参照站(旧历史行)→ 线路下任一规则即视为已开启。 */
    private fun List<AlertRuleEntity>.hasClock(ref: RouteRowRef): Boolean = any { rule ->
        rule.enabled &&
            rule.routeId == ref.routeId.raw &&
            (ref.refStopId == null || rule.stopId == ref.refStopId.raw)
    }
}
