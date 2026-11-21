package io.allbus.feature.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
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
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.component.layout.sharedCardBounds
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.HistoryEntry
import io.allbus.core.data.favoriteRowKey
import io.allbus.core.data.historyRowKey
import io.allbus.core.data.nearbyStopRowKey
import io.allbus.core.designsystem.semantic.EmptyState
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** 面板底部留白(避开浮动底栏)。 */
private val listBottomSpacing = 80.dp

private val emptyHomeRowFlow = flowOf<HomeRow?>(null)

/**
 * 新主页:顶部折叠栏 + 三个纵向面板预览(附近/收藏/历史),各面板最多 [HOME_PREVIEW_LIMIT] 条。
 * 「更多」经 [onOpenPanel] 跳转对应详情页;行卡片与详情页共用同一个 ListItem + 同一共享 key,
 * panel 标题与详情顶栏标题共享 key,导航进入右→左、退出左→右(docs/architecture.md §12)。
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
                        observeRow = viewModel::observeFavoriteRow,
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
                        observeRow = viewModel::observeHistoryRow,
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
    observeRow: (HistoryEntry) -> Flow<HomeRow>?,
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
                val rowFlow = remember(entry) { observeRow(entry) } ?: emptyHomeRowFlow
                val row by rowFlow.collectAsStateWithLifecycle(initialValue = entry.staticRow())
                HomeRowListItem(
                    row = row,
                    sharedKey = historyRowKey(entry.kind, refId),
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    modifier = Modifier.testTag("home/row-history-${entry.kind.raw}-$refId"),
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
    observeRow: (FavoriteEntry) -> Flow<HomeRow>,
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
                val rowFlow = remember(entry) { observeRow(entry) }
                val row by rowFlow.collectAsStateWithLifecycle(initialValue = entry.staticRow())
                HomeRowListItem(
                    row = row,
                    sharedKey = favoriteRowKey(entry.type, entry.refId),
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    modifier = Modifier.testTag("home/row-favorite-${entry.type.raw}-${entry.refId}"),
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
            TextButton(onClick = onGrantClick, modifier = Modifier.testTag("home/nearby-grant")) {
                Text(stringResource(R.string.home_nearby_grant))
            }
        } else if (mode == NearbyMode.FALLBACK) {
            Text(
                text = stringResource(R.string.home_nearby_fallback_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (stops.isEmpty()) {
            EmptyState(stringResource(HomePanel.NEARBY.emptyRes))
        } else {
            stops.take(HOME_PREVIEW_LIMIT).forEach { stop ->
                StopCard(
                    stopName = stop.name,
                    meta = stopMeta(stop.distanceMeters, stop.routeCount),
                    onOpenStop = { onNavigateStop(stop.stopId.raw) },
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .sharedCardBounds(
                            nearbyStopRowKey(stop.stopId),
                            sharedTransitionScope,
                            animatedVisibilityScope,
                        )
                        .testTag("home/nearby-card"),
                ) {
                    if (stop.loading) {
                        Text(
                            text = stringResource(R.string.home_nearby_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        stop.routes.forEach { routeArrivals ->
                            NearbyRouteLine(
                                routeName = routeArrivals.route.name,
                                arrival = routeArrivals.arrivals.firstOrNull(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 面板壳:标题(共享 key)+「更多」+ 内容槽;空态/内容由调用方决定(附近要先显示授权/回退提示)。 */
@Composable
internal fun PanelSection(
    panel: HomePanel,
    title: String,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .sharedCardBounds(panel.titleKey, sharedTransitionScope, animatedVisibilityScope),
                )
                TextButton(onClick = onMoreClick, modifier = Modifier.testTag("home/more")) {
                    Text(stringResource(R.string.home_more))
                }
            }
            content()
        }
    }
}
