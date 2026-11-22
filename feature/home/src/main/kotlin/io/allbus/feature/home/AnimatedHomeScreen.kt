package io.allbus.feature.home

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.designsystem.semantic.EmptyState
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

/** 面板底部留白(避开浮动底栏)。 */
private val listBottomSpacing = 80.dp

/** QUERY 等无行条目的静态占位(实际渲染前已被 refId 检查跳过,仅为类型兜底)。 */
private val emptyHomeRowFlow = flowOf<HomeRow?>(null)

/** 无行条目的实时占位(静默)。 */
private val emptyRowRealtimeFlow = flowOf(RowRealtime.Loading)

/**
 * 新主页:顶部折叠栏 + 三个纵向面板预览(附近/收藏/历史),各面板最多 [HOME_PREVIEW_LIMIT] 条。
 * 「更多」经 [onOpenPanel] 跳转对应详情页;行静态信息与详情同源、实时尾槽独立刷新,
 * panel 标题与详情顶栏标题、panel 内容列与详情列表容器各共享同 key 的 sharedElement,
 * 导航进入右→左、退出左→右(docs/architecture.md §12)。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimatedHomeScreen(
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    onOpenPanel: (HomePanel) -> Unit,
    onSaveAlertRule: suspend (StopId, RouteId, Int) -> Unit,
    viewModel: HomeViewModel,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    // 首页使用自己的appbar
    ProvideTopBarConfig(TopBarConfig(visible = false))
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 附近面板定位授权:授权后重取最后已知位置(nearbyMode LOCATION ↔ FALLBACK)
    val context = LocalContext.current
    var locationGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        locationGranted = granted
        if (granted) viewModel.refreshLocation()
    }

    var alertTarget by remember { mutableStateOf<AlertTarget?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Column(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        HomeTopCollapseBar(scrollBehavior = scrollBehavior)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            homePanelOrder.forEach { panel ->
                when (panel) {
                    HomePanel.NEARBY -> NearbySection(
                        stops = state.nearby,
                        mode = state.nearbyMode,
                        locationGranted = locationGranted,
                        onGrantClick = { permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                        onOpenPanel = { onOpenPanel(panel) },
                        onNavigateStop = onNavigateStop,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        modifier = Modifier.testTag("home/panel-nearby"),
                    )

                    HomePanel.FAVORITES -> FavoriteSection(
                        entries = state.favorites,
                        observeRowStatic = viewModel::observeFavoriteRowStatic,
                        observeRowRealtime = viewModel::observeFavoriteRowRealtime,
                        onOpenPanel = { onOpenPanel(panel) },
                        onNavigateRoute = onNavigateRoute,
                        onNavigateStop = onNavigateStop,
                        onOpenAlert = { alertTarget = it },
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        modifier = Modifier.testTag("home/panel-favorites"),
                    )

                    HomePanel.HISTORY -> HistorySection(
                        entries = state.history,
                        observeRowStatic = viewModel::observeHistoryRowStatic,
                        observeRowRealtime = viewModel::observeHistoryRowRealtime,
                        onOpenPanel = { onOpenPanel(panel) },
                        onNavigateRoute = onNavigateRoute,
                        onNavigateStop = onNavigateStop,
                        onOpenAlert = { alertTarget = it },
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        modifier = Modifier.testTag("home/panel-history"),
                    )
                }
            }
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
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    onOpenAlert: (AlertTarget) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    PanelSection(
        panel = HomePanel.HISTORY,
        title = stringResource(HomePanel.HISTORY.titleRes),
        onMoreClick = onOpenPanel,
        modifier = modifier,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
    ) {
        if (entries.isEmpty()) {
            EmptyState(stringResource(HomePanel.HISTORY.emptyRes))
        } else {
            entries.take(HOME_PREVIEW_LIMIT).forEach { entry ->
                val refId = entry.refId ?: return@forEach
                // 静态流首帧由条目信息打底;realtimeFlow 不在列表作用域收集(槽内收集,刷新只重组徽标)
                val staticFlow = remember(entry) { observeRowStatic(entry) } ?: emptyHomeRowFlow
                val rowState = staticFlow.collectAsStateWithLifecycle(initialValue = entry.staticRow())
                HomeRowListItem(
                    row = rowState.value,
                    realtimeFlow = remember(entry) { observeRowRealtime(entry) } ?: emptyRowRealtimeFlow,
                    showClockButton = false,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("home/row-history-${entry.kind.raw}-$refId"),
                    onClickRoute = { onNavigateRoute(refId, entry.name) },
                    onClickStop = { onNavigateStop(refId) },
                    onClickClock = onOpenAlert,
                )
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
    onNavigateRoute: (String, String) -> Unit,
    onNavigateStop: (String) -> Unit,
    onOpenAlert: (AlertTarget) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    PanelSection(
        panel = HomePanel.FAVORITES,
        title = stringResource(HomePanel.FAVORITES.titleRes),
        onMoreClick = onOpenPanel,
        modifier = modifier,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
    ) {
        if (entries.isEmpty()) {
            EmptyState(stringResource(HomePanel.FAVORITES.emptyRes))
        } else {
            entries.take(HOME_PREVIEW_LIMIT).forEach { entry ->
                // 静态流首帧由条目信息打底;realtimeFlow 不在列表作用域收集(槽内收集,刷新只重组徽标)
                val rowState = remember(entry) { observeRowStatic(entry) }
                    .collectAsStateWithLifecycle(initialValue = entry.staticRow())
                HomeRowListItem(
                    row = rowState.value,
                    realtimeFlow = remember(entry) { observeRowRealtime(entry) },
                    showClockButton = false,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("home/row-favorite-${entry.type.raw}-${entry.refId}"),
                    onClickRoute = { onNavigateRoute(entry.refId, entry.name) },
                    onClickStop = { onNavigateStop(entry.refId) },
                    onClickClock = onOpenAlert,
                )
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
    onNavigateStop: (String) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
) {
    PanelSection(
        panel = HomePanel.NEARBY,
        title = stringResource(HomePanel.NEARBY.titleRes),
        onMoreClick = onOpenPanel,
        modifier = modifier,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
    ) {
        if (!locationGranted) {
            TextButton(
                onClick = onGrantClick,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .testTag("home/nearby-grant"),
            ) {
                Text(stringResource(R.string.home_nearby_grant))
            }
        } else if (mode == NearbyMode.FALLBACK) {
            Text(
                text = stringResource(R.string.home_nearby_fallback_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (stops.isEmpty()) {
            EmptyState(stringResource(HomePanel.NEARBY.emptyRes))
        } else {
            // 与附近详情页同一张卡(NearbyStopCard):内容/内边距完全一致,过渡首帧无位移
            stops.take(HOME_PREVIEW_LIMIT).forEach { stop ->
                NearbyStopCard(
                    stopName = stop.name,
                    meta = stopMeta(stop.distanceMeters, stop.routeCount),
                    loading = stop.loading,
                    routes = stop.routes,
                    showClockButton = false,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("home/nearby-card"),
                    onOpenStop = { onNavigateStop(stop.stopId.raw) },
                )
            }
        }
    }
}

/**
 * 面板壳:标题(sharedElement 共享 key)+「更多」+ 内容槽(整列表容器与详情页列表同 key 过渡)。
 * 内容条目自带与标题一致的 16dp 水平内边距,不再有额外的 card/padding 包装层。
 */
@Composable
internal fun PanelSection(
    panel: HomePanel,
    title: String,
    onMoreClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp,bottom = 8.dp)
                .clickable(onClick = onMoreClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
//                    .weight(1f)
                    .then(
                        with(sharedTransitionScope) {
                            Modifier.sharedElement(
                                sharedContentState = rememberSharedContentState(panel.titleKey),
                                animatedVisibilityScope = animatedVisibilityScope,
                            )
                        },
                    ),
            )
            Icon(
                imageVector = Icons.Filled.KeyboardDoubleArrowRight,
                contentDescription = null,
            )
//            TextButton(onClick = onMoreClick, modifier = Modifier.testTag("home/more")) {
//                Text(stringResource(R.string.home_more))
//            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
//                .padding(vertical = 16.dp)
                .then(
                    with(sharedTransitionScope) {
                        Modifier.sharedElement(
                            sharedContentState = rememberSharedContentState(panel.contentKey),
                            animatedVisibilityScope = animatedVisibilityScope,
                        )
                    },
                ),
            content = content,
        )
    }
}

// region Preview

/** 面板壳(sharedElement 双 scope 空闲态,渲染与主页首帧一致):标题 + 更多 + 一条线路行。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelSectionPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            SharedTransitionLayout {
                AnimatedContent(targetState = Unit) { it ->
                    val transitionScope = this
                    Column(Modifier.padding(vertical = 8.dp)) {
                        PanelSection(
                            panel = HomePanel.HISTORY,
                            title = "历史",
                            onMoreClick = {},
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = transitionScope,
                        ) {
                            RouteRowItem(
                                row = previewPanelRouteState(),
                                realtimeFlow = MutableStateFlow(
                                    RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
                                ),
                                showClockButton = false,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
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
