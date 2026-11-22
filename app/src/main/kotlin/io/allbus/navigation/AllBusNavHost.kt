package io.allbus.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import io.allbus.R
import io.allbus.core.component.floatingtabbar.FloatingTabBar
import io.allbus.core.component.floatingtabbar.rememberFloatingTabBarScrollConnection
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.feature.about.AboutScreen
import io.allbus.feature.home.FavoriteDetailScreen
import io.allbus.feature.home.HistoryDetailScreen
import io.allbus.feature.home.HomePanel
import io.allbus.feature.home.HomeScreen
import io.allbus.feature.home.NearbyStopDetailScreen
import io.allbus.feature.notices.NoticesScreen
import io.allbus.feature.routedetail.RouteDetailScreen
import io.allbus.feature.search.SearchScreen
import io.allbus.feature.settings.SettingsScreen
import io.allbus.feature.stationdetail.StationDetailScreen
import io.allbus.widget.glance.details.WidgetPinner
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.GlobalContext

/**
 * 主导航入口:type-safe routes + 浮动底栏;宿主不包 Scaffold,各屏自持顶栏/Scaffold
 * (统一 ContextualTopAppBar 仅用于首页/公告/设置/搜索四个 Tab,其余页面用自己的)。
 *
 * 性能排查:所有目的地转场关闭(Enter/ExitTransition.None,无共享元素/滑动/淡入淡出),
 * 恢复动画前先在此基线上定位卡顿来源(docs/architecture.md §12)。
 */
// 路由 DSL:所有目的地集中声明,便于一览导航结构(超长用 @Suppress 精确豁免,惯例同 HomeScreen)
@Suppress("LongMethod")
@Composable
fun AllBusNavHost(
    modifier: Modifier = Modifier,
    nav: NavHostController = rememberNavController(),
) {
    // 底栏切 Tab:保留/恢复各 Tab 状态,返回键先回 Home 而不是上一个 Tab
    val navigateTab: (Any) -> Unit = { route ->
        nav.navigate(route) {
            launchSingleTop = true
            restoreState = true
            popUpTo(HomeRoute) { saveState = true }
        }
    }

    val alertRuleDao = remember { GlobalContext.get().get<AlertRuleDao>() }
    val saveAlertRule: suspend (StopId, RouteId, Int) -> Unit = remember(alertRuleDao) {
        { stopId, routeId, leadMinutes ->
            alertRuleDao.upsert(
                AlertRuleEntity(
                    stopId = stopId.raw,
                    routeId = routeId.raw,
                    leadMinutes = leadMinutes,
                ),
            )
        }
    }

    Box(modifier = modifier) {
        val scrollConnection = rememberFloatingTabBarScrollConnection()
        NavHost(
            navController = nav,
            startDestination = HomeRoute,
            modifier = remember(scrollConnection) { Modifier.nestedScroll(scrollConnection) },
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    onNavigateRoute = { id, _ ->
                        nav.navigate(RouteDetailRoute(id)) { launchSingleTop = true }
                    },
                    onNavigateStop = { id ->
                        nav.navigate(StationDetailRoute(stopId = id)) { launchSingleTop = true }
                    },
                    onOpenPanel = { panel ->
                        val route = when (panel) {
                            HomePanel.NEARBY -> NearbyStopDetailRoute
                            HomePanel.FAVORITES -> FavoriteDetailRoute
                            HomePanel.HISTORY -> HistoryDetailRoute
                        }
                        nav.navigate(route) { launchSingleTop = true }
                    },
                    onSaveAlertRule = saveAlertRule,
                    viewModel = koinViewModel(),
                )
            }
            composable<FavoriteDetailRoute> {
                FavoriteDetailScreen(
                    onNavigateRoute = { id, _ ->
                        nav.navigate(RouteDetailRoute(id)) { launchSingleTop = true }
                    },
                    onNavigateStop = { id ->
                        nav.navigate(StationDetailRoute(stopId = id)) { launchSingleTop = true }
                    },
                    onSaveAlertRule = saveAlertRule,
                    onNavigateUp = nav::navigateUp,
                    viewModel = koinViewModel(),
                )
            }
            composable<HistoryDetailRoute> {
                HistoryDetailScreen(
                    onNavigateRoute = { id, _ ->
                        nav.navigate(RouteDetailRoute(id)) { launchSingleTop = true }
                    },
                    onNavigateStop = { id ->
                        nav.navigate(StationDetailRoute(stopId = id)) { launchSingleTop = true }
                    },
                    onSaveAlertRule = saveAlertRule,
                    onNavigateUp = nav::navigateUp,
                    viewModel = koinViewModel(),
                )
            }
            composable<NearbyStopDetailRoute> {
                NearbyStopDetailScreen(
                    onNavigateRoute = { id ->
                        nav.navigate(RouteDetailRoute(id)) { launchSingleTop = true }
                    },
                    onNavigateStop = { id ->
                        nav.navigate(StationDetailRoute(stopId = id)) { launchSingleTop = true }
                    },
                    onSaveAlertRule = saveAlertRule,
                    onNavigateUp = nav::navigateUp,
                    viewModel = koinViewModel(),
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    onNavigateRoute = { route ->
                        nav.navigate(RouteDetailRoute(route.id.raw)) { launchSingleTop = true }
                    },
                    onNavigateStop = { stopId ->
                        nav.navigate(StationDetailRoute(stopId = stopId)) { launchSingleTop = true }
                    },
                    viewModel = koinViewModel(),
                )
            }
            composable<RouteDetailRoute> {
                val context = LocalContext.current
                RouteDetailScreen(
                    onNavigateStop = { stopId, routeId ->
                        nav.navigate(
                            StationDetailRoute(stopId = stopId.raw, routeId = routeId.raw),
                        ) { launchSingleTop = true }
                    },
                    onPinToWidget = { stop, routeId -> WidgetPinner.pin(context, stop, routeId) },
                    onSaveAlertRule = saveAlertRule,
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
                    onNavigateToAbout = {
                        nav.navigate(AboutRoute) { launchSingleTop = true }
                    },
                )
            }
            composable<AboutRoute> { AboutScreen(onNavigateUp = nav::navigateUp) }
        }

        var selectedTabKey by remember { mutableStateOf("home") }
        FloatingTabBar(
            selectedTabKey = selectedTabKey,
            scrollConnection = scrollConnection,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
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
                onClick = {
                    selectedTabKey = "notification"
                    navigateTab(NoticesRoute)
                },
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
