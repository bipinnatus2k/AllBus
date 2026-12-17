package io.allbus.feature.stationdetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.semantic.ArrivalCard
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.designsystem.semantic.ScopedNoticeBanner
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.model.Capability
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon

/**
 * 站点到站屏:统一 Realtime 状态壳 + ArrivalCard 列表 + 下拉刷新 + 顶栏(返回/居中站名/收藏)
 * + 底部三键栏(换向 / 提醒 / 更多[钉选小组件])。
 * 下拉刷新 M3 PullToRefreshBox → MochiRefreshIndicator(docs/liquid-glass-migration.md §四#15):
 * overscroll 由本屏显式接线(rememberMochiOverscrollEffect + LazyColumn overscrollEffect 参数),
 * 刷新指示器贴列表上沿,内容用 mochiRefreshHold 让出停住高度;刷新触发语义不变。
 */
@Suppress("LongMethod") // 屏级组合:顶栏动作 + 下拉刷新 + 站内区块 + 公告横幅 + 到站列表 + 底栏/提醒弹层
@Composable
fun StationDetailScreen(
    viewModel: StationDetailViewModel,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    /** 点击到站行 → 该线路详情(站点页原本整行无点击反馈)。 */
    onNavigateRoute: (RouteId) -> Unit = {},
    /** 底栏「提醒」保存到站提醒(复用宿主 saveAlertRule)。 */
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit = { _, _, _, _ -> },
    /** 「显示地图」开关(工单 19,默认关):开启时「更多」菜单加「地图」项,关闭不出现。 */
    mapEnabled: Boolean = false,
    /** 打开站点地图页(宿主按当前路由 stopId/routeId/site 压栈)。 */
    onNavigateToMap: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    val pinnedText = stringResource(R.string.station_pinned)
    val noWidgetText = stringResource(R.string.station_no_widget)
    val alertSavedText = stringResource(R.string.station_alert_saved)
    val arrivalsData = (state.arrivals as? Realtime.Ready)?.data
    val stop = arrivalsData?.stop
    val routes = arrivalsData?.routes.orEmpty()
    val title = stop?.name ?: stringResource(R.string.station_title)
    val favorite = state.favorite
    val directionIds = remember(routes, viewModel.routeIdRef) {
        stationDirectionIds(routes, viewModel.routeIdRef)
    }
    val alertTarget = remember(routes, viewModel.routeIdRef, state.selectedDirectionId) {
        stationAlertTarget(routes, viewModel.routeIdRef, state.selectedDirectionId)
    }
    var showAlert by rememberSaveable { mutableStateOf(false) }
    // 回调/数据用最新值包装:顶栏动作始终引用最新值,无需因轮询重建。
    val currentOnNavigateUp by rememberUpdatedState(onNavigateUp)
    val currentOnPinToWidget by rememberUpdatedState(onPinToWidget)
    val currentStop by rememberUpdatedState(stop)
    // 下拉刷新:Lazy 列表必须传 listState(刷新后钉住第 0 项,新内容从顶上出现,docs §四#15)
    val listState = rememberLazyListState()
    val overscroll = rememberMochiOverscrollEffect()
    val refreshState = rememberMochiRefreshState(overscroll, listState) {
        viewModel.refresh()
        // 轮询引擎触发后先发 Ready(refreshing=true) 再回 Ready(refreshing=false):
        // 等「进入刷新 → 刷新结束」,停驻/转圈与原 PullToRefreshBox(isRefreshing) 同拍;
        // 数据未 Ready(Loading)时 refreshing 不翻 true,限时不无限等。
        val refreshingFlow = viewModel.state
            .map { (it.arrivals as? Realtime.Ready)?.refreshing == true }
            .distinctUntilChanged()
        withTimeoutOrNull(3_000L) { refreshingFlow.first { it } }
        withTimeoutOrNull(15_000L) { refreshingFlow.first { !it } }
    }
    // 屏内自持顶栏(宿主不包 Scaffold);原 ProvideTopBarConfig + 宿主统一顶栏已随架构调整移除。
    AppScaffold(
        modifier = modifier.fillMaxSize(),
        title = title,
        navigationIcon = {
            MochiBarIconButton(onClick = currentOnNavigateUp) {
                MochiIonicon(name = "arrow-back", contentDescription = null)
            }
        },
        actions = {
            MochiBarIconButton(onClick = viewModel::toggleFavorite) {
                MochiIonicon(
                    name = "heart",
                    style = if (favorite) MochiIconStyle.Filled else MochiIconStyle.Outline,
                    contentDescription = stringResource(
                        if (favorite) R.string.station_unfavorite else R.string.station_favorite,
                    ),
                )
            }
        },
    ) {
        Box(
            Modifier
                .fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    RealtimeStateView(
                        state = state.arrivals,
                        onRetry = viewModel::refresh,
                        modifier = Modifier.fillMaxSize(),
                        readyContent = { arrivals, _ ->
                            val sections = remember(state.station) { stationSections(state.station) }
                            val visibleRoutes = visibleRouteArrivals(arrivals.routes, state.selectedDirectionId)
                            LazyColumn(
                                state = listState,
                                overscrollEffect = overscroll,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .mochiRefreshHold(refreshState),
                            ) {
                                if (!sections.isEmpty) {
                                    item(key = "station/sections", contentType = "station-sections") {
                                        StationSectionsBlock(sections)
                                    }
                                }
                                if (state.scopedNotices.isNotEmpty()) {
                                    item(key = "notice/banner", contentType = "notice-banner") {
                                        ScopedNoticeBanner(
                                            notices = state.scopedNotices,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                visibleRoutes.forEach { routeArrivals ->
                                    items(
                                        items = routeArrivals.arrivals,
                                        // 不含 index:到站重排/刷新时同一辆车保持同一 key;方向并入避免双向同车次冲突。
                                        key = { arrival ->
                                            val direction = routeArrivals.directionId?.raw ?: ""
                                            "${routeArrivals.route.id.raw}:$direction:${arrival.vehicleId?.raw ?: arrival.eta}"
                                        },
                                        contentType = { "arrival" },
                                    ) { arrival ->
                                        ArrivalCard(
                                            arrival = arrival,
                                            routeLabel = routeArrivals.route.name,
                                            // §19:到站增强 chips 只在后端声明 ARRIVAL_DETAILS 后展示
                                            showDetails = Capability.ARRIVAL_DETAILS in state.caps,
                                            onClick = { onNavigateRoute(routeArrivals.route.id) },
                                        )
                                    }
                                }
                            }
                        },
                    )
                    // 刷新指示器:贴列表上沿(与滚动内容同一顶边),未拉取时 alpha=0 不渲染。
                    MochiRefreshIndicator(
                        state = refreshState,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
                StationDetailBottomBar(
                    onSwitchDirection = viewModel::switchDirection,
                    onOpenAlert = { showAlert = true },
                    onPinWidget = {
                        val target = currentStop
                        if (target != null) {
                            scope.launch {
                                val pinned = currentOnPinToWidget(target, viewModel.routeId)
                                toastState.show(if (pinned) pinnedText else noWidgetText)
                            }
                        }
                    },
                    directionEnabled = directionIds.size > 1,
                    alertEnabled = stop != null && alertTarget != null,
                    pinEnabled = stop != null,
                    extraMoreItems = stationMapMoreItems(
                        mapEnabled = mapEnabled,
                        label = stringResource(R.string.station_menu_map),
                        onClick = onNavigateToMap,
                    ),
                )
            }
            MochiToastHost(
                state = toastState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        if (showAlert && stop != null && alertTarget != null) {
            StationAlertSheet(
                routeName = alertTarget.routeName,
                stopName = stop.name,
                onConfirmRule = { _, leadMinutes ->
                    onSaveAlertRule(stop.id, alertTarget.routeId, leadMinutes, viewModel.site)
                    toastState.show(alertSavedText)
                },
                onDismiss = { showAlert = false },
            )
        }
    }
}

/**
 * 站点详情「更多」地图项(工单 19,纯函数供单测):开关关 → 空列表;开 → 单项
 * (icon `map` 已确认在 mochi-icons ionicons 目录内)。
 */
internal fun stationMapMoreItems(
    mapEnabled: Boolean,
    label: String,
    onClick: () -> Unit,
): List<StationDetailMoreItem> = if (mapEnabled) {
    listOf(StationDetailMoreItem(label = label, iconName = "map", onClick = onClick))
} else {
    emptyList()
}

/** 站点到站提醒弹层壳:MochiSheet + 站点/提前量配置内容,确认后交回调用方落库。 */
@Composable
private fun StationAlertSheet(
    routeName: String,
    stopName: String,
    onConfirmRule: suspend (stopName: String, leadMinutes: Int) -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss, modifier = modifier) {
        MochiSheetContent {
            AlertConfigBottomDialogContent(
                routeName = routeName,
                stopName = stopName,
                stops = listOf(stopName),
                onConfirm = { name, leadMinutes ->
                    // 先落库再收起:弹层的 rememberCoroutineScope 会随组合移除被取消,
                    // 先 dismiss 会让写入落空(与 RouteDetail 同一修法)
                    scope.launch {
                        runCatching { onConfirmRule(name, leadMinutes) }
                        onDismiss()
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}
