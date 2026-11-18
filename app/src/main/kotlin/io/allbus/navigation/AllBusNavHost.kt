package io.allbus.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import io.allbus.R
import io.allbus.core.component.floatingtabbar.FloatingTabBar
import io.allbus.core.component.floatingtabbar.rememberFloatingTabBarScrollConnection
import io.allbus.core.component.layout.ContextualTopAppBar
import io.allbus.core.component.layout.LocalTopBarState
import io.allbus.core.component.layout.TopBarState
import io.allbus.core.model.RouteSummary
import io.allbus.feature.about.AboutScreen
import io.allbus.feature.home.HomeScreen
import io.allbus.feature.notices.NoticesScreen
import io.allbus.feature.routedetail.RouteDetailScreen
import io.allbus.feature.search.SearchScreen
import io.allbus.feature.settings.SettingsScreen
import io.allbus.feature.stationdetail.StationDetailScreen
import io.allbus.widget.glance.details.WidgetPinner
import org.koin.androidx.compose.koinViewModel

/** 主导航:type-safe routes + 底栏(搜索/设置/公告/关于)。 */
@Suppress("LongMethod") // 路由 DSL:所有目的地集中声明,便于一览导航结构
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllBusNavHost(
    modifier: Modifier = Modifier,
    nav: NavHostController = rememberNavController(),
) {
    val backStackEntry by nav.currentBackStackEntryAsState()
    val topBarState = remember { TopBarState() }
    // 底栏切 Tab:保留/恢复各 Tab 状态,返回键先回 Home 而不是上一个 Tab
    val navigateTab: (Any) -> Unit = { route ->
        nav.navigate(route) {
            launchSingleTop = true
            restoreState = true
            popUpTo(HomeRoute) { saveState = true }
        }
    }

    LaunchedEffect(backStackEntry) { topBarState.clear() }

    CompositionLocalProvider(LocalTopBarState provides topBarState) {
        val topBarConfig = topBarState.config
        Scaffold(
            modifier = modifier,
            topBar = {
                if (topBarConfig.visible) {
                    ContextualTopAppBar(
                        title = topBarConfig.title,
                        navigationIcon = { topBarConfig.navigationIcon?.invoke() },
                        actions = topBarConfig.actions,
                    )
                }
            },
        ) { padding ->
            val scrollConnection = rememberFloatingTabBarScrollConnection()
            var selectedTabKey by remember { mutableStateOf("home") }
            Box(modifier = Modifier.padding(padding)) {
                NavHost(
                    navController = nav,
                    startDestination = HomeRoute,
                    modifier = Modifier.nestedScroll(scrollConnection),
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
                            onNavigateStop = { stopId -> nav.navigate(StationDetailRoute(stopId = stopId)) },
                            viewModel = koinViewModel(),
                        )
                    }
                    composable<RouteDetailRoute> {
                        RouteDetailScreen(
                            onNavigateStop = { stopId, routeId ->
                                nav.navigate(StationDetailRoute(stopId = stopId.raw, routeId = routeId.raw))
                            },
                            onNavigateUp = nav::navigateUp,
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
                            onNavigateUp = nav::navigateUp,
                        )
                    }
                    composable<NoticesRoute> { NoticesScreen(viewModel = koinViewModel()) }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            viewModel = koinViewModel(),
                            onNavigateToAbout = { nav.navigate(AboutRoute) },
                        )
                    }
                    composable<AboutRoute> { AboutScreen(onNavigateUp = nav::navigateUp) }
                }

                FloatingTabBar(
                    selectedTabKey = selectedTabKey,
                    scrollConnection = scrollConnection,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp),
                ) {
                    // Regular tabs
                    tab(
                        key = "home",
                        title = {
                            Text(
                                text = stringResource(R.string.nav_home),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        },
                        icon = {
                            Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.nav_home))
                        },
                        onClick = {
                            selectedTabKey = "home"
                            navigateTab(HomeRoute)
                        },
                    )

                    tab(
                        key = "notification",
                        title = {
                            Text(
                                text = stringResource(R.string.nav_notices),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        },
                        icon = {
                            Icon(
                                Icons.Filled.Notifications,
                                contentDescription = stringResource(R.string.nav_notices),
                            )
                        },
                        onClick = { navigateTab(NoticesRoute) },
                    )

                    tab(
                        key = "setting",
                        title = {
                            Text(
                                text = stringResource(R.string.nav_settings),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        },
                        icon = {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.nav_settings))
                        },
                        onClick = {
                            selectedTabKey = "setting"
                            navigateTab(SettingsRoute)
                        },
                    )

                    // Standalone tab
                    standaloneTab(
                        key = "search",
                        icon = {
                            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.nav_search))
                        },
                        onClick = {
                            selectedTabKey = "search"
                            navigateTab(SearchRoute)
                        },
                    )
                }
            }
        }
    }
}
