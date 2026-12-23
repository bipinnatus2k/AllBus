package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.designsystem.semantic.ScopedNoticeBanner
import io.allbus.core.designsystem.semantic.StopTimeline
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.TripModification
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.dataOrNull
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.theme.MochiTheme

private val fetchedAtFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 线路详情屏回调集合:屏级只传一个稳定对象,避免屏/内容函数参数膨胀。 */
private class RouteDetailActions(
    val onDirectionSelect: (DirectionId) -> Unit,
    val onRefresh: () -> Unit,
    val onSelectStop: (StopId) -> Unit,
    val onToggleFavorite: () -> Unit,
    val onStopClick: (StopId, RouteId) -> Unit,
    val onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    val onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    val onNavigateToAlight: (RouteId, DirectionId, StopId, SiteId?) -> Unit,
    val onNavigateToMap: (RouteId, DirectionId, SiteId?) -> Unit,
    val mapEnabled: Boolean,
    val site: SiteId?,
)

/**
 * 线路详情屏(smartbus-beijing 实时跟踪页布局还原):
 * 顶栏(返回/居中线路名/收藏) + RouteMetaBar(信息卡) + 选中站 FocusCard
 * + 横向线路图↔纵向站点时间轴 + 刷新 FAB + 底部四键栏
 * (时刻表 / 提醒 / 更多[视图切换、钉选小组件] / 换向) + 发车时刻表弹层。
 */
@Composable
fun RouteDetailScreen(
    onNavigateStop: (StopId, RouteId) -> Unit,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    viewModel: RouteDetailViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onNavigateToAlight: (RouteId, DirectionId, StopId, SiteId?) -> Unit = { _, _, _, _ -> },
    /** 「显示地图」开关(工单 19,默认关):开启时「更多」菜单加「地图」项,关闭不出现。 */
    mapEnabled: Boolean = false,
    /** 打开线路地图:参数 = (routeId, 当前方向, 站点归属)。 */
    onNavigateToMap: (RouteId, DirectionId, SiteId?) -> Unit = { _, _, _ -> },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 退出(返回/顶栏/切 Tab)时落浏览历史:路线 + 当前方向 + 当前选中站,供历史行实时到站参照。
    DisposableEffect(viewModel) {
        onDispose { viewModel.recordHistoryOnExit() }
    }
    AppScaffold(
        modifier = modifier.fillMaxSize(),
        title = state.detail?.getOrNull()?.route?.name ?: stringResource(R.string.route_title),
        navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
        actions = {
            MochiBarIconButton(onClick = viewModel::toggleFavorite) {
                MochiIonicon(
                    name = "heart",
                    style = if (state.favorite) MochiIconStyle.Filled else MochiIconStyle.Outline,
                    contentDescription = stringResource(
                        if (state.favorite) R.string.route_unfavorite else R.string.route_favorite,
                    ),
                )
            }
        },
    ) {
        when (val detail = state.detail) {
            null -> Unit
            is TransitOutcome.Err -> ErrorState(
                message = errorText(detail.error),
                onRetry = viewModel::reloadDetail,
                modifier = Modifier.padding(16.dp),
            )
            is TransitOutcome.Ok -> {
                val arrivals by viewModel.arrivalsForSelected.collectAsStateWithLifecycle()
                RouteDetailContent(
                    detail = detail.value,
                    state = state,
                    arrivals = arrivals,
                    actions = RouteDetailActions(
                        onDirectionSelect = viewModel::switchDirection,
                        onRefresh = viewModel::refresh,
                        onSelectStop = viewModel::selectStop,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onStopClick = onNavigateStop,
                        onPinToWidget = onPinToWidget,
                        onSaveAlertRule = onSaveAlertRule,
                        onNavigateToAlight = onNavigateToAlight,
                        onNavigateToMap = onNavigateToMap,
                        mapEnabled = mapEnabled,
                        site = viewModel.resolvedSite,
                    ),
                )
            }
        }
    }
}

/** 当前屏渲染所需的派生快照(方向/选中站/能力门控结果),由 [RouteDetailContent] 一次计算后下发。 */
private class RouteDetailScene(
    val detail: RouteDetail,
    val direction: RouteDirection,
    val selectedStop: StopOnRoute?,
    val selectedStopId: StopId?,
    val arrivals: Realtime<StopArrivals>?,
    val realtime: Realtime<RouteRealtime>,
    val scopedNotices: List<Notice>,
    val favorite: Boolean,
    val modifications: List<TripModification>,
    val showFareInfo: Boolean,
    val showFrequency: Boolean,
    val showArrivalDetails: Boolean,
    val stopNames: List<String>,
)

@Composable
private fun RouteDetailContent(
    detail: RouteDetail,
    state: RouteDetailUiState,
    arrivals: Realtime<StopArrivals>?,
    actions: RouteDetailActions,
    modifier: Modifier = Modifier,
) {
    val toastState = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    var verticalView by rememberSaveable { mutableStateOf(false) }
    var showSchedule by rememberSaveable { mutableStateOf(false) }
    var showAlert by rememberSaveable { mutableStateOf(false) }

    val dir = state.directionId ?: detail.directions.first().id
    val direction = detail.directions.first { it.id == dir }
    // 卡片始终有参照站:VM 进入即自动选中(最近站/首站),这里再兜底首站,避免加载窗口内卡片闪没。
    val selectedStop = state.selectedStopId?.let { direction.stop(it) } ?: direction.stops.firstOrNull()
    val refreshing = (state.realtime as? Realtime.Ready)?.refreshing == true
    val fetchedAtMs = (state.realtime as? Realtime.Ready)?.fetchedAtMs
    val pinDoneText = stringResource(R.string.route_pin_done)
    val pinMissingText = stringResource(R.string.route_pin_missing)
    val alertSavedText = stringResource(R.string.route_alert_saved)
    val modifications = remember(state.staticModifications, state.realtime, state.caps) {
        routeModifications(state)
    }
    val scene = RouteDetailScene(
        detail = detail,
        direction = direction,
        selectedStop = selectedStop,
        selectedStopId = state.selectedStopId,
        arrivals = arrivals,
        realtime = state.realtime,
        scopedNotices = state.scopedNotices,
        favorite = state.favorite,
        modifications = modifications,
        showFareInfo = Capability.FARE_INFO in state.caps,
        showFrequency = Capability.FREQUENCY_INFO in state.caps,
        showArrivalDetails = Capability.ARRIVAL_DETAILS in state.caps,
        stopNames = remember(direction) { direction.stops.map { it.name } },
    )
    val switchDirection: () -> Unit = {
        detail.directions.firstOrNull { it.id != dir }?.let { actions.onDirectionSelect(it.id) }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            RouteDetailHeader(
                scene = scene,
                actions = actions,
                onOpenSchedule = { showSchedule = true },
            )
            RouteDetailBottomSection(
                scene = scene,
                actions = actions,
                verticalView = verticalView,
                onOpenSchedule = { showSchedule = true },
                onOpenAlert = { showAlert = true },
                onToggleView = { verticalView = !verticalView },
                onPinWidget = {
                    scope.launch {
                        val target = selectedStop ?: direction.stops.first()
                        val summary = StopSummary(
                            target.stopId,
                            target.name,
                            target.position,
                            listOf(detail.route.id),
                        )
                        val pinned = actions.onPinToWidget(summary, detail.route.id.raw)
                        toastState.show(if (pinned) pinDoneText else pinMissingText)
                    }
                },
                onSwitchDirection = switchDirection,
            )
        }
        // 刷新 FAB:悬于底栏上方右下角
        RefreshFab(
            refreshing = refreshing,
            fetchedAtMs = fetchedAtMs,
            onRefresh = actions.onRefresh,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 80.dp),
        )
        MochiToastHost(state = toastState, modifier = Modifier.align(Alignment.BottomCenter))
    }
    if (showSchedule) {
        ScheduleSheet(
            routeName = detail.route.name,
            directions = detail.directions,
            initialDirectionId = dir,
            onDismiss = { showSchedule = false },
            quote = state.fareQuote,
        )
    }
    if (showAlert) {
        AlertRuleSheet(
            routeName = detail.route.name,
            defaultStopName = selectedStop?.name ?: direction.stops.first().name,
            stopNames = scene.stopNames,
            onConfirmRule = { stopName, leadMinutes ->
                val target = direction.stops.firstOrNull { it.name == stopName } ?: direction.stops.first()
                actions.onSaveAlertRule(target.stopId, detail.route.id, leadMinutes, actions.site)
                toastState.show(alertSavedText)
            },
            onDismiss = { showAlert = false },
        )
    }
}

private fun routeModifications(state: RouteDetailUiState): List<TripModification> =
    if (Capability.TRIP_MODIFICATIONS !in state.caps) {
        emptyList()
    } else {
        (state.staticModifications + state.realtime.dataOrNull?.modifications.orEmpty())
            .distinctBy { it.id to it.tripIds }
    }

@Composable
private fun RouteDetailHeader(
    scene: RouteDetailScene,
    actions: RouteDetailActions,
    onOpenSchedule: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        val direction = scene.direction
        RouteMetaBar(
            routeName = scene.detail.route.name,
            startName = direction.stops.first().name,
            endName = direction.headsign ?: direction.stops.last().name,
            firstBus = direction.firstBus,
            lastBus = direction.lastBus,
            fare = direction.fare,
            fareInfo = if (scene.showFareInfo) direction.fareInfo else null,
            frequency = if (scene.showFrequency) direction.frequency else null,
            serviceOpen = routeServiceOpen(LocalTime.now(), direction.firstBus, direction.lastBus),
            progress = routeMetaProgress(direction, scene.realtime),
            onOpenSchedule = onOpenSchedule,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        // 场景化运营提醒:只显示命中当前线路/方向的 scope 公告;无匹配时整块隐藏。
        RouteScopedNotices(scene.scopedNotices)
        if (scene.modifications.isNotEmpty()) {
            DetourBanner(
                modifications = scene.modifications,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        scene.selectedStop?.let { stop ->
            FocusCard(
                stopName = stop.name,
                arrivals = arrivalsForDirection(scene.arrivals, scene.direction.id),
                firstBus = scene.direction.firstBus,
                favorite = scene.favorite,
                onToggleFavorite = actions.onToggleFavorite,
                onOpenStop = { actions.onStopClick(stop.stopId, scene.detail.route.id) },
                showArrivalDetails = scene.showArrivalDetails,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ColumnScope.RouteDetailBottomSection(
    scene: RouteDetailScene,
    actions: RouteDetailActions,
    verticalView: Boolean,
    onOpenSchedule: () -> Unit,
    onOpenAlert: () -> Unit,
    onToggleView: () -> Unit,
    onPinWidget: () -> Unit,
    onSwitchDirection: () -> Unit,
) {
    RouteTimelineView(
        direction = scene.direction,
        realtime = scene.realtime,
        verticalView = verticalView,
        selectedStopId = scene.selectedStopId,
        onRetry = actions.onRefresh,
        onSelectStop = actions.onSelectStop,
        modifier = Modifier.fillMaxWidth().weight(1f),
    )
    RouteDetailBottomBar(
        isVerticalView = verticalView,
        onOpenSchedule = onOpenSchedule,
        onOpenAlert = onOpenAlert,
        onToggleView = onToggleView,
        onPinWidget = onPinWidget,
        onSwitchDirection = onSwitchDirection,
        extraMoreItems = listOf(
            // 工单 13:溢出菜单追加「下车提醒」,带入当前线路/方向/选中站/站点归属
            RouteDetailMoreItem(
                label = stringResource(R.string.route_menu_alight),
                iconName = "notifications",
                onClick = {
                    val direction = scene.direction
                    val target = scene.selectedStop ?: direction.stops.first()
                    actions.onNavigateToAlight(scene.detail.route.id, direction.id, target.stopId, actions.site)
                },
            ),
        ) + routeMapMoreItems(
            mapEnabled = actions.mapEnabled,
            label = stringResource(R.string.route_menu_map),
            onClick = { actions.onNavigateToMap(scene.detail.route.id, scene.direction.id, actions.site) },
        ),
    )
}

/** 场景化公告横幅:无匹配(空列表)时整块不渲染。 */
@Composable
private fun RouteScopedNotices(notices: List<Notice>, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    ScopedNoticeBanner(
        notices = notices,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** 提醒弹层壳:MochiSheet + 站点/提前量配置内容,确认后交回调用方落库;地图屏复用。 */
@Composable
fun AlertRuleSheet(
    routeName: String,
    defaultStopName: String,
    stopNames: List<String>,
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
                stopName = defaultStopName,
                stops = stopNames,
                onConfirm = { stopName, leadMinutes ->
                    // 先落库再收起:弹层的作用域会随组合移除被取消;finally 保证异常/取消也收起。
                    scope.launch {
                        try {
                            onConfirmRule(stopName, leadMinutes)
                        } finally {
                            onDismiss()
                        }
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun RefreshFab(
    refreshing: Boolean,
    fetchedAtMs: Long?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = if (refreshing) {
        stringResource(R.string.route_refreshing)
    } else {
        val hhMm = fetchedAtMs?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(fetchedAtFormatter)
        } ?: "--:--"
        stringResource(R.string.route_refresh_updated, hhMm)
    }
    MochiButton(
        onClick = onRefresh,
        style = MochiButtonStyle.Glass,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = modifier.testTag("route/refresh-fab"),
    ) {
        MochiIonicon(
            name = "refresh",
            contentDescription = stringResource(R.string.route_cd_refresh),
            tint = MochiTheme.colorScheme.primary,
            size = 16.dp,
        )
        Text(
            text = text,
            style = MochiTheme.textStyles.labelSmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 实时状态壳:横/纵两种时间轴视图按开关切换。 */
@Composable
private fun RouteTimelineView(
    direction: RouteDirection,
    realtime: Realtime<RouteRealtime>,
    verticalView: Boolean,
    selectedStopId: StopId?,
    onRetry: () -> Unit,
    onSelectStop: (StopId) -> Unit,
    modifier: Modifier = Modifier,
) {
    RealtimeStateView(
        state = realtime,
        onRetry = onRetry,
        modifier = modifier,
        readyContent = { data, _ ->
            // 只随方向/实时数据变化重算;避免整屏任意重组都重建每站视图列表。
            val views = remember(direction, data) { stopRealtimeViews(direction, data) }
            if (verticalView) {
                VerticalStopTimeline(
                    direction = direction,
                    realtimeViews = views,
                    selectedStopId = selectedStopId,
                    onStopClick = onSelectStop,
                )
            } else {
                StopTimeline(
                    direction = direction,
                    realtimeViews = views,
                    selectedStopId = selectedStopId,
                    onStopClick = onSelectStop,
                )
            }
        },
    )
}

/**
 * 线路详情「更多」地图项(工单 19,纯函数供单测):开关关 → 空列表;开 → 单项
 * (icon `map` 已确认在 mochi-icons ionicons 目录内)。
 */
internal fun routeMapMoreItems(
    mapEnabled: Boolean,
    label: String,
    onClick: () -> Unit,
): List<RouteDetailMoreItem> = if (mapEnabled) {
    listOf(RouteDetailMoreItem(label = label, iconName = "map", onClick = onClick))
} else {
    emptyList()
}

/** 选中站方向的到站预报(前 2 班);Ready 才有数据,其余状态按无车处理。 */
private fun arrivalsForDirection(realtime: Realtime<StopArrivals>?, directionId: DirectionId): List<Arrival> {
    val data = (realtime as? Realtime.Ready)?.data ?: return emptyList()
    val route = data.routes.firstOrNull { it.directionId == directionId } ?: data.routes.firstOrNull()
    return route?.arrivals?.take(2).orEmpty()
}

// region Preview

/** 线路详情整屏(地图关闭):顶栏 + 信息卡 + 焦点卡 + 线路图 + 底栏 + 刷新钮(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteDetailPreview() {
    AllBusTheme(isDynamicColor = false) {
        val detail = remember { previewRouteDetail() }
        val state = remember(detail) { previewRouteDetailState(detail) }
        val arrivals = remember(detail) { previewRouteArrivals(detail) }
        val actions = remember { previewRouteDetailActions() }
        AppScaffold(
            modifier = Modifier.fillMaxSize(),
            title = detail.route.name,
            navigationIcon = { MochiBackButton(onClick = {}) },
            actions = {
                MochiBarIconButton(onClick = {}) {
                    MochiIonicon(
                        name = "heart",
                        style = MochiIconStyle.Filled,
                        contentDescription = stringResource(R.string.route_unfavorite),
                    )
                }
            },
        ) {
            RouteDetailContent(
                detail = detail,
                state = state,
                arrivals = arrivals,
                actions = actions,
            )
        }
    }
}

private fun previewRouteDetail(): RouteDetail {
    val direction = RouteDirection(
        id = DirectionId("d1"),
        name = "去程",
        headsign = "世界之窗",
        firstBus = LocalTime.of(6, 0),
        lastBus = LocalTime.of(22, 30),
        fare = "¥2",
        stops = listOf(
            StopOnRoute(StopId("s1"), "科技园总站", 0),
            StopOnRoute(StopId("s2"), "高新园地铁站", 1),
            StopOnRoute(StopId("s3"), "深大地铁站", 2),
            StopOnRoute(StopId("s4"), "科苑北站", 3),
            StopOnRoute(StopId("s5"), "高新南环路", 4),
            StopOnRoute(StopId("s6"), "世界之窗", 5),
        ),
    )
    return RouteDetail(
        route = RouteSummary(
            id = RouteId("B737"),
            name = "B737 路",
            longName = "科技园总站—世界之窗",
        ),
        directions = listOf(direction),
    )
}

private fun previewRouteDetailState(detail: RouteDetail): RouteDetailUiState {
    val direction = detail.directions.first()
    return RouteDetailUiState(
        detail = TransitOutcome.Ok(detail),
        directionId = direction.id,
        realtime = Realtime.Ready(
            data = RouteRealtime(
                routeId = detail.route.id,
                directionId = direction.id,
                vehicles = listOf(
                    BusOnRoute(
                        vehicleId = VehicleId("v1"),
                        label = "K1",
                        atStopSeq = 2,
                        status = VehicleStatus.AT_STOP,
                        eta = Eta.In(3),
                    ),
                    BusOnRoute(
                        vehicleId = VehicleId("v2"),
                        label = "K2",
                        atStopSeq = 4,
                        status = VehicleStatus.MOVING,
                        eta = Eta.In(9),
                    ),
                ),
            ),
            fetchedAtMs = 1_700_000_000_000L,
        ),
        favorite = true,
        selectedStopId = StopId("s4"),
        caps = setOf(Capability.ARRIVAL_DETAILS),
    )
}

private fun previewRouteArrivals(detail: RouteDetail): Realtime<StopArrivals> = Realtime.Ready(
    data = StopArrivals(
        stop = StopSummary(StopId("s4"), "科苑北站"),
        routes = listOf(
            RouteArrivals(
                route = detail.route,
                directionId = detail.directions.first().id,
                arrivals = listOf(
                    Arrival(eta = Eta.In(3), stopsAway = 2),
                    Arrival(eta = Eta.In(9), stopsAway = 5),
                ),
            ),
        ),
    ),
    fetchedAtMs = 1_700_000_000_000L,
)

private fun previewRouteDetailActions(): RouteDetailActions = RouteDetailActions(
    onDirectionSelect = {},
    onRefresh = {},
    onSelectStop = {},
    onToggleFavorite = {},
    onStopClick = { _, _ -> },
    onPinToWidget = { _, _ -> true },
    onSaveAlertRule = { _, _, _, _ -> },
    onNavigateToAlight = { _, _, _, _ -> },
    onNavigateToMap = { _, _, _ -> },
    mapEnabled = false,
    site = null,
)

// endregion
