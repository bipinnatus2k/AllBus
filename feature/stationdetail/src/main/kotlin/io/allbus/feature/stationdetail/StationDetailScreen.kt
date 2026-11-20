package io.allbus.feature.stationdetail

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.designsystem.semantic.ArrivalCard
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.model.Realtime
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.launch

/** 站点到站屏:统一 Realtime 状态壳 + ArrivalCard 列表 + 下拉刷新 + 钉选小组件。 */
@Composable
fun StationDetailScreen(
    viewModel: StationDetailViewModel,
    onPinToWidget: suspend (StopSummary, String?) -> Boolean,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pinnedText = stringResource(R.string.station_pinned)
    val noWidgetText = stringResource(R.string.station_no_widget)
    val stop = (state.arrivals as? Realtime.Ready)?.data?.stop
    val refreshing = (state.arrivals as? Realtime.Ready)?.refreshing == true
    val title = stop?.name ?: stringResource(R.string.station_title)
    val favorite = state.favorite
    val pinEnabled = stop != null
    // 回调/数据用最新值包装:配置只在标题/收藏/可钉选态变化时重建,避免轮询驱动顶栏重组。
    val currentOnNavigateUp by rememberUpdatedState(onNavigateUp)
    val currentOnPinToWidget by rememberUpdatedState(onPinToWidget)
    val currentStop by rememberUpdatedState(stop)
    val topBarConfig = remember(title, favorite, pinEnabled) {
        TopBarConfig(
            title = title,
            navigationIcon = {
                IconButton(onClick = currentOnNavigateUp) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
            actions = {
                IconButton(
                    enabled = pinEnabled,
                    onClick = {
                        val target = currentStop ?: return@IconButton
                        scope.launch {
                            val pinned = currentOnPinToWidget(target, viewModel.routeId)
                            snackbarHostState.showSnackbar(if (pinned) pinnedText else noWidgetText)
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Place,
                        contentDescription = stringResource(R.string.station_pin_widget),
                    )
                }
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        imageVector = if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(
                            if (favorite) R.string.station_unfavorite else R.string.station_favorite,
                        ),
                    )
                }
            },
        )
    }
    ProvideTopBarConfig(topBarConfig)

    Box(
        modifier
            .fillMaxSize(),
    ) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            RealtimeStateView(
                state = state.arrivals,
                onRetry = viewModel::refresh,
                modifier = Modifier.fillMaxWidth(),
                readyContent = { arrivals, _ ->
                    LazyColumn(Modifier.fillMaxSize()) {
                        arrivals.routes.forEach { routeArrivals ->
                            items(
                                items = routeArrivals.arrivals,
                                // 不含 index:到站重排/刷新时同一辆车保持同一 key。
                                key = { arrival ->
                                    "${routeArrivals.route.id.raw}:${arrival.vehicleId?.raw ?: arrival.eta}"
                                },
                                contentType = { "arrival" },
                            ) { arrival ->
                                ArrivalCard(arrival = arrival, routeLabel = routeArrivals.route.name)
                            }
                        }
                    }
                },
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
