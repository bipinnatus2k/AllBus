package io.allbus.feature.routedetail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.designsystem.semantic.StopTimeline
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.model.Arrival
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val fetchedAtFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 线路详情屏(smartbus-beijing 实时跟踪页布局还原):
 * 顶栏(返回/线路名/收藏) + RouteMetaBar(起终点/换向/首末票价/时刻表入口)
 * + 选中站 FocusCard + 横向线路图↔纵向站点时间轴 + 刷新 FAB + 底部三键栏
 * (上车提醒弹层 / 视图切换 / 钉选小组件) + 发车时刻表弹层。
 */
@Composable
fun RouteDetailScreen(
    onNavigateStop: (StopId, RouteId) -> Unit,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    onSaveAlertRule: suspend (StopId, RouteId, Int) -> Unit,
    viewModel: RouteDetailViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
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
    // 只在标题/收藏态变化时重建:否则每次轮询都会生成新的 lambda 实例,顶栏槽位随之重组。
    val topBarConfig = remember(name, favorite) {
        TopBarConfig(
            title = name,
            navigationIcon = {
                IconButton(onClick = currentOnNavigateUp) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
            actions = {
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        imageVector = if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(
                            if (favorite) R.string.route_unfavorite else R.string.route_favorite,
                        ),
                    )
                }
            },
        )
    }
    ProvideTopBarConfig(topBarConfig)
    Box(
        modifier = modifier.fillMaxSize(),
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
            )

            null -> Unit
        }
    }
}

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
    onSaveAlertRule: suspend (StopId, RouteId, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var verticalView by rememberSaveable { mutableStateOf(false) }
    var showSchedule by rememberSaveable { mutableStateOf(false) }
    var showAlert by rememberSaveable { mutableStateOf(false) }

    val dir = state.directionId ?: detail.directions.first().id
    val direction = detail.directions.first { it.id == dir }
    val selectedStop = state.selectedStopId?.let { direction.stop(it) }
    val refreshing = (state.realtime as? Realtime.Ready)?.refreshing == true
    val fetchedAtMs = (state.realtime as? Realtime.Ready)?.fetchedAtMs
    val pinDoneText = stringResource(R.string.route_pin_done)
    val pinMissingText = stringResource(R.string.route_pin_missing)
    val alertSavedText = stringResource(R.string.route_alert_saved)
    val stopNames = remember(direction) { direction.stops.map { it.name } }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            RouteMetaBar(
                startName = direction.stops.first().name,
                endName = direction.headsign ?: direction.stops.last().name,
                firstBus = direction.firstBus,
                lastBus = direction.lastBus,
                fare = direction.fare,
                onToggleDirection = {
                    detail.directions.firstOrNull { it.id != dir }?.let { onDirectionSelect(it.id) }
                },
                onOpenSchedule = { showSchedule = true },
            )
            AnimatedVisibility(visible = selectedStop != null) {
                FocusCard(
                    stopName = selectedStop?.name.orEmpty(),
                    arrivals = arrivalsForDirection(arrivals, dir),
                    firstBus = direction.firstBus,
                    favorite = state.favorite,
                    onToggleFavorite = onToggleFavorite,
                    onOpenStop = { selectedStop?.let { onStopClick(it.stopId, detail.route.id) } },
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
                onToggleView = { verticalView = !verticalView },
                onOpenAlert = { showAlert = true },
                onPinWidget = {
                    scope.launch {
                        val target = selectedStop ?: direction.stops.first()
                        val summary = StopSummary(target.stopId, target.name, target.position, listOf(detail.route.id))
                        val pinned = onPinToWidget(summary, detail.route.id.raw)
                        snackbar.showSnackbar(if (pinned) pinDoneText else pinMissingText)
                    }
                },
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
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }

    if (showSchedule) {
        ScheduleSheet(
            routeName = detail.route.name,
            directions = detail.directions,
            initialDirectionId = dir,
            onDismiss = { showSchedule = false },
        )
    }
    if (showAlert) {
        AlertRuleSheet(
            routeName = detail.route.name,
            defaultStopName = selectedStop?.name ?: direction.stops.first().name,
            stopNames = stopNames,
            onConfirmRule = { stopName, leadMinutes ->
                val target = direction.stops.firstOrNull { it.name == stopName } ?: direction.stops.first()
                onSaveAlertRule(target.stopId, detail.route.id, leadMinutes)
                snackbar.showSnackbar(alertSavedText)
            },
            onDismiss = { showAlert = false },
        )
    }
}

/** 上车提醒弹层壳:ModalBottomSheet + 站点/提前量配置内容,确认后交回调用方落库。 */
@OptIn(ExperimentalMaterial3Api::class)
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
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        AlertConfigBottomDialogContent(
            routeName = routeName,
            stopName = defaultStopName,
            stops = stopNames,
            onConfirm = { stopName, leadMinutes ->
                scope.launch { onConfirmRule(stopName, leadMinutes) }
                onDismiss()
            },
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun RefreshFab(
    refreshing: Boolean,
    fetchedAtMs: Long?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 只在刷新中转动:旋转值在 Draw 阶段读取,不触发重组;空闲时不保留动画时钟。
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(refreshing) {
        if (!refreshing) {
            rotation.snapTo(0f)
            return@LaunchedEffect
        }
        rotation.animateTo(
            targetValue = rotation.value + 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing)),
        )
    }
    val text = if (refreshing) {
        stringResource(R.string.route_refreshing)
    } else {
        val hhMm = fetchedAtMs?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(fetchedAtFormatter)
        } ?: "--:--"
        stringResource(R.string.route_refresh_updated, hhMm)
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onRefresh)
            .testTag("route/refresh-fab"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = stringResource(R.string.route_cd_refresh),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = if (refreshing) rotation.value else 0f },
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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

/** 选中站方向的到站预报(前 2 班);Ready 才有数据,其余状态按无车处理。 */
private fun arrivalsForDirection(realtime: Realtime<StopArrivals>?, directionId: DirectionId): List<Arrival> {
    val data = (realtime as? Realtime.Ready)?.data ?: return emptyList()
    val route = data.routes.firstOrNull { it.directionId == directionId } ?: data.routes.firstOrNull()
    return route?.arrivals?.take(2).orEmpty()
}
