@file:Suppress("TooManyFunctions") // 三张地图屏 + 预览样本同文件集中表达

package io.allbus.feature.map

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.semantic.ArrivalBadge
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.feature.routedetail.AlertRuleSheet
import io.allbus.feature.routedetail.DetailActionGroup
import io.allbus.feature.routedetail.DetailBarAction
import io.allbus.feature.routedetail.DetailFloatingBar
import io.allbus.feature.routedetail.DetailMoreMenuSheet
import io.allbus.feature.routedetail.RouteDetailBottomBar
import io.allbus.feature.routedetail.RouteDetailMoreItem
import io.allbus.feature.routedetail.ScheduleSheet
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

/** 地图屏底部浮动工具栏为内容让出的高度(44dp 按钮 + 上下 8dp 内边距 + 余量)。 */
private val MapBottomBarClearance = 72.dp
private val mapEtaTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 线路地图屏(设计 166:225「线路详情 / 地图开启」):
 * 全屏 [MapWebView] 打底 + 悬浮顶栏(返回 + 居中线路名) + 底部半屏 sheet(线路摘要 / 下一站块 /
 * 途经站点可滚列表) + 底部纯图标工具栏(时刻表 / 提醒 / 更多 + 换向)。
 * 不走 `AppScaffold`(它会把 WebView 包进 backdrop 来源)。
 */
@Composable
@Suppress("ContentSlotReused", "LongMethod") // 单屏状态/底栏/两个弹层的横向接线集中可读,拆函数反而绕
fun RouteMapScreen(
    viewModel: RouteMapViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    /** 保存上车提醒规则(站点, 线路, 提前分钟, 站点归属);app 侧接线前为 no-op。 */
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit = { _, _, _, _ -> },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val detailValue = (state.detail as? TransitOutcome.Ok)?.value
    val direction = state.direction ?: detailValue?.directions?.firstOrNull()
    var showSchedule by rememberSaveable { mutableStateOf(false) }
    var showAlert by rememberSaveable { mutableStateOf(false) }
    val toastState = rememberMochiToastState()
    val alertSavedText = stringResource(R.string.map_alert_saved)

    Box(modifier = modifier.fillMaxSize()) {
        MapScreenFrame(
            title = detailValue?.route?.name ?: stringResource(R.string.map_route_title),
            onNavigateUp = onNavigateUp,
            topBarTestTag = "route/map-topbar",
        ) {
            when (val detail = state.detail) {
                is TransitOutcome.Err -> ErrorState(
                    message = errorText(detail.error),
                    onRetry = viewModel::reload,
                    modifier = Modifier.padding(16.dp).testTag("route/map-error"),
                )

                is TransitOutcome.Ok -> {
                    val currentDirection = direction ?: detail.value.directions.first()
                    val realtime = (state.realtime as? Realtime.Ready)?.data
                    val scene = remember(currentDirection, state.realtime, state.selectedStopId, state.selectedVehicleId) {
                        buildRouteScene(
                            direction = currentDirection,
                            realtime = realtime,
                            provider = MapTileProvider.OSM,
                            selectedStopId = state.selectedStopId,
                        )
                    }
                    MapWebView(
                        scene = scene,
                        modifier = Modifier.fillMaxSize().testTag("route/map"),
                        onMarkerClick = viewModel::onMarkerClick,
                    )
                    RouteMapSheet(
                        route = detail.value.route,
                        direction = currentDirection,
                        realtime = realtime,
                        selectedStopId = state.selectedStopId,
                        selectedVehicleId = state.selectedVehicleId,
                        onSelectStop = viewModel::selectStop,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    RouteDetailBottomBar(
                        isVerticalView = false,
                        onOpenSchedule = { showSchedule = true },
                        onOpenAlert = { showAlert = true },
                        onToggleView = {},
                        onPinWidget = {},
                        onSwitchDirection = viewModel::switchDirection,
                        extraMoreItems = listOf(
                            RouteDetailMoreItem(
                                label = stringResource(R.string.map_menu_refresh),
                                iconName = "refresh",
                                onClick = viewModel::reload,
                            ),
                        ),
                        windowInsets = WindowInsets.navigationBars,
                        includeDefaultMoreItems = false,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                null -> Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background))
            }
            MochiToastHost(
                state = toastState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp),
            )
        }
    }
    if (showSchedule && detailValue != null && direction != null) {
        ScheduleSheet(
            routeName = detailValue.route.name,
            directions = detailValue.directions,
            initialDirectionId = direction.id,
            onDismiss = { showSchedule = false },
        )
    }
    if (showAlert && detailValue != null && direction != null) {
        val selectedStop = direction.stops.firstOrNull { it.stopId == state.selectedStopId } ?: direction.stops.firstOrNull()
        AlertRuleSheet(
            routeName = detailValue.route.name,
            defaultStopName = selectedStop?.name.orEmpty(),
            stopNames = direction.stops.map { it.name },
            onConfirmRule = { stopName, leadMinutes ->
                val target = direction.stops.firstOrNull { it.name == stopName } ?: selectedStop
                if (target != null) {
                    onSaveAlertRule(target.stopId, detailValue.route.id, leadMinutes, viewModel.resolvedSite)
                    toastState.show(alertSavedText)
                }
            },
            onDismiss = { showAlert = false },
        )
    }
}

/**
 * 站点地图屏(设计 166:287「站点详情 / 地图开启」):
 * 全屏 [MapWebView] 打底 + 悬浮顶栏(返回 + 居中站名) + 底部 sheet(站名 / 去重线路名 / 胶囊到站行)
 * + 右侧纯图标工具栏(换向 / 提醒 / 更多)。
 */
@Composable
fun StationMapScreen(
    viewModel: StationMapViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenRoute: (RouteId) -> Unit = {},
    /** 保存到站提醒规则(站点, 线路, 提前分钟, 站点归属);app 侧接线前为 no-op。 */
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit = { _, _, _, _ -> },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAlert by rememberSaveable { mutableStateOf(false) }
    val toastState = rememberMochiToastState()
    val alertSavedText = stringResource(R.string.map_alert_saved)
    val readyData = (state.arrivals as? Realtime.Ready)?.data
    val alertTarget = readyData?.let {
        visibleStationMapRoutes(it.routes, state.selectedDirectionId).firstOrNull()
    }

    Box(modifier = modifier.fillMaxSize()) {
        MapScreenFrame(
            title = readyData?.stop?.name ?: stringResource(R.string.map_station_title),
            onNavigateUp = onNavigateUp,
            topBarTestTag = "station/map-topbar",
        ) {
            when (val arrivals = state.arrivals) {
                is Realtime.Ready -> {
                    val data = arrivals.data
                    val visibleRoutes = visibleStationMapRoutes(data.routes, state.selectedDirectionId)
                    val scene = remember(data.stop.name, state.scenePosition, state.nearbyPositions) {
                        buildStationScene(
                            stopName = data.stop.name,
                            position = state.scenePosition,
                            nearby = state.nearbyPositions,
                            provider = MapTileProvider.OSM,
                        )
                    }
                    MapWebView(scene = scene, modifier = Modifier.fillMaxSize().testTag("station/map"))
                    StationMapSheet(
                        stopName = data.stop.name,
                        routes = visibleRoutes,
                        onOpenRoute = onOpenRoute,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                    StationMapBottomBar(
                        directionEnabled = stationMapDirectionIds(data.routes).size > 1,
                        alertEnabled = alertTarget != null,
                        onSwitchDirection = viewModel::switchDirection,
                        onOpenAlert = { showAlert = true },
                        onRefresh = viewModel::refresh,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                is Realtime.Error -> ErrorState(
                    message = errorText(arrivals.error),
                    onRetry = viewModel::refresh,
                    modifier = Modifier.padding(16.dp).testTag("station/map-error"),
                )

                else -> Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background))
            }
            MochiToastHost(
                state = toastState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp),
            )
        }
    }
    if (showAlert && readyData != null && alertTarget != null) {
        AlertRuleSheet(
            routeName = alertTarget.route.name,
            defaultStopName = readyData.stop.name,
            stopNames = listOf(readyData.stop.name),
            onConfirmRule = { _, leadMinutes ->
                onSaveAlertRule(readyData.stop.id, alertTarget.route.id, leadMinutes, viewModel.resolvedSite)
                toastState.show(alertSavedText)
            },
            onDismiss = { showAlert = false },
        )
    }
}

/**
 * 独立地图页(设计 166:324「独立地图页」):
 * 全屏 [MapWebView] 打底 + 悬浮顶栏(返回 + 居中「地图」) + 底部站点卡(圆角 24dp,名字/线路/步行导航);
 * 无定位或无站点坐标时显示空态与重试,不画卡。
 */
@Composable
fun NearbyMapScreen(viewModel: NearbyMapViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    MapScreenFrame(
        modifier = modifier,
        title = stringResource(R.string.map_title),
        onNavigateUp = onNavigateUp,
        topBarTestTag = "nearby/map-topbar",
    ) {
        val stops = remember(state.stops) { state.stops.filter { it.position != null } }
        val scene = remember(state.userPosition, stops, state.selectedStopId) {
            buildNearbyScene(
                user = state.userPosition,
                stops = stops.map { hit ->
                    MapStopPoint(
                        stopId = hit.stopId.raw,
                        name = hit.name,
                        position = hit.position!!,
                        distanceMeters = hit.distanceMeters,
                    )
                },
                provider = MapTileProvider.OSM,
            ).withNearbySelection(state.selectedStopId)
        }
        MapWebView(
            scene = scene,
            modifier = Modifier.fillMaxSize().testTag("nearby/map"),
            onMarkerClick = viewModel::onMarkerClick,
        )
        val selectedItem = state.selected
        when {
            state.showEmpty -> NearbyMapEmpty(
                hasLocation = state.userPosition != null,
                onRetry = viewModel::reload,
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            selectedItem != null -> NearbyMapStationCard(
                item = selectedItem,
                onNavigate = {
                    val position = selectedItem.position
                    if (position != null) openExternalNavigation(context, position, selectedItem.name)
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** 附近场景选中高亮补正:`buildNearbyScene` 不记选中态,这里按 `stop:<id>` 补(highlighted)。 */
internal fun MapScene.withNearbySelection(selectedStopId: StopId?): MapScene {
    if (selectedStopId == null) return this
    val wanted = "stop:${selectedStopId.raw}"
    return copy(
        markers = markers.map { marker ->
            if (marker.id == wanted) marker.copy(highlighted = true) else marker
        },
    )
}

/**
 * 地图页公共骨架:全屏 [MapWebView] 打底 + 悬浮顶栏(返回 + 居中标题)+ 内容槽;
 * 整块用实心材质([MochiMaterialsScope] 包 `MochiMaterials()`),WebView 在 backdrop 之外。
 * 不走 `AppScaffold`(其内容经 `mochiBackdropSource` 录玻璃来源,含 WebView 会在 Vulkan
 * 设备崩渲染线程);顶栏自绘保证底色实心不透玻璃。
 */
@Composable
private fun MapScreenFrame(
    title: String,
    onNavigateUp: () -> Unit,
    topBarTestTag: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    MochiMaterialsScope(MochiMaterials()) {
        Box(modifier = modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            content()
            MapTopBar(
                title = title,
                onNavigateUp = onNavigateUp,
                modifier = Modifier.fillMaxWidth().testTag(topBarTestTag),
            )
        }
    }
}

/** 悬浮顶栏:状态栏让位 + 左返回钮 + 居中标题(实心材质下为纯色胶囊/文字)。 */
@Composable
private fun MapTopBar(title: String, onNavigateUp: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MochiBarIconButton(
            onClick = onNavigateUp,
            modifier = Modifier.align(Alignment.CenterStart).testTag("map/back"),
        ) {
            MochiIonicon(name = "arrow-back", contentDescription = stringResource(R.string.map_cd_back))
        }
        Text(
            text = title,
            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 56.dp),
        )
    }
}

/** 线路底部 sheet(设计 166:225):线路摘要 + 下一站块 + 途经站点(可滚)。 */
@Composable
private fun RouteMapSheet(
    route: RouteSummary,
    direction: RouteDirection,
    realtime: RouteRealtime?,
    selectedStopId: StopId?,
    selectedVehicleId: String?,
    onSelectStop: (StopId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val views = remember(direction, realtime) { stopRealtimeViews(direction, realtime) }
    val nextInfo = remember(direction, realtime) { routeMapNextInfo(direction, realtime) }
    val sheetHeight = if (direction.stops.size > 8) 392.dp else 320.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(sheetHeight)
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(MochiTheme.colorScheme.surfaceContainerLowest)
            .testTag("route/map-sheet"),
    ) {
        RouteMapSheetDragHandle()
        Column(
            modifier = Modifier.padding(horizontal = 16.dp).weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RouteBadge(route.name)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = routeDirectionLabel(direction),
                    style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            NextStationBlock(info = nextInfo, selectedStopId = selectedStopId)
            Text(
                text = stringResource(R.string.map_route_stops_title),
                style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("route/map-stops"),
                contentPadding = PaddingValues(bottom = bottomInset + MapBottomBarClearance),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(
                    items = direction.stops,
                    key = { "route/map-stop:${it.stopId.raw}" },
                    contentType = { "route-map-stop" },
                ) { stop ->
                    val view = views.firstOrNull { it.seq == stop.seq } ?: StopRealtimeView(stop.seq, emptyList())
                    RouteMapStopRow(
                        stop = stop,
                        view = view,
                        selected = stop.stopId == selectedStopId,
                        vehicleSelected = selectedVehicleId != null && view.buses.any { it.vehicleId.raw == selectedVehicleId },
                        totalStops = direction.stops.size,
                        nextSeq = nextInfo?.nextSeq,
                        onClick = { onSelectStop(stop.stopId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RouteMapSheetDragHandle() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(5.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(MochiTheme.colorScheme.outlineVariant),
        )
    }
}

/** 线路徽标(蓝色实心胶囊 + 路线名;设计 58×26 胶囊形,文案自适应宽)。 */
@Composable
private fun RouteBadge(routeName: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MochiTheme.colorScheme.primary)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = routeName,
            style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MochiTheme.colorScheme.onPrimary,
            maxLines = 1,
        )
    }
}

/** 下一站块(设计 166:234「Next Station Block」):标题 + 元信息;无车辆数据时只显标题/等待文案。 */
@Composable
private fun NextStationBlock(info: RouteMapNextInfo?, selectedStopId: StopId?) {
    val scheme = MochiTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .padding(12.dp)
            .testTag("route/map-next"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (info != null) {
            Text(
                text = stringResource(R.string.map_route_next_stop, info.nextStopName),
                style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = routeMapNextMeta(info, selectedStopId)
            if (meta != null) {
                Text(
                    text = meta,
                    style = MochiTheme.textStyles.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                text = stringResource(R.string.map_route_no_vehicle),
                style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

/** 途经站点行(设计 166:235 以下):站名 + 右侧状态(已过站/ETA 分钟/到站章);点行选中。 */
@Composable
private fun RouteMapStopRow(
    stop: StopOnRoute,
    view: StopRealtimeView,
    selected: Boolean,
    vehicleSelected: Boolean,
    totalStops: Int,
    nextSeq: Int?,
    onClick: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val suffix = routeMapStopSuffix(stop.seq, view, totalStops, nextSeq)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected || vehicleSelected) scheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(10.dp)
                .fillMaxHeight()
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (selected) scheme.primary else scheme.outlineVariant),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stop.name,
            style = MochiTheme.textStyles.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val nearest = view.buses.firstOrNull()
        if (nearest != null && (nearest.eta != null || nearest.status == VehicleStatus.AT_STOP)) {
            ArrivalBadge(eta = nearest.eta ?: Eta.Unknown, stopsAway = null)
        } else if (suffix != null) {
            Text(
                text = suffixText(suffix),
                style = MochiTheme.textStyles.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun suffixText(suffix: RouteMapStopSuffix): String = when (suffix) {
    RouteMapStopSuffix.Passed -> stringResource(R.string.map_route_stop_passed)
    is RouteMapStopSuffix.Remaining -> pluralStringResource(
        R.plurals.map_route_stops_remaining,
        suffix.count,
        suffix.count,
    )
}

@Composable
private fun routeMapNextMeta(info: RouteMapNextInfo, selectedStopId: StopId?): String? {
    val isSelectedNext = selectedStopId != null && selectedStopId.raw == info.nextStopId.raw
    val etaText = info.eta?.let { eta ->
        when (eta) {
            is Eta.In -> stringResource(R.string.map_route_eta_minutes, eta.minutes)
            Eta.AtStop -> stringResource(R.string.map_route_eta_at_stop)
            else -> null
        }
    }
    val following = info.followingMinutes
    return when {
        etaText != null && following.isNotEmpty() ->
            stringResource(R.string.map_route_next_meta, etaText, following.joinToString(" / ") { "$it" })

        etaText != null -> etaText
        isSelectedNext -> stringResource(R.string.map_route_next_selected)
        else -> null
    }
}

/** 站点底部 sheet(设计 166:287):站名 + 线路名(去重)+ 下一班胶囊行。 */
@Composable
private fun StationMapSheet(
    stopName: String,
    routes: List<RouteArrivals>,
    onOpenRoute: (RouteId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lineNames = remember(routes) { stationMapLineNames(routes) }
    val nextRows = remember(routes) { stationMapNextRows(routes) }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(MochiTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = bottomInset + MapBottomBarClearance)
            .testTag("station/map-sheet"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stopName,
            style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (lineNames.isNotEmpty()) {
            Text(
                text = lineNames.joinToString("、"),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = stringResource(R.string.map_station_next_title),
            style = MochiTheme.textStyles.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        if (nextRows.isEmpty()) {
            Text(
                text = stringResource(R.string.map_station_no_arrivals),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            nextRows.forEach { row ->
                StationMapNextRowItem(row = row, onClick = { onOpenRoute(row.routeId) })
            }
        }
    }
}

/** 站点地图「下一班」行(设计 166:287):浅底胶囊行 + 蓝色实心路号徽章 + 蓝色到站文案。 */
@Composable
private fun StationMapNextRowItem(
    row: StationMapNextRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MochiTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("station/map-next-row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RouteBadge(row.routeName)
        Text(
            text = stationMapNextText(row.arrival),
            style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MochiTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 到站文案:ETA + headsign;缺 ETA 时降级为「开往 X」或「暂无实时」。 */
@Composable
private fun stationMapNextText(arrival: Arrival): String {
    val etaText = when (val eta = arrival.eta) {
        is Eta.In -> stringResource(R.string.map_route_eta_minutes, eta.minutes)
        Eta.AtStop -> stringResource(R.string.map_route_eta_at_stop)
        is Eta.Text -> eta.raw
        is Eta.Scheduled -> mapEtaTimeFormatter.withZone(ZoneId.systemDefault()).format(eta.time)
        Eta.Unknown -> null
    }
    val headsign = arrival.headsign?.takeIf { it.isNotBlank() }
    return when {
        etaText != null && headsign != null ->
            stringResource(R.string.map_station_next_eta_headsign, etaText, headsign)

        etaText != null -> etaText
        headsign != null -> stringResource(R.string.map_station_next_headsign, headsign)
        else -> stringResource(R.string.map_station_next_no_realtime)
    }
}

/** 站点地图纯图标底栏(设计 166:287):右侧胶囊「换向 / 提醒 / 更多」。 */
@Composable
private fun StationMapBottomBar(
    directionEnabled: Boolean,
    alertEnabled: Boolean,
    onSwitchDirection: () -> Unit,
    onOpenAlert: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var moreExpanded by rememberSaveable { mutableStateOf(false) }
    val moreLabel = stringResource(R.string.map_bar_more)
    DetailFloatingBar(
        modifier = modifier.testTag("station/map-bottom-toolbar"),
        windowInsets = WindowInsets.navigationBars,
        horizontalArrangement = Arrangement.End,
    ) {
        DetailActionGroup(
            actions = listOf(
                DetailBarAction(
                    iconName = "swap-horizontal",
                    contentDescription = stringResource(R.string.map_bar_direction),
                    testTag = "station/bar-direction",
                    onClick = onSwitchDirection,
                    enabled = directionEnabled,
                ),
                DetailBarAction(
                    iconName = "notifications",
                    contentDescription = stringResource(R.string.map_bar_alert),
                    testTag = "station/bar-alert",
                    onClick = onOpenAlert,
                    enabled = alertEnabled,
                ),
                DetailBarAction(
                    iconName = "ellipsis-horizontal",
                    contentDescription = moreLabel,
                    testTag = "station/bar-more",
                    onClick = { moreExpanded = true },
                ),
            ),
        )
    }
    if (moreExpanded) {
        DetailMoreMenuSheet(
            title = moreLabel,
            items = listOf(
                RouteDetailMoreItem(
                    label = stringResource(R.string.map_menu_refresh),
                    iconName = "refresh",
                    onClick = onRefresh,
                ),
            ),
            onDismiss = { moreExpanded = false },
        )
    }
}

/** 附近地图空态:无定位 / 无站点坐标时底部占位 + 重试(设计无此态,按工单降级)。 */
@Composable
private fun NearbyMapEmpty(hasLocation: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    MochiListCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomInset + 16.dp)
            .testTag("nearby/map-empty"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(
                    if (hasLocation) R.string.map_nearby_empty_no_stops else R.string.map_nearby_empty_no_location,
                ),
                style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = stringResource(R.string.map_nearby_empty_hint),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            MochiButton(onClick = onRetry, modifier = Modifier.testTag("nearby/map-retry")) {
                Text(stringResource(R.string.map_nearby_retry))
            }
        }
    }
}

/** 附近站点卡(设计 166:327 `Map Station Card`,圆角 24dp):名 + 线路 + 纯文字步行导航按钮。 */
@Composable
private fun NearbyMapStationCard(item: NearbyMapStopItem, onNavigate: () -> Unit, modifier: Modifier = Modifier) {
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    MochiListCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomInset + 16.dp)
            .testTag("nearby/map-card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = item.name,
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.routeNames.isNotEmpty()) {
                Text(
                    text = item.routeNames.joinToString("、"),
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("nearby/map-card-lines"),
                )
            }
            Spacer(Modifier.height(4.dp))
            MochiButton(
                onClick = onNavigate,
                style = MochiButtonStyle.Filled,
                cornerRadius = 22.dp,
                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("nearby/map-navigate"),
            ) {
                Text(
                    text = stringResource(R.string.map_nearby_navigate),
                    color = MochiTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

// region Preview

/** 线路地图整屏(地图开启):地图区为静态占位(WebView 不进 Preview)+ 真实顶栏/底部 sheet/工具栏(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteMapScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        val summary = RouteSummary(
            id = RouteId("B737"),
            name = "B737",
            longName = "科技园总站—世界之窗",
        )
        val direction = remember { previewMapDirection() }
        val realtime = remember(summary.id, direction.id) {
            RouteRealtime(
                routeId = summary.id,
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
            )
        }
        MapScreenFrame(
            title = "B737 路",
            onNavigateUp = {},
            topBarTestTag = "preview/route-map-topbar",
        ) {
            Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.surfaceVariant))
            RouteMapSheet(
                route = summary,
                direction = direction,
                realtime = realtime,
                selectedStopId = StopId("s4"),
                selectedVehicleId = null,
                onSelectStop = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            RouteDetailBottomBar(
                isVerticalView = false,
                onOpenSchedule = {},
                onOpenAlert = {},
                onToggleView = {},
                onPinWidget = {},
                onSwitchDirection = {},
                extraMoreItems = listOf(RouteDetailMoreItem(label = "刷新", iconName = "refresh", onClick = {})),
                windowInsets = WindowInsets.navigationBars,
                includeDefaultMoreItems = false,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** 站点地图整屏(地图开启):地图区占位 + 真实顶栏/底部 sheet/工具栏(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StationMapScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        val routes = remember {
            listOf(
                previewMapStationRoute("B737", "B737", "世界之窗", 3),
                previewMapStationRoute("M245", "M245", "高新园", 6),
                previewMapStationRoute("E19", "E19", "高新园北", 9),
            )
        }
        MapScreenFrame(
            title = "科技园②站",
            onNavigateUp = {},
            topBarTestTag = "preview/station-map-topbar",
        ) {
            Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.surfaceVariant))
            StationMapSheet(
                stopName = "科技园②站",
                routes = routes,
                onOpenRoute = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            StationMapBottomBar(
                directionEnabled = true,
                alertEnabled = true,
                onSwitchDirection = {},
                onOpenAlert = {},
                onRefresh = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** 独立地图页整屏:地图区占位 + 真实顶栏/站点卡(步行导航;浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyMapScreenPreview() {
    AllBusTheme(isDynamicColor = false) {
        MapScreenFrame(
            title = "地图",
            onNavigateUp = {},
            topBarTestTag = "preview/nearby-map-topbar",
        ) {
            Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.surfaceVariant))
            NearbyMapStationCard(
                item = NearbyMapStopItem(
                    stopId = StopId("s1"),
                    name = "科技园②站",
                    position = GeoPoint(22.54, 113.95),
                    distanceMeters = 350.0,
                    routeNames = listOf("B737", "M245", "E19"),
                ),
                onNavigate = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

private fun previewMapDirection(): RouteDirection = RouteDirection(
    id = DirectionId("d1"),
    name = "去程",
    headsign = "世界之窗",
    stops = listOf(
        StopOnRoute(StopId("s1"), "科技园总站", 0),
        StopOnRoute(StopId("s2"), "高新园地铁站", 1),
        StopOnRoute(StopId("s3"), "深大地铁站", 2),
        StopOnRoute(StopId("s4"), "科苑北站", 3),
        StopOnRoute(StopId("s5"), "高新南环路", 4),
    ),
)

private fun previewMapStationRoute(
    routeId: String,
    name: String,
    headsign: String,
    minutes: Int,
): RouteArrivals = RouteArrivals(
    route = RouteSummary(RouteId(routeId), name),
    directionId = DirectionId("d-$routeId"),
    arrivals = listOf(Arrival(eta = Eta.In(minutes), stopsAway = 2, headsign = headsign)),
)

// endregion
