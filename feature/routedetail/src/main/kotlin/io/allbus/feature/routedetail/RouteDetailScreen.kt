package io.allbus.feature.routedetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.component.layout.ProvideTopBarConfig
import io.allbus.core.component.layout.TopBarConfig
import io.allbus.core.designsystem.semantic.DirectionSwitcher
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.designsystem.semantic.StopTimeline
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.TransitOutcome

/** 线路详情屏:方向切换 + StopTimeline + 每站实时角标。 */
@Composable
fun RouteDetailScreen(
    modifier: Modifier = Modifier,
    onNavigateStop: (io.allbus.core.model.StopId, io.allbus.core.model.RouteId) -> Unit,
    onNavigateUp: () -> Unit = {},
    viewModel: RouteDetailViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val name = state.detail?.getOrNull()?.route?.name ?: stringResource(R.string.route_title)
    ProvideTopBarConfig(
        TopBarConfig(
            title = name,
            navigationIcon = {
                IconButton(onClick = onNavigateUp) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
            actions = {
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        imageVector = if (state.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(
                            if (state.favorite) R.string.route_unfavorite else R.string.route_favorite,
                        ),
                    )
                }
            },
        ),
    )
    Box(modifier = modifier.fillMaxSize()) {
        when (val detail = state.detail) {
            is TransitOutcome.Err -> ErrorState(
                message = errorText(detail.error),
                onRetry = viewModel::reloadDetail,
                modifier = Modifier.padding(16.dp),
            )

            is TransitOutcome.Ok -> RouteDetailContent(
                detail = detail.value,
                state = state,
                onDirectionSelect = viewModel::switchDirection,
                onRefresh = viewModel::refresh,
                onStopClick = onNavigateStop,
            )

            null -> Unit
        }
    }
}

@Composable
private fun RouteDetailContent(
    detail: RouteDetail,
    state: RouteDetailUiState,
    onDirectionSelect: (io.allbus.core.model.DirectionId) -> Unit,
    onRefresh: () -> Unit,
    onStopClick: (io.allbus.core.model.StopId, io.allbus.core.model.RouteId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dir = state.directionId ?: detail.directions.first().id
    val refreshing = (state.realtime as? Realtime.Ready)?.refreshing == true
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            DirectionSwitcher(
                directions = detail.directions,
                selected = dir,
                onSelect = onDirectionSelect,
                modifier = Modifier.padding(16.dp),
            )
            RealtimeStateView(
                state = state.realtime,
                nowMs = state.nowMs,
                onRetry = onRefresh,
                modifier = Modifier.fillMaxWidth(),
                readyContent = { realtime, _ ->
                    StopTimeline(
                        direction = detail.directions.first { it.id == dir },
                        realtimeViews = stopRealtimeViews(
                            direction = detail.directions.first { it.id == dir },
                            realtime = realtime,
                        ),
                        onStopClick = { stopId -> onStopClick(stopId, detail.route.id) },
                    )
                },
            )
        }
    }
}
