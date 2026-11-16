package io.allbus.ui.screen.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector
import io.allbus.ui.navigation.MainDestinations

enum class Tabs(
    val title: String,
    val icon: ImageVector,
    val route: String
) {
    HOME(title = "Home", Icons.Filled.Home, MainDestinations.HOME_PAGE_ROUTE),
    Settings("settings", Icons.Filled.Settings, MainDestinations.SETTING_PAGE_ROUTE),
    Notice("通知", Icons.Filled.Notifications, MainDestinations.NOTICE_PAGE_ROUTE),
    About("about", Icons.Filled.Star, MainDestinations.ABOUT_PAGE_ROUTE)
}


