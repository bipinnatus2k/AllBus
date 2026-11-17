package io.allbus.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.allbus.R
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import io.allbus.feature.home.HomeScreen
import io.allbus.feature.about.AboutScreen
import io.allbus.feature.notices.NoticesScreen
import io.allbus.feature.routedetail.RouteDetailScreen
import io.allbus.feature.search.SearchScreen
import io.allbus.feature.settings.SettingsScreen
import io.allbus.feature.stationdetail.StationDetailScreen
import io.allbus.widget.glance.details.WidgetPinner
import io.allbus.core.model.RouteSummary
import org.koin.androidx.compose.koinViewModel

/** 主导航:type-safe routes + 底栏(搜索/设置/公告/关于)。 */
@Composable
fun AllBusNavHost() {
    val nav = rememberNavController()
    // 底栏切 Tab:保留/恢复各 Tab 状态,返回键先回 Home 而不是上一个 Tab
    val navigateTab: (Any) -> Unit = { route ->
        nav.navigate(route) {
            launchSingleTop = true
            restoreState = true
            popUpTo(HomeRoute) { saveState = true }
        }
    }
    Scaffold(
        bottomBar = {
            BottomAppBar {
                IconButton(onClick = { navigateTab(HomeRoute) }) {
                    Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.nav_home))
                }
                IconButton(onClick = { navigateTab(SearchRoute) }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.nav_search))
                }
                IconButton(onClick = { navigateTab(NoticesRoute) }) {
                    Icon(
                        Icons.Filled.Notifications,
                        contentDescription = stringResource(R.string.nav_notices),
                    )
                }
                IconButton(onClick = { navigateTab(SettingsRoute) }) {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.nav_settings))
                }
                IconButton(onClick = { navigateTab(AboutRoute) }) {
                    Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.nav_about))
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = HomeRoute,
            modifier = Modifier.padding(padding),
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    onNavigateRoute = { id, _ -> nav.navigate(RouteDetailRoute(id)) },
                    onNavigateStop = { id -> nav.navigate(StationDetailRoute(stopId = id)) },
                    viewModel = koinViewModel(),
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    onNavigateRoute = { route: RouteSummary -> nav.navigate(RouteDetailRoute(route.id.raw)) },
                    viewModel = koinViewModel(),
                )
            }
            composable<RouteDetailRoute> {
                RouteDetailScreen(
                    onNavigateStop = { stopId, routeId ->
                        nav.navigate(StationDetailRoute(stopId = stopId.raw, routeId = routeId.raw))
                    },
                    viewModel = koinViewModel(),
                )
            }
            composable<StationDetailRoute>(
                deepLinks = listOf(navDeepLink<StationDetailRoute>(basePath = "allbus://station")),
            ) {
                val context = LocalContext.current
                StationDetailScreen(
                    viewModel = koinViewModel(),
                    onPinToWidget = { stop, routeId -> WidgetPinner.pin(context, stop, routeId) },
                )
            }
            composable<NoticesRoute> { NoticesScreen(viewModel = koinViewModel()) }
            composable<SettingsRoute> { SettingsScreen(viewModel = koinViewModel()) }
            composable<AboutRoute> { AboutScreen() }
        }
    }
}
