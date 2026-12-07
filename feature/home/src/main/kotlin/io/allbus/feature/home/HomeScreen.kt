package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mohamedrejeb.calf.permissions.CoarseLocation
import com.mohamedrejeb.calf.permissions.ExperimentalPermissionsApi
import com.mohamedrejeb.calf.permissions.Permission
import com.mohamedrejeb.calf.permissions.isGranted
import com.mohamedrejeb.calf.permissions.rememberPermissionState
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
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
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/** 面板底部留白(避开浮动底栏,§四 #8 沿用现状)。 */
private val listBottomSpacing = 80.dp

/** 附近面板内站点卡间距(§五.2 间距刻度)。 */
private val nearbyCardSpacing = 12.dp

/** 无行条目的实时占位(静默)。 */
private val emptyRowRealtimeFlow = flowOf(RowRealtime.Loading)

/**
 * 新主页:Mochi 大标题页(原型 hero 直排在光场上,AceBus.html:287-313),顶部大标题随滚动收起、
 * 顶栏小标题淡入 —— 折叠语义由 [MochiLazyLargeTitleScaffold] 内建(§四 #8,替代原
 * Scaffold + exitUntilCollapsedScrollBehavior + HomeTopCollapseBar)。三个纵向面板预览
 * (附近/收藏/历史)各面板最多 [HOME_PREVIEW_LIMIT] 条,「更多」经 [onOpenPanel] 跳对应详情页;
 * 行静态信息与详情同源、实时尾槽独立刷新。正文左右 16dp 由骨架自带。
 * 原共享元素导航过渡(panel 标题/内容列 ↔ 详情页)已随性能排查整体移除。
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun HomeScreen(
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onOpenPanel: (HomePanel) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    /**
     * 附近站点跳详情(docs/multi-backend.md §9.1);工单 02 后全部跳转都带站点,
     * 旧行 site=null 时上层按主站点解析(SiteResolution.Primary)。
     */
    onNavigateNearbyStop: (SiteId, String) -> Unit = { _, stopId -> onNavigateStop(stopId, null) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 附近面板定位授权:授权后重取最后已知位置(nearbyMode LOCATION ↔ FALLBACK)
    var locationGrantedState = rememberPermissionState(Permission.CoarseLocation)

    SideEffect(locationGrantedState.status.isGranted) {
        viewModel.refreshLocation()
    }

    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.home_title),
        modifier = modifier.fillMaxSize(),
    ) {
        item(key = "home/panel-nearby") {
            NearbySection(
                stops = state.nearby,
                mode = state.nearbyMode,
                locationGranted = locationGrantedState.status.isGranted,
                onGrantClick = { locationGrantedState.launchPermissionRequest() },
                onOpenPanel = { onOpenPanel(HomePanel.NEARBY) },
                onNavigateStop = onNavigateStop,
                onNavigateNearbyStop = onNavigateNearbyStop,
                modifier = Modifier.testTag("home/panel-nearby"),
            )
        }
        item(key = "home/panel-favorites") {
            FavoriteSection(
                entries = state.favorites,
                observeRowStatic = viewModel::observeFavoriteRowStatic,
                observeRowRealtime = viewModel::observeFavoriteRowRealtime,
                onOpenPanel = { onOpenPanel(HomePanel.FAVORITES) },
                onNavigateRoute = onNavigateRoute,
                onNavigateStop = onNavigateStop,
                onOpenAlert = { alertTarget = it },
                modifier = Modifier.testTag("home/panel-favorites"),
            )
        }
        item(key = "home/panel-history") {
            HistorySection(
                entries = state.history,
                observeRowStatic = viewModel::observeHistoryRowStatic,
                observeRowRealtime = viewModel::observeHistoryRowRealtime,
                onOpenPanel = { onOpenPanel(HomePanel.HISTORY) },
                onNavigateRoute = onNavigateRoute,
                onNavigateStop = onNavigateStop,
                onOpenAlert = { alertTarget = it },
                modifier = Modifier.testTag("home/panel-history"),
            )
        }
        item(key = "home/bottom-clearance") {
            Spacer(Modifier.height(listBottomSpacing))
        }
    }
    AlertConfigSheet(target = alertTarget, onDismiss = { alertTarget = null }, onConfirm = onSaveAlertRule)
}

@Composable
private fun HistorySection(
    entries: List<HistoryEntry>,
    observeRowStatic: (HistoryEntry) -> Flow<HomeRow>?,
    observeRowRealtime: (HistoryEntry) -> Flow<RowRealtime>?,
    onOpenPanel: () -> Unit,
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onOpenAlert: (AlertTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    PanelSection(
        title = stringResource(HomePanel.HISTORY.titleRes),
        onMoreClick = onOpenPanel,
        modifier = modifier,
    ) {
        if (entries.isEmpty()) {
            MochiEmptyState(title = stringResource(HomePanel.HISTORY.emptyRes))
        } else {
            // 面板 = 分组玻璃卡(§四 #8/#9):行主体 MochiListRow 坐进 MochiListCard
            MochiListCard {
                entries.take(HOME_PREVIEW_LIMIT).forEach { entry ->
                    val refId = entry.refId ?: return@forEach
                    // 静态流首帧由条目信息打底;realtimeFlow 不在列表作用域收集(槽内收集,刷新只重组徽标)
                    val staticFlow = remember(entry) { observeRowStatic(entry) } ?: return@forEach
                    val initial = remember(entry) { entry.staticRow() } ?: return@forEach
                    val rowState = staticFlow.collectAsStateWithLifecycle(initialValue = initial)
                    HomeRowListItem(
                        row = rowState.value,
                        realtimeFlow = remember(entry) { observeRowRealtime(entry) } ?: emptyRowRealtimeFlow,
                        showClockButton = false,
                        modifier = Modifier.testTag("home/row-history-${entry.kind.raw}-$refId"),
                        onClickRoute = { onNavigateRoute(refId, entry.name, entry.site) },
                        onClickStop = { onNavigateStop(refId, entry.site) },
                        onClickClock = onOpenAlert,
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteSection(
    entries: List<FavoriteEntry>,
    observeRowStatic: (FavoriteEntry) -> Flow<HomeRow>,
    observeRowRealtime: (FavoriteEntry) -> Flow<RowRealtime>,
    onOpenPanel: () -> Unit,
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onOpenAlert: (AlertTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    PanelSection(
        title = stringResource(HomePanel.FAVORITES.titleRes),
        onMoreClick = onOpenPanel,
        modifier = modifier,
    ) {
        if (entries.isEmpty()) {
            MochiEmptyState(title = stringResource(HomePanel.FAVORITES.emptyRes))
        } else {
            MochiListCard {
                entries.take(HOME_PREVIEW_LIMIT).forEach { entry ->
                    // 静态流首帧由条目信息打底;realtimeFlow 不在列表作用域收集(槽内收集,刷新只重组徽标)
                    val initial = remember(entry) { entry.staticRow() }
                    val rowState = remember(entry) { observeRowStatic(entry) }
                        .collectAsStateWithLifecycle(initialValue = initial)
                    HomeRowListItem(
                        row = rowState.value,
                        realtimeFlow = remember(entry) { observeRowRealtime(entry) },
                        showClockButton = false,
                        modifier = Modifier.testTag("home/row-favorite-${entry.type.raw}-${entry.refId}"),
                        onClickRoute = { onNavigateRoute(entry.refId, entry.name, entry.site) },
                        onClickStop = { onNavigateStop(entry.refId, entry.site) },
                        onClickClock = onOpenAlert,
                    )
                }
            }
        }
    }
}

@Composable
private fun NearbySection(
    stops: List<NearbyStop>,
    mode: NearbyMode,
    locationGranted: Boolean,
    onGrantClick: () -> Unit,
    onOpenPanel: () -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    onNavigateNearbyStop: (SiteId, String) -> Unit = { _, id -> onNavigateStop(id, null) },
    modifier: Modifier = Modifier,
) {
    PanelSection(
        title = stringResource(HomePanel.NEARBY.titleRes),
        onMoreClick = onOpenPanel,
        modifier = modifier,
    ) {
        if (!locationGranted) {
            // 授权入口:列表行的强调文字按钮(iOS 的操作行)
            MochiListCard(
                modifier = Modifier.testTag("home/row-nearby-grant"),
            ) {
                MochiListButton(
                    text = stringResource(R.string.home_nearby_grant),
                    onClick = onGrantClick,
                    modifier = Modifier.testTag("home/nearby-grant"),
                )
            }
        } else if (mode == NearbyMode.FALLBACK) {
            Text(
                text = stringResource(R.string.home_nearby_fallback_hint),
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (stops.isEmpty()) {
            MochiEmptyState(title = stringResource(HomePanel.NEARBY.emptyRes))
        } else {
            // 与附近详情页同一张卡(NearbyStopCard):内容/内边距完全一致;一站点一张分组卡
            Column(verticalArrangement = Arrangement.spacedBy(nearbyCardSpacing)) {
                stops.take(HOME_PREVIEW_LIMIT).forEach { stop ->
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
                            if (site != null) onNavigateNearbyStop(site, stop.stopId.raw) else onNavigateStop(stop.stopId.raw, null)
                        },
                    )
                }
            }
        }
    }
}

/**
 * 面板壳:标题 +「更多」+ 内容槽(卡片由调用方包:收藏/历史一张 MochiListCard,附近每站点一张)。
 * 标题行整行可点(交互语义不变,androidTest 依赖 home/more testTag),视觉取原型 panel-head
 * + 右侧 chevron(AceBus.html:372-387)。
 */
@Composable
internal fun PanelSection(
    title: String,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onMoreClick)
                .testTag("home/more")
                .padding(bottom = MochiListDefaults.HeaderGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f),
            )
            MochiIonicon(
                name = "chevron-forward",
                tint = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

// region Preview

/** 面板壳(空闲态):标题 + 更多 + 一张分组线路卡。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelSectionPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(Modifier.padding(vertical = 8.dp)) {
                PanelSection(
                    title = "历史",
                    onMoreClick = {},
                ) {
                    MochiListCard {
                        RouteRowItem(
                            row = previewPanelRouteState(),
                            realtimeFlow = MutableStateFlow(
                                RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
                            ),
                            showClockButton = false,
                        )
                    }
                }
            }
        }
    }
}

private fun previewPanelRouteState(): RouteRowState = RouteRowState(
    key = "preview:route:1",
    routeId = RouteId("1"),
    routeName = "1路",
    refStopId = StopId("s1"),
    refStopName = "中心站",
    headsign = "科技园区",
    stops = listOf(StopOnRoute(StopId("s1"), "中心站", 0)),
    firstBus = LocalTime.of(6, 0),
    lastBus = LocalTime.of(22, 30),
)

// endregion
