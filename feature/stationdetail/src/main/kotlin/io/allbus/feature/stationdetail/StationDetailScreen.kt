package io.allbus.feature.stationdetail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.designsystem.semantic.ArrivalCard
import io.allbus.core.designsystem.semantic.RealtimeStateView
import io.allbus.core.model.Realtime

/** 站点到站屏:统一 Realtime 状态壳 + ArrivalCard 列表。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationDetailScreen(viewModel: StationDetailViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    val name = (state.arrivals as? Realtime.Ready)?.data?.stop?.name
                    Text(name ?: stringResource(R.string.station_title))
                },
                actions = {
                    IconButton(onClick = viewModel::toggleFavorite) {
                        Icon(
                            imageVector = if (state.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = stringResource(R.string.station_favorite),
                        )
                    }
                },
            )
        },
    ) { padding ->
        RealtimeStateView(
            state = state.arrivals,
            nowMs = state.nowMs,
            onRetry = viewModel::refresh,
            emptyText = stringResource(R.string.station_no_arrivals),
            modifier = Modifier.padding(padding),
            readyContent = { arrivals, _ ->
                LazyColumn(Modifier.fillMaxSize()) {
                    arrivals.routes.forEach { routeArrivals ->
                        items(
                            routeArrivals.arrivals,
                            key = { (it.vehicleId?.raw ?: "walk") + it.eta.hashCode() },
                        ) { arrival ->
                            ArrivalCard(arrival = arrival, routeLabel = routeArrivals.route.name)
                        }
                    }
                }
            },
        )
    }
}
