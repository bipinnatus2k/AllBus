package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.data.SiteId
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 附近面板卡片间距(§五.2 间距刻度)。 */
private val nearbyCardSpacing = 12.dp

/**
 * 首页「附近」面板(工单 07,替换 06 占位内部实现;入口签名不变):
 * 大标题「附近」+ 半径副标题(Q-c:按实际过滤半径格式化,不做档位 UI),区块
 * 「附近站点」+「详情」文本按钮(H1:进 [AppRoute.NearbyDetail]),站点卡 ×N
 * (设计稿 3 张,实际按附近查询结果)。
 *
 * 预览层**不显示**底部「附近线路」整行卡(H4);整卡点击经 [onNavigateNearbyStop]
 * 带来源 site 跳站点详情。权限关闭渲染 States「定位服务已关闭」+ 跳系统设置;
 * 无站点已定位渲染「附近暂无线路」;扇出全失败渲染网络/错误态,重试 = 重新定位查询。
 * 数据沿用 [HomeViewModel] 现有附近查询(定位 → 扇出 → stopRow),不新建后端能力。
 */
@Composable
internal fun NearbyPanel(
    state: HomeUiState,
    locationGranted: Boolean,
    onOpenSettings: () -> Unit,
    onOpenNearbyDetail: () -> Unit,
    onNavigateNearbyStop: (SiteId, String) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    modifier: Modifier = Modifier,
    segmented: @Composable () -> Unit = {},
    onRetryNearby: () -> Unit = {},
) {
    val content = nearbyPanelContent(
        locationGranted = locationGranted,
        mode = state.nearbyMode,
        nearbyErrorKind = state.nearbyErrorKind,
        nearbyCount = state.nearby.size,
    )
    if (content == NearbyPanelContent.PERMISSION_DENIED) {
        Column(
            modifier = modifier.fillMaxSize().padding(start = 16.dp, top = 8.dp, end = 16.dp),
        ) {
            NearbyPanelTitle(locationLabel = state.locationLabel)
            segmented()
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                NearbyPermissionDenied(
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        return
    }
    NearbyContent(
        state = state,
        content = content,
        onOpenNearbyDetail = onOpenNearbyDetail,
        onNavigateNearbyStop = onNavigateNearbyStop,
        onNavigateStop = onNavigateStop,
        onRetryNearby = onRetryNearby,
        segmented = segmented,
        modifier = modifier,
    )
}

/** 定位权限关闭降级态(设计 States「定位服务已关闭」)。 */
@Composable
internal fun NearbyPermissionDenied(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.testTag("home/location-denied"),
        contentAlignment = Alignment.Center,
    ) {
        MochiEmptyState(
            title = stringResource(R.string.home_location_denied_title),
            message = stringResource(R.string.home_location_denied_message),
            icon = {
                MochiIonicon(
                    name = "location",
                    modifier = Modifier.padding(8.dp),
                )
            },
            action = {
                MochiButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("home/location-settings"),
                ) {
                    Text(stringResource(R.string.home_location_denied_action))
                }
            },
        )
    }
}

/** 附近空态(设计 States「空线路列表」):定位未就绪同样落此态,按钮重新触发定位/查询。 */
@Composable
internal fun NearbyEmptyState(
    onExpandRange: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiEmptyState(
        title = stringResource(R.string.home_nearby_empty_title),
        message = stringResource(R.string.home_nearby_empty_message),
        icon = {
            MochiIonicon(
                name = "bus",
                modifier = Modifier.padding(8.dp),
            )
        },
        action = {
            MochiButton(
                onClick = onExpandRange,
                modifier = Modifier.testTag("home/nearby-empty-action"),
            ) {
                Text(stringResource(R.string.home_nearby_empty_action))
            }
        },
        modifier = modifier,
    )
}

/** 附近错误态(设计「网络连接异常」;非网络失败同文案骨架,标题按类别切换)。 */
@Composable
internal fun NearbyErrorState(
    errorKind: NearbyErrorKind?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isNetwork = errorKind == NearbyErrorKind.NETWORK
    MochiEmptyState(
        title = stringResource(
            if (isNetwork) R.string.home_nearby_network_error_title else R.string.home_detail_load_error,
        ),
        message = stringResource(
            if (isNetwork) R.string.home_nearby_network_error_message else R.string.home_nearby_network_error_title,
        ),
        icon = {
            MochiIonicon(
                name = "cloud-offline",
                modifier = Modifier.padding(8.dp),
            )
        },
        action = {
            MochiButton(
                onClick = onRetry,
                modifier = Modifier.testTag("home/nearby-error-retry"),
            ) {
                Text(stringResource(R.string.home_nearby_network_error_action))
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun NearbyContent(
    state: HomeUiState,
    content: NearbyPanelContent,
    onOpenNearbyDetail: () -> Unit,
    onNavigateNearbyStop: (SiteId, String) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onRetryNearby: () -> Unit,
    segmented: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stops = state.nearby.take(HOME_PREVIEW_LIMIT)
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("home/panel-nearby"),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = MochiTabScaffoldDefaults.contentBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(nearbyCardSpacing),
    ) {
        item(key = "nearby/title") {
            NearbyPanelTitle(locationLabel = state.locationLabel)
        }
        item(key = "nearby/segment") {
            segmented()
        }
        item(key = "nearby/section") {
            HomeSectionHeader(
                title = stringResource(R.string.home_nearby_stops_title),
                actionText = stringResource(R.string.home_followed_lines_detail),
                onAction = onOpenNearbyDetail,
                actionTestTag = "home/nearby-detail",
            )
        }
        when {
            state.nearbyLoading && stops.isEmpty() -> item(key = "nearby/loading") {
                NearbyPreviewSkeleton()
            }

            content == NearbyPanelContent.ERROR -> item(key = "nearby/error") {
                NearbyErrorState(
                    errorKind = state.nearbyErrorKind,
                    onRetry = onRetryNearby,
                    modifier = Modifier.testTag("home/nearby-error"),
                )
            }

            content == NearbyPanelContent.EMPTY -> item(key = "nearby/empty") {
                NearbyEmptyState(
                    onExpandRange = onRetryNearby,
                    modifier = Modifier.testTag("home/nearby-empty"),
                )
            }

            else -> items(
                items = stops,
                key = { stop -> "${stop.site ?: "primary"}|${stop.stopId.raw}" },
            ) { stop ->
                NearbyPreviewStopCard(
                    stop = stop,
                    onOpenStop = {
                        // 带 site:扇出结果可能来自任意后端/城市,不能落到主站点
                        val site = stop.site
                        if (site != null) {
                            onNavigateNearbyStop(site, stop.stopId.raw)
                        } else {
                            onNavigateStop(stop.stopId.raw, null)
                        }
                    },
                    modifier = Modifier.testTag("home/nearby-card"),
                )
            }
        }
    }
}

/** 附近面板标题区:大标题「附近」+ 半径副标题(按实际过滤半径 [NEARBY_RADIUS_METERS] 格式化,Q-c)。 */
@Composable
internal fun NearbyPanelTitle(
    locationLabel: String?,
    modifier: Modifier = Modifier,
    radiusMeters: Double = NEARBY_RADIUS_METERS,
) {
    val subtitle = nearbySubtitleText(locationLabel = locationLabel, radiusMeters = radiusMeters)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.home_nearby_panel_title),
            style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.testTag("home/nearby-title"),
        )
        Text(
            text = subtitle,
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("home/nearby-subtitle"),
        )
    }
}

@Composable
private fun nearbySubtitleText(locationLabel: String?, radiusMeters: Double): String {
    val place = locationLabel?.takeIf { it.isNotBlank() }
    return when (val radius = nearbyRadiusLabel(radiusMeters)) {
        is NearbyRadiusLabel.Kilometers -> if (place != null) {
            stringResource(R.string.home_nearby_subtitle_current_km, place, radius.text)
        } else {
            stringResource(R.string.home_nearby_subtitle_area_km, radius.text)
        }

        is NearbyRadiusLabel.Meters -> if (place != null) {
            stringResource(R.string.home_nearby_subtitle_current_m, place, radius.meters)
        } else {
            stringResource(R.string.home_nearby_subtitle_area_m, radius.meters)
        }
    }
}

/** 首载骨架:扇出待回时占位,避免把加载中误渲染为空态。 */
@Composable
private fun NearbyPreviewSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) { RouteListItemPlaceholder() }
    }
}

/**
 * 附近预览站点卡(H4 + 设计稿「首页/附近」站点卡):
 * 站名行(站名 + `| xxx 米` 小字距离) + 右侧「x 分钟后」(首行) + 路号 chip 行
 * (与附近线路卡同款样式);整卡可点进站点详情。加载中显示骨架;无到站显示「暂无实时」。
 * 预览层只到站点卡为止,不渲染附近线路整行卡(详情页才显示)。
 */
@Composable
internal fun NearbyPreviewStopCard(
    stop: NearbyStop,
    onOpenStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nextMinutes = nearbyNextMinutes(stop.routes)
    val nextText = nextMinutes?.let { stringResource(R.string.home_nearby_arrival_in_minutes, it) }
    val shape = remember { MochiRoundedRectangle(20.dp) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MochiDefaults.groupedContainer())
            .clickable(onClick = onOpenStop)
            .padding(16.dp)
            .testTag("home/nearby-card-open-${stop.stopId.raw}"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stop.name,
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            stop.distanceMeters?.let { distance ->
                Text(
                    text = stringResource(R.string.home_nearby_distance_suffix, formatDistance(distance)),
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (nextText != null) {
                Text(
                    text = nextText,
                    style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = MochiTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.testTag("home/nearby-next"),
                )
            }
        }
        when {
            stop.loading -> RouteListItemPlaceholder()
            stop.routes.isEmpty() -> Text(
                text = noRealtimeText(),
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )

            else -> NearbyRouteChips(routeNames = nearbyRouteNames(stop.routes))
        }
    }
}

/**
 * 路号 chip 行(设计稿 chips:`B737、M245、E19`):胶囊底 + 半粗路号,与
 * [RouteBadge](附近线路卡卡头徽标)同款;纯展示,点击整卡统一进站点详情。
 */
@Composable
internal fun NearbyRouteChips(routeNames: List<String>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.testTag("home/nearby-chips"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        routeNames.forEach { name ->
            Box(
                modifier = Modifier
                    .background(MochiTheme.colorScheme.primary.copy(alpha = 0.14f), MochiRoundedRectangle(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = name,
                    style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MochiTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyPermissionDeniedPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            NearbyPermissionDenied(onOpenSettings = {})
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            NearbyEmptyState(onExpandRange = {})
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyErrorPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            NearbyErrorState(errorKind = NearbyErrorKind.NETWORK, onRetry = {})
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyPanelPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            NearbyPanel(
                state = HomeUiState(
                    nearbyMode = NearbyMode.LOCATION,
                    locationLabel = "南山区科技园",
                    nearby = previewNearbyStops(),
                ),
                locationGranted = true,
                onOpenSettings = {},
                onOpenNearbyDetail = {},
                onNavigateNearbyStop = { _, _ -> },
                onNavigateStop = { _, _ -> },
                segmented = { HomeTabSwitch(selected = HomeTab.NEARBY, onValueChange = {}) },
            )
        }
    }
}

internal fun previewNearbyStops(): List<NearbyStop> = listOf(
    NearbyStop(
        stopId = StopId("s1"),
        name = "科技园②站",
        distanceMeters = 350.0,
        routeCount = 3,
        loading = false,
        routes = listOf(
            StopArrivalRow(
                routeId = RouteId("B737"),
                routeName = "B737",
                arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
            ),
            StopArrivalRow(
                routeId = RouteId("M245"),
                routeName = "M245",
                arrivals = listOf(Arrival(eta = Eta.In(6), stopsAway = 3)),
            ),
            StopArrivalRow(
                routeId = RouteId("E19"),
                routeName = "E19",
                arrivals = listOf(Arrival(eta = Eta.In(9), stopsAway = 4)),
            ),
        ),
        site = SiteId.of("io.allbus.demo", "034"),
    ),
    NearbyStop(
        stopId = StopId("s2"),
        name = "高新园地铁站",
        distanceMeters = 640.0,
        routeCount = 1,
        loading = false,
        routes = listOf(
            StopArrivalRow(
                routeId = RouteId("328"),
                routeName = "328路",
                arrivals = listOf(Arrival(eta = Eta.In(6), stopsAway = 2)),
            ),
        ),
        site = SiteId.of("io.allbus.demo", "034"),
    ),
    NearbyStop(
        stopId = StopId("s3"),
        name = "科苑北站",
        distanceMeters = 920.0,
        routeCount = 1,
        loading = false,
        routes = listOf(
            StopArrivalRow(
                routeId = RouteId("M245"),
                routeName = "M245",
                arrivals = listOf(Arrival(eta = Eta.In(9), stopsAway = 3)),
            ),
        ),
        site = SiteId.of("io.allbus.demo", "034"),
    ),
)

// endregion
