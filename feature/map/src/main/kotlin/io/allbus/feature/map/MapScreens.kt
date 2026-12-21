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
import androidx.compose.runtime.remember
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
import io.allbus.core.designsystem.semantic.ArrivalBadge
import io.allbus.core.designsystem.semantic.ArrivalCard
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
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.distanceMetersTo
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

/**
 * 线路地图屏(设计 166:225「线路详情 / 地图开启」):
 * 全屏 [MapWebView] 打底 + 悬浮返回 + 底部半屏 sheet(线路摘要 / 下一站块 /
 * 途经站点可滚列表)。不走 `AppScaffold`(它会把 WebView 包进 backdrop 来源)。
 */
@Composable
@Suppress("ContentSlotReused")
fun RouteMapScreen(viewModel: RouteMapViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MapScreenFrame(
        modifier = modifier,
        onNavigateUp = onNavigateUp,
        topBarTestTag = "route/map-topbar",
    ) {
        when (val detail = state.detail) {
            is io.allbus.core.model.TransitOutcome.Err -> ErrorState(
                message = errorText(detail.error),
                onRetry = viewModel::reload,
                modifier = Modifier.padding(16.dp).testTag("route/map-error"),
            )

            is io.allbus.core.model.TransitOutcome.Ok -> {
                val direction = state.direction ?: detail.value.directions.first()
                val realtime = (state.realtime as? io.allbus.core.model.Realtime.Ready)?.data
                val scene = remember(direction, state.realtime, state.selectedStopId, state.selectedVehicleId) {
                    buildRouteScene(
                        direction = direction,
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
                    direction = direction,
                    realtime = realtime,
                    selectedStopId = state.selectedStopId,
                    selectedVehicleId = state.selectedVehicleId,
                    onSelectStop = viewModel::selectStop,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            null -> Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background))
        }
    }
}

/**
 * 站点地图屏(设计 166:287「站点详情 / 地图开启」):
 * 全屏 [MapWebView] 打底 + 悬浮返回 + 底部 sheet(站名 / 去重线路名 / 精简到站行)。
 */
@Composable
fun StationMapScreen(
    viewModel: StationMapViewModel,
    onNavigateUp: () -> Unit,
    onOpenRoute: (RouteId) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MapScreenFrame(
        modifier = modifier,
        onNavigateUp = onNavigateUp,
        topBarTestTag = "station/map-topbar",
    ) {
        when (val arrivals = state.arrivals) {
            is io.allbus.core.model.Realtime.Ready -> {
                val scene = remember(state.scenePosition, state.nearbyPositions) {
                    buildStationScene(
                        stopName = arrivals.data.stop.name,
                        position = state.scenePosition,
                        nearby = state.nearbyPositions,
                        provider = MapTileProvider.OSM,
                    )
                }
                MapWebView(scene = scene, modifier = Modifier.fillMaxSize().testTag("station/map"))
                StationMapSheet(
                    stopName = arrivals.data.stop.name,
                    routes = arrivals.data.routes,
                    onOpenRoute = onOpenRoute,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            is io.allbus.core.model.Realtime.Error -> ErrorState(
                message = errorText(arrivals.error),
                onRetry = viewModel::refresh,
                modifier = Modifier.padding(16.dp).testTag("station/map-error"),
            )

            else -> Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background))
        }
    }
}

/**
 * 独立地图页(设计 166:324「独立地图页」):
 * 全屏 [MapWebView] 打底 + 悬浮返回 + 底部站点卡(圆角 24dp,名字/线路/导航按钮);
 * 无定位或无站点坐标时显示空态与重试,不画卡。
 */
@Composable
fun NearbyMapScreen(viewModel: NearbyMapViewModel, onNavigateUp: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    MapScreenFrame(
        modifier = modifier,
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
 * 地图页公共骨架:全屏 [MapWebView] 打底 + 悬浮顶栏(返回)+ 内容槽;
 * 整块用实心材质([MochiMaterialsScope] 包 `MochiMaterials()`),WebView 在 backdrop 之外。
 * 不走 `AppScaffold`(其内容经 `mochiBackdropSource` 录玻璃来源,含 WebView 会在 Vulkan
 * 设备崩渲染线程);顶栏自绘保证底色实心不透玻璃。
 */
@Composable
private fun MapScreenFrame(
    onNavigateUp: () -> Unit,
    topBarTestTag: String,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    MochiMaterialsScope(MochiMaterials()) {
        Box(modifier = modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            content()
            MapTopBar(onNavigateUp = onNavigateUp, modifier = Modifier.fillMaxWidth().testTag(topBarTestTag))
        }
    }
}

/** 悬浮顶栏:状态栏让位 + 返回钮(实心材质下为纯色胶囊)。 */
@Composable
private fun MapTopBar(onNavigateUp: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MochiBarIconButton(onClick = onNavigateUp, modifier = Modifier.testTag("map/back")) {
            MochiIonicon(name = "arrow-back", contentDescription = stringResource(R.string.map_cd_back))
        }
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
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = bottomInset + 16.dp),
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

/** 线路徽标:主色胶囊 + 路线名(复用设计 58×26 胶囊形,文案自适应宽)。 */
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
            ArrivalBadge(eta = nearest.eta ?: io.allbus.core.model.Eta.Unknown, stopsAway = null)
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
            is io.allbus.core.model.Eta.In -> stringResource(R.string.map_route_eta_minutes, eta.minutes)
            io.allbus.core.model.Eta.AtStop -> stringResource(R.string.map_route_eta_at_stop)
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

/** 站点底部 sheet(设计 166:287):站名 + 线路名(去重)+ 下一班精简到站行。 */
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
            .padding(top = 12.dp, bottom = bottomInset + 16.dp)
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
                ArrivalCard(
                    arrival = row.arrival,
                    routeLabel = row.routeName,
                    showDetails = false,
                    onClick = { onOpenRoute(row.routeId) },
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(MochiTheme.colorScheme.surfaceContainer),
                )
            }
        }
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

/** 附近站点卡(设计 166:327 `Map Station Card`,圆角 24dp):名 + 线路 + 步行导航按钮。 */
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
            item.distanceMeters?.let { distance ->
                Text(
                    text = stringResource(R.string.map_nearby_distance, formatDistance(distance)),
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            MochiButton(
                onClick = onNavigate,
                style = MochiButtonStyle.Filled,
                cornerRadius = 22.dp,
                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("nearby/map-navigate"),
            ) {
                MochiIonicon(name = "navigate", contentDescription = null, tint = MochiTheme.colorScheme.onPrimary)
                Text(
                    text = stringResource(R.string.map_nearby_navigate),
                    color = MochiTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

// region Preview

/** 线路地图整屏(地图开启):地图区为静态占位(WebView 不进 Preview)+ 真实顶栏/底部 sheet(浅/深)。 */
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
        MapScreenFrame(onNavigateUp = {}, topBarTestTag = "preview/route-map-topbar") {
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
        }
    }
}

/** 站点地图整屏(地图开启):地图区占位 + 真实顶栏/底部 sheet(浅/深)。 */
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
        MapScreenFrame(onNavigateUp = {}, topBarTestTag = "preview/station-map-topbar") {
            Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.surfaceVariant))
            StationMapSheet(
                stopName = "科技园②站",
                routes = routes,
                onOpenRoute = {},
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
        MapScreenFrame(onNavigateUp = {}, topBarTestTag = "preview/nearby-map-topbar") {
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
