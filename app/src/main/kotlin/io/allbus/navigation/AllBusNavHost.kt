package io.allbus.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.allbus.feature.home.HomeScreen
import io.allbus.feature.about.AboutScreen
import io.allbus.feature.notices.NoticesScreen
import io.allbus.feature.routedetail.RouteDetailScreen
import io.allbus.feature.search.SearchScreen
import io.allbus.feature.settings.SettingsScreen
import io.allbus.feature.stationdetail.StationDetailScreen
import io.allbus.core.model.RouteSummary
import org.koin.androidx.compose.koinViewModel

/** 主导航:type-safe routes + 底栏(搜索/设置/公告/关于)。 */
@Composable
fun AllBusNavHost() {
    val nav = rememberNavController()
    Scaffold(
        bottomBar = {
            BottomAppBar {
                IconButton(onClick = { nav.navigate(HomeRoute) { launchSingleTop = true } }) {
                    Text("🏠")
                }
                IconButton(onClick = { nav.navigate(SearchRoute) { launchSingleTop = true } }) {
                    Icon(Icons.Filled.Search, contentDescription = "搜索")
                }
                IconButton(onClick = { nav.navigate(NoticesRoute) { launchSingleTop = true } }) {
                    Text("📢")
                }
                IconButton(onClick = { nav.navigate(SettingsRoute) { launchSingleTop = true } }) {
                    Icon(Icons.Filled.Settings, contentDescription = "设置")
                }
                IconButton(onClick = { nav.navigate(AboutRoute) { launchSingleTop = true } }) {
                    Text("ℹ️")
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
            composable<StationDetailRoute> {
                StationDetailScreen(viewModel = koinViewModel())
            }
            composable<NoticesRoute> { NoticesScreen(viewModel = koinViewModel()) }
            composable<SettingsRoute> { SettingsScreen(viewModel = koinViewModel()) }
            composable<AboutRoute> { AboutScreen() }
        }
    }
}
