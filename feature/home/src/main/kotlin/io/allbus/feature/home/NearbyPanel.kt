package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import ui.feice.mochi.theme.MochiTheme

/** 附近面板卡片间距(§五.2 间距刻度)。 */
private val nearbyCardSpacing = 12.dp

/**
 * 首页「附近」面板入口(工单 06 占位;工单 07 在此基础上实现设计稿的
 * 「附近站点 + 附近线路」与附近详情页):
 *
 * 参数:
 * - [state]: 与出行面板共用的 [HomeUiState](附近站点/模式/定位文案);
 * - [locationGranted]: 定位权限是否已授予(权限关闭时渲染设计 States「定位服务已关闭」);
 * - [onOpenSettings]: 权限关闭态「去设置」动作(打开应用系统设置页);
 * - [onOpenNearbyDetail]: 区块「附近站点」右侧文本按钮「详情」(H1:设计稿「地图」统一改为「详情」),
 *   跳 `AppRoute.NearbyDetail`;
 * - [onNavigateNearbyStop]: 带来源站点的附近站点跳转(多后端 site 透传);
 * - [onNavigateStop]: 无 site 旧行的站点跳转兜底。
 *
 * 本工单保留现有附近读取/卡片内容作为可编译占位;07 接手时替换本函数内部即可,
 * 数据与 ViewModel 逻辑(范围筛选、2km 过滤、TTL 缓存)保持不变。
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
) {
    if (!locationGranted) {
        NearbyPermissionDenied(
            onOpenSettings = onOpenSettings,
            modifier = modifier.fillMaxSize(),
        )
        return
    }
    NearbyContent(
        state = state,
        onOpenNearbyDetail = onOpenNearbyDetail,
        onNavigateNearbyStop = onNavigateNearbyStop,
        onNavigateStop = onNavigateStop,
        modifier = modifier,
    )
}

/** 定位权限关闭降级态(设计 States「定位服务已关闭」;工单 07 细化附近面板时沿用)。 */
@Composable
internal fun NearbyPermissionDenied(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.testTag("home/location-denied"),
        contentAlignment = androidx.compose.ui.Alignment.Center,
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

@Composable
private fun NearbyContent(
    state: HomeUiState,
    onOpenNearbyDetail: () -> Unit,
    onNavigateNearbyStop: (SiteId, String) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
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
            Text(
                text = stringResource(R.string.home_nearby_panel_title),
                style = MochiTheme.textStyles.headlineMedium.copy(fontWeight = FontWeight.Bold),
            )
        }
        item(key = "nearby/section") {
            HomeSectionHeader(
                title = stringResource(HomePanel.NEARBY.titleRes),
                actionText = stringResource(R.string.home_followed_lines_detail),
                onAction = onOpenNearbyDetail,
                actionTestTag = "home/nearby-detail",
            )
        }
        if (state.nearbyMode == NearbyMode.FALLBACK) {
            item(key = "nearby/fallback") {
                Text(
                    text = stringResource(R.string.home_nearby_fallback_hint),
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (stops.isEmpty()) {
            item(key = "nearby/empty") {
                MochiEmptyState(title = stringResource(HomePanel.NEARBY.emptyRes))
            }
        } else {
            items(
                items = stops,
                key = { stop -> "${stop.site ?: "primary"}|${stop.stopId.raw}" },
            ) { stop ->
                NearbyStopCard(
                    stopName = stop.name,
                    meta = stopMeta(stop.distanceMeters, stop.routeCount),
                    loading = stop.loading,
                    routes = stop.routes,
                    showClockButton = false,
                    modifier = Modifier.testTag("home/nearby-card"),
                    onOpenStop = {
                        // 带 site:扇出结果可能来自任意后端/城市,不能落到主站点
                        val site = stop.site
                        if (site != null) {
                            onNavigateNearbyStop(site, stop.stopId.raw)
                        } else {
                            onNavigateStop(stop.stopId.raw, null)
                        }
                    },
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
private fun NearbyPanelPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            NearbyPanel(
                state = HomeUiState(
                    nearbyMode = NearbyMode.LOCATION,
                    nearby = listOf(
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
                            ),
                            site = SiteId.of("io.allbus.demo", "034"),
                        ),
                    ),
                ),
                locationGranted = true,
                onOpenSettings = {},
                onOpenNearbyDetail = {},
                onNavigateNearbyStop = { _, _ -> },
                onNavigateStop = { _, _ -> },
            )
        }
    }
}

// endregion
