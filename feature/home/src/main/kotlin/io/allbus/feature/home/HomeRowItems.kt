@file:Suppress("TooManyFunctions")

package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.HistoryKind
import io.allbus.core.data.RouteRowRef
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.data.StopRowRef
import io.allbus.core.data.StopRowState
import io.allbus.core.data.TransitRowRepository
import io.allbus.core.data.favoriteRowKey
import io.allbus.core.data.historyRowKey
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme

/** 列表行(线路或站点):三张详情屏与主页预览共用同一套渲染。 */
sealed interface HomeRow {
    val key: String

    data class Route(val state: RouteRowState) : HomeRow {
        override val key: String get() = state.key
    }

    data class Stop(val state: StopRowState) : HomeRow {
        override val key: String get() = state.key
    }
}

/** 条目 → 静态初始行(名字立即可见,不伪造实时信息):首帧即真布局,不用骨架。 */
fun FavoriteEntry.staticRow(): HomeRow = when (type) {
    FavoriteKind.ROUTE -> routeStaticRow(rowKey(), refId, name, refStopId, site)
    FavoriteKind.STOP -> stopStaticRow(rowKey(), refId, name, site)
}

/** 历史条目 → 静态初始行;无 refId(QUERY)无可渲染行。 */
fun HistoryEntry.staticRow(): HomeRow? {
    val refId = refId ?: return null
    return when (kind) {
        HistoryKind.ROUTE -> routeStaticRow(rowKey(), refId, name, refStopId, site)
        HistoryKind.STOP -> stopStaticRow(rowKey(), refId, name, site)
        HistoryKind.QUERY -> null
    }
}

/**
 * 行键的唯一计算点(工单 14:同一条目的行键此前在 staticRow/toRef/observe 各算一次,
 * 改一处漏三处就是重复 key 崩溃)。收藏与历史的键格式由各自 rowKey 决定。
 */
fun FavoriteEntry.rowKey(): String = favoriteRowKey(type, refId, site)

fun HistoryEntry.rowKey(): String = refId?.let { historyRowKey(kind, it, site) }.orEmpty()

private fun routeStaticRow(
    key: String,
    refId: String,
    name: String,
    refStopId: StopId?,
    site: SiteId?,
) = HomeRow.Route(
    RouteRowState(key = key, routeId = RouteId(refId), routeName = name, refStopId = refStopId, site = site),
)

private fun stopStaticRow(key: String, refId: String, name: String, site: SiteId?) = HomeRow.Stop(
    StopRowState(key = key, stopId = StopId(refId), stopName = name, site = site),
)

private fun HistoryEntry.toRouteRef(refId: String): RouteRowRef = RouteRowRef(
    key = rowKey(),
    routeId = RouteId(refId),
    routeName = name,
    refStopId = refStopId,
    refDirectionId = refDirectionId,
    site = site,
)

private fun HistoryEntry.toStopRef(refId: String): StopRowRef =
    StopRowRef(rowKey(), StopId(refId), name, site)

private fun FavoriteEntry.toRouteRef(): RouteRowRef = RouteRowRef(
    key = rowKey(),
    routeId = RouteId(refId),
    routeName = name,
    refStopId = refStopId,
    refDirectionId = refDirectionId,
    site = site,
)

private fun FavoriteEntry.toStopRef(): StopRowRef =
    StopRowRef(rowKey(), StopId(refId), name, site)

/** 历史条目 → 行静态流(线路条目:详情 补齐 方向/首末班/参照站名;站点条目:静态即条目本身;QUERY 无行)。 */
fun TransitRowRepository.historyRowStatic(entry: HistoryEntry): Flow<HomeRow>? {
    val refId = entry.refId ?: return null
    return when (entry.kind) {
        HistoryKind.ROUTE -> routeRowStatic(entry.toRouteRef(refId)).map { HomeRow.Route(it) }
        HistoryKind.STOP -> flowOf(stopStaticRow(entry.rowKey(), refId, entry.name, entry.site))
        HistoryKind.QUERY -> null
    }
}

/** 历史条目 → 行实时流(线路=参照站到站;站点=首条到站;QUERY 无行)。 */
fun TransitRowRepository.historyRowRealtime(entry: HistoryEntry): Flow<RowRealtime>? {
    val refId = entry.refId ?: return null
    return when (entry.kind) {
        HistoryKind.ROUTE -> routeRowRealtime(entry.toRouteRef(refId))
        HistoryKind.STOP -> stopRowRealtime(entry.toStopRef(refId))
        HistoryKind.QUERY -> null
    }
}

/** 收藏条目 → 行静态流(线路条目:详情补齐方向/首末班/参照站名;站点条目:静态即条目本身)。 */
fun TransitRowRepository.favoriteRowStatic(entry: FavoriteEntry): Flow<HomeRow> = when (entry.type) {
    FavoriteKind.ROUTE -> routeRowStatic(entry.toRouteRef()).map { HomeRow.Route(it) }
    FavoriteKind.STOP -> flowOf(
        stopStaticRow(entry.rowKey(), entry.refId, entry.name, entry.site),
    )
}

/** 收藏条目 → 行实时流(线路=参照站到站;站点=首条到站)。 */
fun TransitRowRepository.favoriteRowRealtime(entry: FavoriteEntry): Flow<RowRealtime> = when (entry.type) {
    FavoriteKind.ROUTE -> routeRowRealtime(entry.toRouteRef())
    FavoriteKind.STOP -> stopRowRealtime(entry.toStopRef())
}

/** 上车提醒配置目标:线路 + 候选站(默认站已选好)。 */
data class AlertTarget(
    val routeId: RouteId,
    val routeName: String,
    val stops: List<StopOnRoute>,
    val defaultStop: StopOnRoute,
    /** 该线路所属站点(docs/multi-backend.md §10.1):提醒规则按站点观测,跨站同 id 不会串。 */
    val site: SiteId? = null,
) {
    /** 弹层打开期间反复读取,构造时一次成形,避免每次组合重新 map。 */
    val stopNames: List<String> = stops.map { it.name }

    fun resolve(stopName: String): StopOnRoute = stops.firstOrNull { it.name == stopName } ?: defaultStop
}

/**
 * 线路行 → 统一行 UI(资源化文案在此落,详情/主页零分支复用)。
 * 行主体换 [MochiListRow](docs/liquid-glass-migration.md §四 #9:不传 overline 的行包装换 Mochi 行体系,
 * 线路名/参照站/开往方向/首末班全部保留);静态信息直读([RouteRowState] 已与实时无关),
 * [realtimeFlow] 仍交由 [RealtimeSlot] 在槽作用域内收集 —— 刷新只重组徽标,不重排整行。
 * Q-b:不再渲染常驻提醒 chip,长按行经 [MochiContextMenu] 呼出「设置到站提醒」。
 */
@Composable
fun RouteRowItem(
    row: RouteRowState,
    realtimeFlow: Flow<RowRealtime>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    onClickClock: (AlertTarget) -> Unit = {},
    extraMenuItems: List<MochiItem> = emptyList(),
) {
    val subtitle = listOfNotNull(
        row.refStopName,
        row.headsign?.let { stringResource(R.string.home_row_to, it) },
    ).joinToString(separator = " · ")
    val alertTarget = row.alertTarget()
    val setAlertLabel = stringResource(R.string.home_row_set_alert)
    val menuItems = buildList {
        alertTarget?.let { target ->
            add(
                MochiItem(
                    label = setAlertLabel,
                    icon = { tint ->
                        MochiIonicon(name = "notifications", contentDescription = null, tint = tint)
                    },
                    onClick = { onClickClock(target) },
                ),
            )
        }
        addAll(extraMenuItems)
    }
    RowContextMenu(items = menuItems, modifier = modifier) {
        MochiListRow(
            title = row.routeName,
            onClick = onClick,
            subtitle = subtitle.ifEmpty { null },
            // 首末班(tabular-nums 字阶在主题里);有副标题/实时时随标题基线缩小落在行内
            value = operatingText(row.firstBus, row.lastBus),
            leading = { MochiIonicon(name = "bus") },
            status = { RealtimeSlot(realtimeFlow) },
        )
    }
}

/** 站点行 → 统一行 UI(实时尾槽:首条线路名 + 首条到站,槽内收集)。 */
@Composable
fun StopRowItem(
    row: StopRowState,
    realtimeFlow: Flow<RowRealtime>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    extraMenuItems: List<MochiItem> = emptyList(),
) = RowContextMenu(items = extraMenuItems, modifier = modifier) {
    MochiListRow(
        title = row.stopName,
        onClick = onClick,
        subtitle = stringResource(DesignsystemR.string.search_kind_stop),
        leading = { MochiIonicon(name = "location") },
        status = { RealtimeSlot(realtimeFlow) },
    )
}

/** 长按上下文菜单壳:无菜单项时退化为普通容器,避免空菜单拦截手势。 */
@Composable
internal fun RowContextMenu(
    items: List<MochiItem>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (items.isEmpty()) {
        Box(modifier) { content() }
    } else {
        MochiContextMenu(items = items, modifier = modifier, content = content)
    }
}

/** 线路行 → 提醒弹层目标:默认参照站,无参照站回退方向首站;详情未加载时无目标。 */
fun RouteRowState.alertTarget(): AlertTarget? {
    val default = refStopId?.let { id -> stops.firstOrNull { it.stopId == id } }
        ?: stops.firstOrNull()
        ?: refStopId?.let { id -> StopOnRoute(id, refStopName.orEmpty(), 0) }
        ?: return null
    val candidates = stops.ifEmpty { listOf(default) }
    return AlertTarget(
        routeId = routeId,
        routeName = routeName,
        stops = candidates,
        defaultStop = default,
        site = site,
    )
}

/** 附近线路行 → 提醒弹层目标(该行的站就是当前站点)。 */
fun StopRowState.alertTarget(route: StopArrivalRow): AlertTarget {
    val stop = StopOnRoute(stopId = stopId, name = stopName, seq = 0)
    return AlertTarget(
        routeId = route.routeId,
        routeName = route.routeName,
        stops = listOf(stop),
        defaultStop = stop,
        site = site,
    )
}

/**
 * 统一的共享行:主页预览与详情列表都经它渲染。
 * [row] 为静态信息(首帧由条目静态信息打底);[realtimeFlow] 不在列表作用域收集 ——
 * 由 [RealtimeSlot] 实时槽在槽作用域内收集,实时刷新只重组徽标,不重排整行。
 * [extraMenuItems] 追加到长按上下文菜单尾部(如收藏页「取消关注」)。
 */
@Composable
fun HomeRowListItem(
    row: HomeRow,
    realtimeFlow: Flow<RowRealtime>,
    modifier: Modifier = Modifier,
    onClickRoute: () -> Unit = {},
    onClickStop: () -> Unit = {},
    onClickClock: (AlertTarget) -> Unit = {},
    extraMenuItems: List<MochiItem> = emptyList(),
) = when (row) {
    is HomeRow.Route -> RouteRowItem(
        row = row.state,
        realtimeFlow = realtimeFlow,
        modifier = modifier,
        onClick = onClickRoute,
        onClickClock = onClickClock,
        extraMenuItems = extraMenuItems,
    )

    is HomeRow.Stop -> StopRowItem(
        row = row.state,
        realtimeFlow = realtimeFlow,
        modifier = modifier,
        onClick = onClickStop,
        extraMenuItems = extraMenuItems,
    )
}

// region Preview

/** 统一行:线路行(长按菜单 + 实时槽)/ 站点行(首条线路实时)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeRowItemsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column {
                RouteRowItem(
                    row = RouteRowState(
                        key = "preview:route:1",
                        routeId = RouteId("1"),
                        routeName = "1路",
                        refStopId = StopId("s1"),
                        refStopName = "中心站",
                        headsign = "科技园区",
                        stops = listOf(StopOnRoute(StopId("s1"), "中心站", 0)),
                        firstBus = LocalTime.of(6, 0),
                        lastBus = LocalTime.of(22, 30),
                    ),
                    realtimeFlow = MutableStateFlow(
                        RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
                    ),
                )
                StopRowItem(
                    row = StopRowState(
                        key = "preview:stop:s1",
                        stopId = StopId("s1"),
                        stopName = "中心站",
                        routes = listOf(
                            StopArrivalRow(
                                routeId = RouteId("1"),
                                routeName = "1路",
                                arrivals = listOf(Arrival(eta = Eta.In(5), stopsAway = 3)),
                            ),
                        ),
                        loading = false,
                    ),
                    realtimeFlow = MutableStateFlow(
                        RowRealtime.Ready(routeName = "1路", arrival = Arrival(eta = Eta.In(5), stopsAway = 3)),
                    ),
                )
            }
        }
    }
}

// endregion
