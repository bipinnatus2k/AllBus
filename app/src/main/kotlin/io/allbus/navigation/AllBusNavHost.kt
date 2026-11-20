package io.allbus.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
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
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.feature.about.AboutScreen
import io.allbus.feature.home.AnimatedHomeScreen
import io.allbus.feature.home.FavoriteDetailScreen
import io.allbus.feature.home.HistoryDetailScreen
import io.allbus.feature.home.HomePanel
import io.allbus.feature.home.NearbyStopDetailScreen
import io.allbus.feature.notices.NoticesScreen
import io.allbus.feature.routedetail.RouteDetailScreen
import io.allbus.feature.search.SearchScreen
import io.allbus.feature.settings.SettingsScreen
import io.allbus.feature.stationdetail.StationDetailScreen
import io.allbus.widget.glance.details.WidgetPinner
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.GlobalContext

private val detailNavSpec = tween<IntOffset>(
    durationMillis = 300,
    easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
)

/** 进入详情:从右缘水平划入(右→左);退出详情:向右缘滑出(左→右)。 */
private val detailEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    slideInHorizontally(animationSpec = detailNavSpec) { fullWidth -> fullWidth }
}
private val detailExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    slideOutHorizontally(animationSpec = detailNavSpec) { fullWidth -> -fullWidth / 4 }
}
private val detailPopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
    slideInHorizontally(animationSpec = detailNavSpec) { fullWidth -> -fullWidth / 4 }
}
private val detailPopExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
    slideOutHorizontally(animationSpec = detailNavSpec) { fullWidth -> fullWidth }
}

/** 主导航:type-safe routes + 底栏(搜索/设置/公告/关于);详情目的地统一水平转场。 */
// 路由 DSL:所有目的地集中声明,便于一览导航结构(超长用 @Suppress 精确豁免,惯例同 HomeScreen)
@Suppress("LongMethod")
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

    // 同步清理上一屏顶栏配置:SideEffect 省掉协程分配,且与新屏的 ProvideTopBarConfig 同批应用(父先于子)。
    SideEffect(backStackEntry) { topBarState.clear() }

    CompositionLocalProvider(LocalTopBarState provides topBarState) {
        Scaffold(
            modifier = modifier,
            topBar = {
                // 在顶栏槽位内读取配置:顶栏变化只重组这一槽位。
                // 若在本层读取,配置变化会让下面的 NavHost builder 换新实例 → 重建 NavGraph。
                val topBarConfig = topBarState.config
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
            val navModifier = remember(scrollConnection) { Modifier.nestedScroll(scrollConnection) }
            var selectedTabKey by remember { mutableStateOf("home") }
            Box(modifier = Modifier.padding(padding)) {
                // 共享元素导航:列表行 ↔ 详情行、panel 标题 ↔ 详情标题(docs/architecture.md §12)
                SharedTransitionLayout {
                    NavHost(
                        navController = nav,
                        startDestination = HomeRoute,
                        modifier = navModifier,
                    ) {
                        composable<HomeRoute> {
                            AnimatedHomeScreen(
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
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this,
                            )
                        }
                        composable<FavoriteDetailRoute>(
                            enterTransition = detailEnter,
                            exitTransition = detailExit,
                            popEnterTransition = detailPopEnter,
                            popExitTransition = detailPopExit,
                        ) {
                            FavoriteDetailScreen(
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this,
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
                        composable<HistoryDetailRoute>(
                            enterTransition = detailEnter,
                            exitTransition = detailExit,
                            popEnterTransition = detailPopEnter,
                            popExitTransition = detailPopExit,
                        ) {
                            HistoryDetailScreen(
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this,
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
                        composable<NearbyStopDetailRoute>(
                            enterTransition = detailEnter,
                            exitTransition = detailExit,
                            popEnterTransition = detailPopEnter,
                            popExitTransition = detailPopExit,
                        ) {
                            NearbyStopDetailScreen(
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this,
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
                        composable<RouteDetailRoute>(
                            enterTransition = detailEnter,
                            exitTransition = detailExit,
                            popEnterTransition = detailPopEnter,
                            popExitTransition = detailPopExit,
                        ) {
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
                            enterTransition = detailEnter,
                            exitTransition = detailExit,
                            popEnterTransition = detailPopEnter,
                            popExitTransition = detailPopExit,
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
    }
}
