package io.allbus.feature.home

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.allbus.core.component.layout.sharedCardBounds
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.data.StopRowState
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopOnRoute

/** 列表行(线路或站点):三张详情屏与主页预览共用同一套渲染与共享 key。 */
sealed interface HomeRow {
    val key: String

    data class Route(val state: RouteRowState) : HomeRow {
        override val key: String get() = state.key
    }

    data class Stop(val state: StopRowState) : HomeRow {
        override val key: String get() = state.key
    }
}

/** 上车提醒配置目标:线路 + 候选站(默认站已选好)。 */
data class AlertTarget(
    val routeId: RouteId,
    val routeName: String,
    val stops: List<StopOnRoute>,
    val defaultStop: StopOnRoute,
) {
    val stopNames: List<String> get() = stops.map { it.name }

    fun resolve(stopName: String): StopOnRoute = stops.firstOrNull { it.name == stopName } ?: defaultStop
}

/** 线路行状态 → 统一行 UI(资源化文案在此落,详情/主页零分支复用)。 */
@Composable
fun RouteRowItem(
    state: RouteRowState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    onClickSetClock: () -> Unit = {},
) {
    RouteListItem(
        row = RouteRowUi(
            routeName = state.routeName,
            stopName = state.refStopName,
            headsign = state.headsign,
            hasClock = state.hasClock,
            arrival = state.arrival,
            fallbackText = if (state.loading) null else noRealtimeText(),
            routeStatus = operatingText(state.firstBus, state.lastBus),
            showSetClockButton = state.stops.isNotEmpty(),
        ),
        modifier = modifier,
        onClick = onClick,
        onClickSetClock = onClickSetClock,
    )
}

/** 站点行状态 → 统一行 UI(取最近一条到站做尾部)。 */
@Composable
fun StopRowItem(
    state: StopRowState,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val first = state.routes.firstOrNull()
    StopListItem(
        stopName = state.stopName,
        modifier = modifier,
        routeName = first?.routeName,
        arrival = first?.arrivals?.firstOrNull(),
        fallbackText = if (state.loading) null else noRealtimeText(),
        onClick = onClick,
    )
}

/** 线路行 → 提醒弹层目标:默认参照站,无参照站回退方向首站;详情未加载时无目标。 */
fun RouteRowState.alertTarget(): AlertTarget? {
    val default = refStopId?.let { id -> stops.firstOrNull { it.stopId == id } }
        ?: stops.firstOrNull()
        ?: refStopId?.let { id -> StopOnRoute(id, refStopName.orEmpty(), 0) }
        ?: return null
    val candidates = if (stops.isEmpty()) listOf(default) else stops
    return AlertTarget(routeId = routeId, routeName = routeName, stops = candidates, defaultStop = default)
}

/** 附近线路行 → 提醒弹层目标(该行的站就是当前站点)。 */
fun StopRowState.alertTarget(route: StopArrivalRow): AlertTarget {
    val stop = StopOnRoute(stopId = stopId, name = stopName, seq = 0)
    return AlertTarget(routeId = route.routeId, routeName = route.routeName, stops = listOf(stop), defaultStop = stop)
}

/**
 * 统一的共享行:主页预览与详情列表都经它渲染,列表项与 [sharedKey] 同源,
 * 共享 bounds 过渡前后是同一个 ListItem(docs/architecture.md §12)。
 */
@Composable
fun HomeRowListItem(
    row: HomeRow?,
    sharedKey: String,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    onClickRoute: () -> Unit = {},
    onClickStop: () -> Unit = {},
    onClickClock: (AlertTarget) -> Unit = {},
) {
    val sharedModifier = modifier.sharedCardBounds(sharedKey, sharedTransitionScope, animatedVisibilityScope)
    when (row) {
        null -> RouteListItemPlaceholder(sharedModifier)
        is HomeRow.Route -> RouteRowItem(
            state = row.state,
            modifier = sharedModifier,
            onClick = onClickRoute,
            onClickSetClock = { row.state.alertTarget()?.let(onClickClock) },
        )

        is HomeRow.Stop -> StopRowItem(
            state = row.state,
            modifier = sharedModifier,
            onClick = onClickStop,
        )
    }
}
