package io.allbus.feature.stationdetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.ArrivalCard
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.designsystem.semantic.ScopedNoticeBanner
import io.allbus.core.model.Capability
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon

/**
 * 站点到站屏:统一 Realtime 状态壳 + ArrivalCard 列表 + 下拉刷新 + 钉选小组件。
 * 下拉刷新 M3 PullToRefreshBox → MochiRefreshIndicator(docs/liquid-glass-migration.md §四#15):
 * overscroll 由本屏显式接线(rememberMochiOverscrollEffect + LazyColumn overscrollEffect 参数),
 * 刷新指示器贴列表上沿,内容用 mochiRefreshHold 让出停住高度;刷新触发语义不变。
 */
@Suppress("LongMethod") // 屏级组合:顶栏动作 + 下拉刷新 + 站内区块 + 公告横幅 + 到站列表
@Composable
fun StationDetailScreen(
    viewModel: StationDetailViewModel,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    /** 点击到站行 → 该线路详情(站点页原本整行无点击反馈)。 */
    onNavigateRoute: (RouteId) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberMochiToastState()
    val scope = rememberCoroutineScope()
    val pinnedText = stringResource(R.string.station_pinned)
    val noWidgetText = stringResource(R.string.station_no_widget)
    val stop = (state.arrivals as? Realtime.Ready)?.data?.stop
    val title = stop?.name ?: stringResource(R.string.station_title)
    val favorite = state.favorite
    val pinEnabled = stop != null
    // 回调/数据用最新值包装:顶栏动作始终引用最新值,无需因轮询重建。
    val currentOnNavigateUp by rememberUpdatedState(onNavigateUp)
    val currentOnPinToWidget by rememberUpdatedState(onPinToWidget)
    val currentStop by rememberUpdatedState(stop)
    // 下拉刷新:Lazy 列表必须传 listState(刷新后钉住第 0 项,新内容从顶上出现,docs §四#15)
    val listState = rememberLazyListState()
    val overscroll = rememberMochiOverscrollEffect()
    val refreshState = rememberMochiRefreshState(overscroll, listState) {
        viewModel.refresh()
        // 轮询引擎触发后先发 Ready(refreshing=true) 再回 Ready(refreshing=false):
        // 等「进入刷新 → 刷新结束」,停驻/转圈与原 PullToRefreshBox(isRefreshing) 同拍;
        // 数据未 Ready(Loading)时 refreshing 不翻 true,限时不无限等。
        val refreshingFlow = viewModel.state
            .map { (it.arrivals as? Realtime.Ready)?.refreshing == true }
            .distinctUntilChanged()
        withTimeoutOrNull(3_000L) { refreshingFlow.first { it } }
        withTimeoutOrNull(15_000L) { refreshingFlow.first { !it } }
    }
    // 屏内自持顶栏(宿主不包 Scaffold);原 ProvideTopBarConfig + 宿主统一顶栏已随架构调整移除。
    AppScaffold(
        modifier = modifier.fillMaxSize(),
        title = title,
        navigationIcon = {
            MochiBarIconButton(onClick = currentOnNavigateUp) {
                MochiIonicon(name = "arrow-back", contentDescription = null)
            }
        },
        actions = {
            MochiBarIconButton(
                enabled = pinEnabled,
                onClick = {
                    val target = currentStop ?: return@MochiBarIconButton
                    scope.launch {
                        val pinned = currentOnPinToWidget(target, viewModel.routeId)
                        toastState.show(if (pinned) pinnedText else noWidgetText)
                    }
                },
            ) {
                MochiIonicon(
                    name = "location",
                    contentDescription = stringResource(R.string.station_pin_widget),
                )
            }
            MochiBarIconButton(onClick = viewModel::toggleFavorite) {
                MochiIonicon(
                    name = "heart",
                    style = if (favorite) MochiIconStyle.Filled else MochiIconStyle.Outline,
                    contentDescription = stringResource(
                        if (favorite) R.string.station_unfavorite else R.string.station_favorite,
                    ),
                )
            }
        },
    ) {
        Box(
            Modifier
                .fillMaxSize(),
        ) {
            RealtimeStateView(
                state = state.arrivals,
                onRetry = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
                readyContent = { arrivals, _ ->
                    val sections = remember(state.station) { stationSections(state.station) }
                    LazyColumn(
                        state = listState,
                        overscrollEffect = overscroll,
                        modifier = Modifier
                            .fillMaxSize()
                            .mochiRefreshHold(refreshState),
                    ) {
                        if (!sections.isEmpty) {
                            item(key = "station/sections", contentType = "station-sections") {
                                StationSectionsBlock(sections)
                            }
                        }
                        if (state.scopedNotices.isNotEmpty()) {
                            item(key = "notice/banner", contentType = "notice-banner") {
                                ScopedNoticeBanner(
                                    notices = state.scopedNotices,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                        arrivals.routes.forEach { routeArrivals ->
                            items(
                                items = routeArrivals.arrivals,
                                // 不含 index:到站重排/刷新时同一辆车保持同一 key。
                                key = { arrival ->
                                    "${routeArrivals.route.id.raw}:${arrival.vehicleId?.raw ?: arrival.eta}"
                                },
                                contentType = { "arrival" },
                            ) { arrival ->
                                ArrivalCard(
                                    arrival = arrival,
                                    routeLabel = routeArrivals.route.name,
                                    // §19:到站增强 chips 只在后端声明 ARRIVAL_DETAILS 后展示
                                    showDetails = Capability.ARRIVAL_DETAILS in state.caps,
                                    onClick = { onNavigateRoute(routeArrivals.route.id) },
                                )
                            }
                        }
                    }
                },
            )
            // 刷新指示器:贴列表上沿(与滚动内容同一顶边),未拉取时 alpha=0 不渲染。
            MochiRefreshIndicator(
                state = refreshState,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            MochiToastHost(
                state = toastState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
