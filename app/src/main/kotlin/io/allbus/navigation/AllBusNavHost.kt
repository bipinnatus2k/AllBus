package io.allbus.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import io.allbus.R
import io.allbus.core.component.tabbar.AllBusDockBar
import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.designsystem.theme.AllBusLightField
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
import kotlinx.collections.immutable.toImmutableList
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.GlobalContext
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.rememberMochiTabBarScrollBehavior
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.LocalMochiBottomBarInset

/** dock 项键名与顺序(首页/公告/设置/搜索;原 3 常规 Tab + standalone 搜索全部作为普通项,§四 #1)。 */
private val DockTabKeys = listOf("home", "notification", "setting", "search")

/**
 * 主导航入口:type-safe routes + 玻璃 dock;宿主不包 Scaffold,各屏自持顶栏/Scaffold
 * (统一 ContextualTopAppBar 仅用于首页/公告/设置/搜索四个 Tab,其余页面用自己的)。
 *
 * 性能排查:所有目的地转场关闭(Enter/ExitTransition.None,无共享元素/滑动/淡入淡出),
 * 恢复动画前先在此基线上定位卡顿来源(docs/architecture.md §12)。
 *
 * 液态玻璃布线(docs/liquid-glass-migration.md §3.2.3,backdrop 由 MainActivity 的
 * AllBusGlassBackdrop 提供,dock 经 LocalMochiBackdrop.current 取样,禁止自建):
 * - 根 Box 内 NavHost 外层包 mochiBackdropSource(取样来源层),光场 AllBusLightField 画在来源层最底部;
 * - dock 是画在来源之外的兄弟(MochiBackdrop.kt:42「玻璃不能画在来源里面」),MochiTabBar 玻璃胶囊;
 * - dock 滚动收起用 rememberMochiTabBarScrollBehavior,连接挂到 NavHost 的 nestedScroll
 *   (替换原 rememberFloatingTabBarScrollConnection + vendored FloatingTabBar,该目录保留不删);
 * - dock 全高经 LocalMochiBottomBarInset 提供给各屏,统一内容避让(§5.1,mochi 标题骨架自动消费)。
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

    // dock 项:标签走资源,图标 MochiIonicon 描边/实心成对(Ionicons 名经 ionicons-index.txt 实测:四者三画法齐备,§四 #7)
    val homeLabel = stringResource(R.string.nav_home)
    val noticesLabel = stringResource(R.string.nav_notices)
    val settingsLabel = stringResource(R.string.nav_settings)
    val searchLabel = stringResource(R.string.nav_search)
    val dockItems = remember(homeLabel, noticesLabel, settingsLabel, searchLabel) {
        listOf(
            MochiTabItem(
                label = homeLabel,
                icon = { tint -> MochiIonicon(name = "home", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "home", style = MochiIconStyle.Filled, tint = tint) },
            ),
            MochiTabItem(
                label = noticesLabel,
                icon = { tint -> MochiIonicon(name = "notifications", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "notifications", style = MochiIconStyle.Filled, tint = tint) },
            ),
            MochiTabItem(
                label = settingsLabel,
                icon = { tint -> MochiIonicon(name = "settings", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "settings", style = MochiIconStyle.Filled, tint = tint) },
            ),
            MochiTabItem(
                label = searchLabel,
                icon = { tint -> MochiIonicon(name = "search", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "search", style = MochiIconStyle.Filled, tint = tint) },
            ),
        ).toImmutableList()
    }

    var selectedTabKey by remember { mutableStateOf("home") }
    val selectedIndex = DockTabKeys.indexOf(selectedTabKey).coerceAtLeast(0)
    val selectTab: (Int) -> Unit = { index ->
        selectedTabKey = DockTabKeys[index]
        when (index) {
            0 -> navigateTab(HomeRoute)
            1 -> navigateTab(NoticesRoute)
            2 -> navigateTab(SettingsRoute)
            else -> navigateTab(SearchRoute)
        }
    }

    Box(modifier = modifier) {
        val tabScrollBehavior = rememberMochiTabBarScrollBehavior()
        // dock 全高(dock 胶囊 + 底部留白 + 导航栏 inset):mochi 标题骨架经
        // MochiTabScaffoldDefaults.contentBottomPadding() 自动消费,各屏不再手写避让魔法数(§5.1)
        var dockHeightPx by remember { mutableIntStateOf(0) }
        val dockInset = with(LocalDensity.current) { dockHeightPx.toDp() }
        val backdrop = LocalMochiBackdrop.current
        CompositionLocalProvider(LocalMochiBottomBarInset provides dockInset) {
            // 玻璃取样来源层:光场在最底部(玻璃才有可折射的背景)+ NavHost;backdrop 为 null 时是 no-op
            Box(modifier = Modifier.mochiBackdropSource(backdrop)) {
                AllBusLightField()
                NavHost(
                    navController = nav,
                    startDestination = HomeRoute,
                    modifier = remember(tabScrollBehavior) {
                        Modifier.nestedScroll(tabScrollBehavior.nestedScrollConnection)
                    },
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
            }
        }

        // dock 画在来源层之外的兄弟(玻璃不能画在来源里面,MochiBackdrop.kt:42);玻璃开关随主题 bar 材质
        AllBusDockBar(
            selectedIndex = selectedIndex,
            onSelect = selectTab,
            items = dockItems,
            scrollBehavior = tabScrollBehavior,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { dockHeightPx = it.height },
        )
    }
}
