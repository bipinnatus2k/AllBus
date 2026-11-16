package io.allbus.ui.screen.history

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.Place
import androidx.compose.runtime.Composable



@Composable
fun BusStationHistoryItem(
    name: String,
    location: String?,
) {
    HistoryItem(
        icon = Icons.Outlined.DirectionsBus,
        name = name,
        location = location
    )
}

@Composable
fun LocationHistoryItem(name: String, location: String?) {
    HistoryItem(
        icon = Icons.Outlined.Place,
        name = name,
        location = location
    )
}

@Composable
fun BusRouteHistoryItem(name: String, location: String?) {
    HistoryItem(
        icon = Icons.Outlined.AltRoute,
        name = name,
        location = location
    )
}

