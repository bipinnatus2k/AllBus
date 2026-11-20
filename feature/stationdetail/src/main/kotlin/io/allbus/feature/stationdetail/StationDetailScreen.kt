package io.allbus.feature.stationdetail

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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

    ProvideTopBarConfig(
        TopBarConfig(
            title = stop?.name ?: stringResource(R.string.station_title),
            navigationIcon = {
                IconButton(onClick = onNavigateUp) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
            actions = {
                IconButton(
                    enabled = stop != null,
                    onClick = {
                        val target = stop ?: return@IconButton
                        scope.launch {
                            val pinned = onPinToWidget(target, viewModel.routeId)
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
                        imageVector = if (state.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(
                            if (state.favorite) R.string.station_unfavorite else R.string.station_favorite,
                        ),
                    )
                }
            },
        ),
    )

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
                nowMs = state.nowMs,
                onRetry = viewModel::refresh,
                modifier = Modifier.fillMaxWidth(),
                readyContent = { arrivals, _ ->
                    LazyColumn(Modifier.fillMaxSize()) {
                        arrivals.routes.forEach { routeArrivals ->
                            itemsIndexed(
                                routeArrivals.arrivals,
                                key = { index, arrival ->
                                    "${routeArrivals.route.id.raw}:${arrival.vehicleId?.raw ?: "idx"}:$index"
                                },
                            ) { _, arrival ->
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
