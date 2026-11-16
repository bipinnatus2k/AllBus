package io.allbus.ui.screen.home.routetab

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector

enum class RouteTabsItems(
    val title: String,
    val icon: ImageVector,
) {
    History("历史记录", Icons.Filled.History),
    Nearby("附近站点", Icons.Filled.NearMe),
    Favorite("我的收藏", Icons.Filled.Star)
}