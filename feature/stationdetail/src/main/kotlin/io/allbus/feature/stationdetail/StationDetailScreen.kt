package io.allbus.feature.stationdetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.semantic.ArrivalDetailChips
import io.allbus.core.designsystem.semantic.EmptyState
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.designsystem.semantic.RouteArrivalRow
import io.allbus.core.designsystem.semantic.RouteBadge
import io.allbus.core.designsystem.semantic.RouteCard
import io.allbus.core.designsystem.semantic.ScopedNoticeBanner
import io.allbus.core.designsystem.semantic.rememberShownMochiSheetState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Notice
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import io.allbus.core.model.dataOrNull
import io.allbus.feature.alert.AlertConfigBottomDialogContent
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.MochiToolbarScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 站点详情(v3 设计稿「站点详情 / 地图关闭」):
 * 顶栏(返回 + 居中站名 + 收藏) + 站点摘要卡 + 「下一班」紧凑线路卡列表 + 站内区块;
 * 底部浮动操作栏(换向 / 提醒 / 更多)与提醒配置弹层。
 * 下拉刷新与滚动边缘由 Mochi 紧凑标题骨架承担;站点层级/公告是增强数据,失败不影响主列表。
 */
@Composable
fun StationDetailScreen(
    viewModel: StationDetailViewModel,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onNavigateRoute: (RouteId) -> Unit = {},
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit = { _, _, _, _ -> },
    mapEnabled: Boolean = false,
    onNavigateToMap: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stop = state.arrivals.dataOrNull?.stop
    val routes = state.arrivals.dataOrNull?.routes.orEmpty()
    val directions = stationDirectionIds(routes, viewModel.routeIdRef)
    val alertTarget = stationAlertTarget(routes, viewModel.routeIdRef, state.selectedDirectionId)
    val toastState = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    val pinnedLabel = stringResource(R.string.station_pinned)
    val noWidgetLabel = stringResource(R.string.station_no_widget)
    val alertSavedLabel = stringResource(R.string.station_alert_saved)
    var showAlert by rememberSaveable { mutableStateOf(false) }

    MochiToolbarScaffold(
        modifier = modifier,
        toolbar = {
            if (stop != null) {
                StationDetailBottomBar(
                    onSwitchDirection = viewModel::switchDirection,
                    onOpenAlert = { showAlert = true },
                    onPinWidget = {
                        scope.launch {
                            val pinned = onPinToWidget(stop, viewModel.routeId)
                            toastState.show(if (pinned) pinnedLabel else noWidgetLabel)
                        }
                    },
                    state = StationActionBarState(
                        directionEnabled = directions.size > 1,
                        alertEnabled = alertTarget != null,
                        pinEnabled = true,
                        extraMoreItems = stationMapMoreItems(
                            mapEnabled = mapEnabled,
                            label = stringResource(R.string.station_menu_map),
                            onClick = onNavigateToMap,
                        ),
                    ),
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            MochiToastHost(
                state = toastState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp),
            )
        },
    ) {
        MochiCompactTitleScaffold(
            title = stop?.name ?: stringResource(R.string.station_title),
            navigationIcon = { MochiBackButton(onClick = onNavigateUp) },
            actions = {
                MochiBarIconButton(onClick = viewModel::toggleFavorite) {
                    MochiIonicon(
                        name = "heart",
                        style = if (state.favorite) MochiIconStyle.Filled else MochiIconStyle.Outline,
                        contentDescription = stringResource(
                            if (state.favorite) R.string.station_unfavorite else R.string.station_favorite,
                        ),
                    )
                }
            },
            contentSpacing = 12.dp,
            onRefresh = { viewModel.refresh() },
        ) {
            RealtimeStateView(
                state = state.arrivals,
                onRetry = { scope.launch { viewModel.refresh() } },
                modifier = Modifier.fillMaxWidth(),
                readyContent = { data, _ ->
                    StationSchedule(
                        data = data,
                        sections = stationSections(state.station),
                        notices = state.scopedNotices,
                        showArrivalDetails = Capability.ARRIVAL_DETAILS in state.caps,
                        selectedDirectionId = state.selectedDirectionId,
                        onNavigateRoute = onNavigateRoute,
                    )
                },
            )
            // 底部浮动工具栏浮在正文上，末尾留一段滚动余量，最后一张卡也能完全露出。
            Spacer(Modifier.height(72.dp))
        }
    }

    if (showAlert && stop != null && alertTarget != null) {
        StationAlertSheet(
            target = alertTarget,
            stopName = stop.name,
            onSave = { leadMinutes ->
                onSaveAlertRule(stop.id, alertTarget.routeId, leadMinutes, viewModel.resolvedSite)
                toastState.show(alertSavedLabel)
            },
            onDismiss = { showAlert = false },
        )
    }
}

@Composable
private fun StationSchedule(
    data: StopArrivals,
    sections: StationSectionModel,
    notices: List<Notice>,
    showArrivalDetails: Boolean,
    selectedDirectionId: DirectionId?,
    onNavigateRoute: (RouteId) -> Unit,
) {
    val visibleRoutes = visibleRouteArrivals(data.routes, selectedDirectionId)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StationSummaryCard(
            stop = data.stop,
            routeCount = data.routes.distinctRouteCount(),
            routeNames = stationSummaryRouteNames(data.routes),
        )
        if (notices.isNotEmpty()) {
            ScopedNoticeBanner(
                notices = notices,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            text = stringResource(R.string.station_next_departures),
            style = MochiTheme.textStyles.navTitle,
            modifier = Modifier.padding(top = 16.dp),
        )
        if (visibleRoutes.isEmpty()) {
            EmptyState(text = stringResource(R.string.station_no_schedule))
        } else {
            visibleRoutes.forEach { route ->
                StationRouteCard(
                    routeArrivals = route,
                    showArrivalDetails = showArrivalDetails,
                    onClick = { onNavigateRoute(route.route.id) },
                )
            }
        }
        if (!sections.isEmpty) {
            StationSectionsBlock(sections)
        }
    }
}

private fun List<RouteArrivals>.distinctRouteCount(): Int =
    map { it.route.id }.distinct().size

/** 站点摘要卡(设计稿「Station Summary Card」):站名 20 半粗 + 右侧线路数 + 线路徽章行 + 小字元信息。 */
@Composable
private fun StationSummaryCard(
    stop: StopSummary,
    routeCount: Int,
    routeNames: List<String>,
    modifier: Modifier = Modifier,
) {
    val shape = MochiRoundedRectangle(20.dp)
    val meta = stop.description?.takeIf { it.isNotBlank() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MochiDefaults.groupedContainer())
            .padding(16.dp)
            .testTag("station/summary"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stop.name,
                style = MochiTheme.textStyles.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.station_line_count, routeCount),
                style = MochiTheme.textStyles.navTitle,
                maxLines = 1,
            )
        }
        if (routeNames.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("station/summary-routes"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                routeNames.forEach { name -> RouteBadge(name) }
            }
        }
        if (meta != null) {
            Text(
                text = meta,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 「下一班」线路卡:复用设计系统 [RouteCard],一张卡展示一条线路的最近一班与区间。 */
@Composable
private fun StationRouteCard(
    routeArrivals: RouteArrivals,
    showArrivalDetails: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nearest = routeArrivals.arrivals.firstOrNull()
    RouteCard(
        routeName = routeArrivals.route.name,
        headsign = nearest?.headsign,
        range = routeArrivals.route.longName,
        onClick = onClick,
        modifier = modifier.testTag("arrival/card"),
        footer = if (showArrivalDetails && nearest != null) {
            { ArrivalDetailChips(nearest) }
        } else {
            null
        },
    ) {
        RouteArrivalRow(eta = nearest?.eta, stopsAway = nearest?.stopsAway)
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

/** 站点到站提醒弹层壳:MochiSheet + 站点/提前量配置内容,确认后落库并收起。 */
@Composable
private fun StationAlertSheet(
    target: StationAlertTarget,
    stopName: String,
    onSave: suspend (leadMinutes: Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberShownMochiSheetState()
    MochiSheet(state = sheetState, onDismiss = onDismiss, modifier = modifier) {
        MochiSheetContent {
            AlertConfigBottomDialogContent(
                routeName = target.routeName,
                stopName = stopName,
                stops = listOf(stopName),
                onConfirm = { _, leadMinutes ->
                    scope.launch {
                        onSave(leadMinutes)
                        onDismiss()
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}

// region Preview

/** 站点详情整屏(地图关闭):顶栏 + 摘要卡 + 下一班线路卡 + 底部换向/提醒/更多(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StationDetailPreview() {
    AllBusTheme(isDynamicColor = false) {
        val data = remember { previewStopArrivals() }
        MochiToolbarScaffold(
            modifier = Modifier.fillMaxSize(),
            toolbar = {
                StationDetailBottomBar(
                    onSwitchDirection = {},
                    onOpenAlert = {},
                    onPinWidget = {},
                    state = StationActionBarState(
                        directionEnabled = true,
                        alertEnabled = true,
                        pinEnabled = true,
                    ),
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            },
        ) {
            MochiCompactTitleScaffold(
                title = data.stop.name,
                navigationIcon = { MochiBackButton(onClick = {}) },
                actions = {
                    MochiBarIconButton(onClick = {}) {
                        MochiIonicon(
                            name = "heart",
                            style = MochiIconStyle.Filled,
                            contentDescription = stringResource(R.string.station_unfavorite),
                        )
                    }
                },
                contentSpacing = 12.dp,
            ) {
                StationSchedule(
                    data = data,
                    sections = stationSections(null),
                    notices = emptyList(),
                    showArrivalDetails = true,
                    selectedDirectionId = null,
                    onNavigateRoute = {},
                )
                Spacer(Modifier.height(72.dp))
            }
        }
    }
}

private fun previewStopArrivals(): StopArrivals = StopArrivals(
    stop = StopSummary(
        id = StopId("s1"),
        name = "科技园②站",
        routeIds = listOf(RouteId("B737"), RouteId("M245"), RouteId("E19")),
        description = "南山区科苑路",
        stopCode = "1001",
        platformCode = "A",
        wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
    ),
    routes = listOf(
        previewRouteArrivals("B737", "B737", "科技园总站—世界之窗", "世界之窗", 3, 2),
        previewRouteArrivals("M245", "M245", "高新园—深大地铁站", "深大地铁站", 6, 4),
        previewRouteArrivals("E19", "E19", "科技园总站—高新园北", "高新园北", 9, 6),
    ),
)

private fun previewRouteArrivals(
    routeId: String,
    name: String,
    longName: String,
    headsign: String,
    minutes: Int,
    stopsAway: Int,
): RouteArrivals = RouteArrivals(
    route = RouteSummary(id = RouteId(routeId), name = name, longName = longName),
    directionId = DirectionId("d-$routeId"),
    arrivals = listOf(
        Arrival(
            eta = Eta.In(minutes),
            stopsAway = stopsAway,
            headsign = headsign,
        ),
    ),
)

// endregion
