package io.allbus.feature.routedetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.dataOrNull
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import java.time.Instant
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
import ui.feice.mochi.theme.MochiTheme

private val fetchedAtFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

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
    val arrivals by viewModel.arrivalsForSelected.collectAsStateWithLifecycle()
    // 退出(返回/顶栏/切 Tab)时落浏览历史:路线 + 当前方向 + 当前选中站,供历史行实时到站参照。
    DisposableEffect(viewModel) {
        onDispose { viewModel.recordHistoryOnExit() }
    }
    val name = state.detail?.getOrNull()?.route?.name ?: stringResource(R.string.route_title)
    val currentOnNavigateUp by rememberUpdatedState(onNavigateUp)
    val favorite = state.favorite
    // 屏内自持顶栏(宿主不包 Scaffold);原 ProvideTopBarConfig + 宿主统一顶栏已随架构调整移除。
    AppScaffold(
        modifier = modifier.fillMaxSize(),
        title = name,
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
                        if (favorite) R.string.route_unfavorite else R.string.route_favorite,
                    ),
                )
            }
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize(),
        ) {
            when (val detail = state.detail) {
                is TransitOutcome.Err -> ErrorState(
                    message = errorText(detail.error),
                    onRetry = viewModel::reloadDetail,
                    modifier = Modifier.padding(16.dp),
                )

                is TransitOutcome.Ok -> RouteDetailContent(
                    detail = detail.value,
                    state = state,
                    arrivals = arrivals,
                    onDirectionSelect = viewModel::switchDirection,
                    onRefresh = viewModel::refresh,
                    onSelectStop = viewModel::selectStop,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onStopClick = onNavigateStop,
                    onPinToWidget = onPinToWidget,
                    onSaveAlertRule = onSaveAlertRule,
                    onNavigateToAlight = onNavigateToAlight,
                    mapEnabled = mapEnabled,
                    onNavigateToMap = onNavigateToMap,
                    site = viewModel.site,
                )

                null -> Unit
            }
        }
    }
}

@Suppress("LongMethod") // 屏内容装配:元信息/公告/改道/焦点卡/时间轴/底栏在同一布局层级中
@Composable
private fun RouteDetailContent(
    detail: RouteDetail,
    state: RouteDetailUiState,
    arrivals: Realtime<StopArrivals>?,
    onDirectionSelect: (DirectionId) -> Unit,
    onRefresh: () -> Unit,
    onSelectStop: (StopId) -> Unit,
    onToggleFavorite: () -> Unit,
    onStopClick: (StopId, RouteId) -> Unit,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    onNavigateToAlight: (RouteId, DirectionId, StopId, SiteId?) -> Unit,
    modifier: Modifier = Modifier,
    site: SiteId? = null,
    mapEnabled: Boolean = false,
    onNavigateToMap: (RouteId, DirectionId, SiteId?) -> Unit = { _, _, _ -> },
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
    val stopNames = remember(direction) { direction.stops.map { it.name } }
    // §19 能力门控:改道横幅只在后端声明 TRIP_MODIFICATIONS 后展示;
    // route_detail 静态改道 + route_realtime 实时改道合并去重(仅实现其一的后端也能展示)。
    val modifications = remember(state.staticModifications, state.realtime, state.caps) {
        if (Capability.TRIP_MODIFICATIONS !in state.caps) {
            emptyList()
        } else {
            (state.staticModifications + state.realtime.dataOrNull?.modifications.orEmpty())
                .distinctBy { it.id to it.tripIds }
        }
    }
    // 票价/频率/到站增强同理按声明门控;字段缺失再隐藏(§19「字段缺失即隐藏」)
    val showFareInfo = Capability.FARE_INFO in state.caps
    val showFrequency = Capability.FREQUENCY_INFO in state.caps
    val showArrivalDetails = Capability.ARRIVAL_DETAILS in state.caps

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            val switchDirection: () -> Unit = {
                detail.directions.firstOrNull { it.id != dir }?.let { onDirectionSelect(it.id) }
            }
            RouteMetaBar(
                startName = direction.stops.first().name,
                endName = direction.headsign ?: direction.stops.last().name,
                firstBus = direction.firstBus,
                lastBus = direction.lastBus,
                fare = direction.fare,
                fareInfo = if (showFareInfo) direction.fareInfo else null,
                frequency = if (showFrequency) direction.frequency else null,
                onOpenSchedule = { showSchedule = true },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            // 场景化运营提醒:只显示命中当前线路/方向的 scope 公告;无匹配时整块隐藏。
            RouteScopedNotices(state.scopedNotices)
            if (modifications.isNotEmpty()) {
                DetourBanner(
                    modifications = modifications,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (selectedStop != null) {
                FocusCard(
                    stopName = selectedStop?.name.orEmpty(),
                    arrivals = arrivalsForDirection(arrivals, dir),
                    firstBus = direction.firstBus,
                    favorite = state.favorite,
                    onToggleFavorite = onToggleFavorite,
                    onOpenStop = { selectedStop?.let { onStopClick(it.stopId, detail.route.id) } },
                    showArrivalDetails = showArrivalDetails,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            RouteTimelineView(
                direction = direction,
                realtime = state.realtime,
                verticalView = verticalView,
                selectedStopId = state.selectedStopId,
                onRetry = onRefresh,
                onSelectStop = onSelectStop,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            RouteDetailBottomBar(
                isVerticalView = verticalView,
                onOpenSchedule = { showSchedule = true },
                onOpenAlert = { showAlert = true },
                onToggleView = { verticalView = !verticalView },
                onPinWidget = {
                    scope.launch {
                        val target = selectedStop ?: direction.stops.first()
                        val summary = StopSummary(target.stopId, target.name, target.position, listOf(detail.route.id))
                        val pinned = onPinToWidget(summary, detail.route.id.raw)
                        toastState.show(if (pinned) pinDoneText else pinMissingText)
                    }
                },
                onSwitchDirection = switchDirection,
                extraMoreItems = listOf(
                    // 工单 13:溢出菜单追加「下车提醒」,带入当前线路/方向/选中站/站点归属
                    RouteDetailMoreItem(
                        label = stringResource(R.string.route_menu_alight),
                        iconName = "notifications",
                        onClick = {
                            val target = selectedStop ?: direction.stops.first()
                            onNavigateToAlight(detail.route.id, direction.id, target.stopId, site)
                        },
                    ),
                    // 工单 19:「显示地图」开关开启时追加「地图」(ionicons `map`,已确认存在);关时整项不出现
                ) + routeMapMoreItems(
                    mapEnabled = mapEnabled,
                    label = stringResource(R.string.route_menu_map),
                    onClick = { onNavigateToMap(detail.route.id, direction.id, site) },
                ),
            )
        }
        // 刷新 FAB(仿 web 版 RefreshButton):悬于底栏上方右下角
        RefreshFab(
            refreshing = refreshing,
            fetchedAtMs = fetchedAtMs,
            onRefresh = onRefresh,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 80.dp),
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
            stopNames = stopNames,
            onConfirmRule = { stopName, leadMinutes ->
                val target = direction.stops.firstOrNull { it.name == stopName } ?: direction.stops.first()
                onSaveAlertRule(target.stopId, detail.route.id, leadMinutes, site)
                toastState.show(alertSavedText)
            },
            onDismiss = { showAlert = false },
        )
    }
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

/** 上车提醒弹层壳:MochiSheet + 站点/提前量配置内容,确认后交回调用方落库。 */
@Composable
private fun AlertRuleSheet(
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
                    // 先落库再收起:弹层的 rememberCoroutineScope 会随组合移除被取消,
                    // 先 dismiss 会让写入落空(与 HomeDetailScaffold 同一修法)
                    scope.launch {
                        runCatching { onConfirmRule(stopName, leadMinutes) }
                        onDismiss()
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
    // 原刷新中的图标旋转动画已随性能排查移除,仅保留文案状态切换。
    val text = if (refreshing) {
        stringResource(R.string.route_refreshing)
    } else {
        val hhMm = fetchedAtMs?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(fetchedAtFormatter)
        } ?: "--:--"
        stringResource(R.string.route_refresh_updated, hhMm)
    }
    // M3 Surface 胶囊 → MochiButton 玻璃样式(docs/liquid-glass-migration.md §四#12):
    // 浮在内容上的玻璃按钮,backdrop 取 LocalMochiBackdrop.current(组件默认值);玻璃关时回退 Tonal 实色。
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
