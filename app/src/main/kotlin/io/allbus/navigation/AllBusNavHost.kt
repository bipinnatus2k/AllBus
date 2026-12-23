package io.allbus.navigation

import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import io.allbus.R
import io.allbus.core.component.tabbar.AllBusDockBar
import io.allbus.core.component.tabbar.AllBusDockDefaults
import io.allbus.core.data.SiteId
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.designsystem.theme.AllBusLightField
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.feature.about.AboutScreen
import io.allbus.feature.about.CollectedPersonalInfoScreen
import io.allbus.feature.about.PrivacyPolicyScreen
import io.allbus.feature.about.ThirdPartySdkScreen
import io.allbus.feature.about.ThirdPartySharingScreen
import io.allbus.feature.about.UserAgreementScreen
import io.allbus.feature.alert.AlightAlertArgs
import io.allbus.feature.alert.AlightAlertScreen
import io.allbus.feature.alert.CommuteTaskEditScreen
import io.allbus.feature.alert.CommuteTasksScreen
import io.allbus.feature.home.FavoriteDetailScreen
import io.allbus.feature.home.HOME_WEATHER_SOURCE_KEY
import io.allbus.feature.home.HistoryDetailScreen
import io.allbus.feature.home.HomeScreen
import io.allbus.feature.home.NearbyStopDetailScreen
import io.allbus.feature.home.WeatherScreen
import io.allbus.feature.map.NearbyMapScreen
import io.allbus.feature.map.RouteMapScreen
import io.allbus.feature.map.StationMapScreen
import io.allbus.feature.notices.NoticeDetailScreen
import io.allbus.feature.notices.NoticesScreen
import io.allbus.feature.routedetail.RouteDetailScreen
import io.allbus.feature.search.SearchScreen
import io.allbus.feature.settings.AppearanceSettingsScreen
import io.allbus.feature.settings.NotificationSettingsScreen
import io.allbus.feature.settings.ProfileScreen
import io.allbus.feature.settings.SettingsScreen
import io.allbus.feature.stationdetail.StationDetailScreen
import io.allbus.widget.glance.details.WidgetPinner
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.rememberMochiTabBarScrollBehavior
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.LocalMochiBottomBarInset
import ui.feice.mochi.navigation.LocalMochiNavBackStack
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.mochiPopTo
import ui.feice.mochi.theme.MochiTheme

/**
 * 天气来源转场定时。mochi 0.3.0 没有 reduced-motion 进度钩子，
 * 且系统 animator duration scale=0 的 Compose tween 会直接跳帧，因此用最短 160ms 曲线作为退化值。
 */
@Composable
private fun weatherNavigationSpec() = run {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    if (reducedMotion) {
        MochiNavDefaults.spec(
            open = tween(160),
            close = tween(160),
            openMove = tween(160),
            closeMove = tween(160),
            push = tween(160),
            sourceScrim = Color.Black.copy(alpha = 0.24f),
        )
    } else {
        MochiNavDefaults.spec(
            open = tween(420, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
            close = tween(300, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)),
            openMove = tween(420, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
            closeMove = tween(300, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)),
            push = ui.feice.mochi.anim.MochiMotionTokens.Page,
            sourceScrim = Color.Black.copy(alpha = 0.24f),
        )
    }
}

/** dock 项键名与顺序(首页/公告/我的/搜索;全部作为普通 Tab,§四 #1)。 */
private val DockTabKeys = listOf("home", "notification", "profile", "search")

/**
 * 主导航入口(MochiNavHost + Navigation 3):根路由承载 4 Tab,详情页以 typed [AppRoute] key 压栈/出栈;
 * 宿主不包 Scaffold,各屏自持顶栏/Scaffold。
 *
 * - 路由:见 [AppRoute](@Serializable NavKey);Navigation 3 的 `rememberNavBackStack` 持有并保存返回栈,
 *   MochiNavHost 负责返回栈渲染/预测性返回/转场;天气页 key 带 `mochiSource`,从首页天气卡整卡变形进入。
 * - 每个路由条目一份 ViewModelStore:由 `rememberViewModelStoreNavEntryDecorator` 提供,
 *   被盖住/滑出屏幕的页保留 VM,条目离开返回栈后清理;RouteDetail/StationDetail 等参数经 Koin `parametersOf` 注入。
 * - Tab 切换不压栈:根页内用 SaveableStateHolder 保存各 Tab 状态,切回时恢复;
 *   返回键在非首页 Tab 上先回首页。
 * - 液态玻璃布线(docs/liquid-glass-migration.md §3.2):根级 AllBusGlassBackdrop 提供 backdrop,
 *   光场画在来源层最底部,NavHost 外层包 mochiBackdropSource;dock 是来源层之外的兄弟。
 * - 地图 WebView 安全(工单 19):`MochiNavHost(windowGlass = false)` 不录整页 —— 页面含
 *   `MapWebView` 时被玻璃离屏取样会在 Vulkan 设备崩渲染线程;浮层此后回退到页内来源/纯色。
 *   玻璃任意开启 + 地图同屏的组合本轮不支持:地图页内部用 `MochiMaterialsScope(MochiMaterials())`
 *   实心材质兜底,且根层 `anyGlass == false` 时不包 `mochiBackdropSource`(见 AllBusGlassBackdrop),
 *   默认玻璃关即安全;玻璃开启时地图页仍可能与玻璃栏共存但栏不取样 WebView(材质已关,见地图屏)。
 * - 深链 `allbus://station?stopId=…&routeId=…` / `allbus://commute?taskId=…` /
 *   `allbus://alight?alertId=…`(工单 13)由 MainActivity 传入 [deepLink],消费后回调清空。
 * - 外观设置(v3 工单 03):[backgroundMode]/[ambienceStrength] 透传给根级 [AllBusLightField],
 *   默认值与旧行为一致(AUTO + 50)。
 */
@Composable
fun AllBusNavHost(
    modifier: Modifier = Modifier,
    deepLink: Uri? = null,
    onConsumeDeepLink: () -> Unit = {},
    backgroundMode: BackgroundMode = BackgroundMode.AUTO,
    ambienceStrength: Int = 50,
) {
    val backStack = rememberNavBackStack(AppRoute.Main)
    val context = LocalContext.current
    // 工单 19:「显示地图」开关(默认关)门控三处详情页入口;关时三处均不出现。
    val settingsStore = koinInject<SettingsStore>()
    val mapEnabled by settingsStore.showMapEnabledFlow()
        .collectAsStateWithLifecycle(initialValue = false)
    val alertRules = koinInject<io.allbus.core.alerting.AlertRuleRepository>()
    val saveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit = remember(alertRules) {
        { stopId, routeId, leadMinutes, site ->
            alertRules.save(site = site, stopId = stopId.raw, routeId = routeId.raw, leadMinutes = leadMinutes)
        }
    }

    // 根页选中的 Tab:跨重建保存,与返回栈独立(切 Tab 不压栈)。
    var selectedTabKey by rememberSaveable { mutableStateOf(DockTabKeys.first()) }
    val onSelectTab: (String) -> Unit = { key ->
        selectedTabKey = key
        // 从详情页切 Tab:先清掉详情栈再回到 Tab(与原 popUpTo(Home) 语义一致)
        backStack.mochiPopTo(0)
    }
    val pushRoute: (AppRoute) -> Unit = remember(backStack) {
        { route -> backStack.pushOnce(route) }
    }
    val onNavigateUp: () -> Unit = remember(backStack) {
        { if (backStack.size > 1) backStack.removeLast() }
    }

    // 深链:冷启动 intent / onNewIntent 由 MainActivity 写入;消费一次后清空,避免重组重复 push。
    val currentOnConsumeDeepLink by rememberUpdatedState(onConsumeDeepLink)
    LaunchedEffect(deepLink) {
        val uri = deepLink ?: return@LaunchedEffect
        if (uri.scheme == "allbus" && uri.host == "commute") {
            // 工单 14:通勤推送通知深链 allbus://commute?taskId=<id>;无 taskId 落列表页
            val taskId = uri.getQueryParameter("taskId")?.toLongOrNull()
            backStack.pushOnce(
                if (taskId != null) {
                    AppRoute.CommuteTaskEdit(taskId = taskId)
                } else {
                    AppRoute.CommuteTasks
                },
            )
        }
        if (uri.scheme == "allbus" && uri.host == "alight") {
            // 工单 13:下车提醒通知深链 allbus://alight?alertId=<id>;无 alertId 落默认解析页
            val alertId = uri.getQueryParameter("alertId")?.toLongOrNull()
            backStack.pushOnce(AppRoute.AlightAlert(alertId = alertId))
        }
        if (uri.scheme == "allbus" && uri.host == "station") {
            // 兼容两种写法:path 段(allbus://station/{stopId})与 query(stopId=…)
            val stopId = uri.getQueryParameter("stopId") ?: uri.pathSegments.firstOrNull()
            stopId?.takeIf { it.isNotBlank() }?.let {
                backStack.pushOnce(
                    AppRoute.StationDetail(
                        stopId = it,
                        routeId = uri.getQueryParameter("routeId")?.takeIf { q -> q.isNotBlank() },
                        // 站点归属(docs §10.2);缺省 = 旧通知,落到主站点
                        backendId = uri.getQueryParameter("backendId")?.takeIf { q -> q.isNotBlank() },
                        cityId = uri.getQueryParameter("cityId")?.takeIf { q -> q.isNotBlank() },
                    ),
                )
            }
        }
        currentOnConsumeDeepLink()
    }

    val screenContent: @Composable (AppRoute) -> Unit = { route ->
        AppNavContent(
            route = route,
            selectedTabKey = selectedTabKey,
            onSelectTab = onSelectTab,
            pushRoute = pushRoute,
            onNavigateUp = onNavigateUp,
            saveAlertRule = saveAlertRule,
            context = context,
            mapEnabled = mapEnabled,
        )
    }
    val navEntryProvider = appEntryProvider(screenContent)
    val dockItems = rememberDockItems()
    ScreenChrome(
        modifier = modifier,
        backStack = backStack,
        entryProvider = navEntryProvider,
        selectedTabKey = selectedTabKey,
        onSelectTab = onSelectTab,
        dockItems = dockItems,
        backgroundMode = backgroundMode,
        ambienceStrength = ambienceStrength,
    )
}

/** Navigation 3 条目表:每个 [AppRoute] 具体类型注册到统一的 [AppNavContent] 分派。 */
private fun appEntryProvider(
    content: @Composable (AppRoute) -> Unit,
): (NavKey) -> NavEntry<NavKey> = entryProvider<NavKey> {
    entry<AppRoute.Main> { content(it) }
    entry<AppRoute.RouteDetail> { content(it) }
    entry<AppRoute.StationDetail> { content(it) }
    entry<AppRoute.FavoriteDetail> { content(it) }
    entry<AppRoute.HistoryDetail> { content(it) }
    entry<AppRoute.NearbyDetail> { content(it) }
    entry<AppRoute.RouteMap> { content(it) }
    entry<AppRoute.StationMap> { content(it) }
    entry<AppRoute.NearbyMap> { content(it) }
    entry<AppRoute.Weather> { content(it) }
    entry<AppRoute.NoticeDetail> { content(it) }
    entry<AppRoute.About> { content(it) }
    entry<AppRoute.PrivacyPolicy> { content(it) }
    entry<AppRoute.UserAgreement> { content(it) }
    entry<AppRoute.ThirdPartySharing> { content(it) }
    entry<AppRoute.CollectedPersonalInfo> { content(it) }
    entry<AppRoute.ThirdPartySdk> { content(it) }
    entry<AppRoute.Settings> { content(it) }
    entry<AppRoute.AppearanceSettings> { content(it) }
    entry<AppRoute.NotificationSettings> { content(it) }
    entry<AppRoute.AlightAlert> { content(it) }
    entry<AppRoute.CommuteTasks> { content(it) }
    entry<AppRoute.CommuteTaskEdit> { content(it) }
}

/**
 * 屏幕外壳:玻璃取样来源层(光场 + MochiNavHost)与来源层之外的同级 dock。
 * dock 只在根页(4 Tab)显示;详情页压栈时隐藏,且不再向详情页注入底部 dock 留白,
 * 避免一页出现「详情操作栏 + 首页 dock」两个底栏。
 */
@Composable
private fun ScreenChrome(
    backStack: NavBackStack<NavKey>,
    entryProvider: (NavKey) -> NavEntry<NavKey>,
    selectedTabKey: String,
    onSelectTab: (String) -> Unit,
    dockItems: ImmutableList<MochiTabItem<String>>,
    modifier: Modifier = Modifier,
    backgroundMode: BackgroundMode = BackgroundMode.AUTO,
    ambienceStrength: Int = 50,
) {
    Box(modifier = modifier) {
        // 当前路由是快照状态:push 后立即隐藏 dock,pop 回根页时恢复
        val showDock = backStack.lastOrNull() == AppRoute.Main
        val tabScrollBehavior = rememberMochiTabBarScrollBehavior()
        // dock 全高(dock 胶囊 + 底部留白 + 导航栏 inset):mochi 标题骨架经
        // MochiTabScaffoldDefaults.contentBottomPadding() 自动消费,各屏不再手写避让魔法数(§5.1)
        var dockHeightPx by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        // 首帧先用常量估算(dock 高度固定 + 底部留白 + 导航栏 inset),避免 0 → 实测值造成的
        // 「首帧留白偏小、第二帧跳变」(组合期读 / Layout 写的典型反向写);
        // onSizeChanged 实测值一致时写入同值不触发重组,仅在环境差异时校正一次。
        val navigationBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val estimatedDockInset = AllBusDockDefaults.Height + AllBusDockDefaults.BottomMargin + navigationBarBottom
        val dockInset = if (dockHeightPx > 0) with(density) { dockHeightPx.toDp() } else estimatedDockInset
        val backdrop = LocalMochiBackdrop.current
        // 工单 19:玻璃关闭(默认)时不登记 backdrop 来源——页面含 MapWebView,绝不能把 WebView
        // 录进玻璃离屏层(Vulkan 设备会崩渲染线程);玻璃开启时也需保持 windowGlass=false。
        val sourceModifier = if (MochiTheme.materials.anyGlass) Modifier.mochiBackdropSource(backdrop) else Modifier
        CompositionLocalProvider(LocalMochiBottomBarInset provides if (showDock) dockInset else 0.dp) {
            // 玻璃取样来源层:光场在最底部(玻璃才有可折射的背景)+ MochiNavHost;无玻璃时不录来源。
            Box(modifier = sourceModifier) {
                AllBusLightField(
                    backgroundMode = backgroundMode,
                    ambienceStrength = ambienceStrength,
                )
                MochiNavHost(
                    backStack = backStack,
                    spec = weatherNavigationSpec(),
                    // 工单 19:页面含 MapWebView,禁止整页离屏录给浮层玻璃取样(见函数 KDoc)
                    windowGlass = false,
                    modifier = remember(tabScrollBehavior) {
                        Modifier.nestedScroll(tabScrollBehavior.nestedScrollConnection)
                    },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                        rememberViewModelStoreNavEntryDecorator<NavKey>(),
                    ),
                    entryProvider = entryProvider,
                )
            }
        }

        // dock 画在来源层之外的兄弟(玻璃不能画在来源里面,MochiBackdrop.kt:42);玻璃开关随主题 bar 材质
        if (showDock) {
            AllBusDockBar(
                selected = selectedTabKey,
                onValueChange = onSelectTab,
                items = dockItems,
                scrollBehavior = tabScrollBehavior,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { dockHeightPx = it.height },
            )
        }
    }
}

/** 路由内容:按 [AppRoute] 分派;ViewModelStore 由 Nav3 条目装饰器按条目提供。 */
@Composable
@Suppress("LongMethod") // 路由分派:每新增一屏 +数行,拆分只增加跳转成本(与 SettingsScreen 同口径)
private fun AppNavContent(
    route: AppRoute,
    selectedTabKey: String,
    onSelectTab: (String) -> Unit,
    pushRoute: (AppRoute) -> Unit,
    onNavigateUp: () -> Unit,
    saveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    context: Context,
    mapEnabled: Boolean,
) {
    when (route) {
        AppRoute.Main -> MainTabs(
            selectedTabKey = selectedTabKey,
            onSelectTab = onSelectTab,
            pushRoute = pushRoute,
        )

        is AppRoute.RouteDetail -> RouteDetailScreen(
            mapEnabled = mapEnabled,
            onNavigateStop = { stopId, routeId ->
                pushRoute(
                    AppRoute.StationDetail(
                        stopId = stopId.raw,
                        routeId = routeId.raw,
                        backendId = route.backendId,
                        cityId = route.cityId,
                    ),
                )
            },
            onPinToWidget = { stop, routeId ->
                WidgetPinner.pin(context, stop, routeId, SiteId.of(route.backendId, route.cityId))
            },
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            onNavigateToAlight = { routeId, directionId, stopId, site ->
                pushRoute(
                    AppRoute.AlightAlert(
                        routeId = routeId.raw,
                        directionId = directionId.raw,
                        boardingStopId = stopId.raw,
                        backendId = site?.backendId?.raw,
                        cityId = site?.cityId,
                    ),
                )
            },
            onNavigateToMap = { routeId, directionId, site ->
                pushRoute(
                    AppRoute.RouteMap(
                        routeId = routeId.raw,
                        directionId = directionId.raw,
                        backendId = site?.backendId?.raw ?: route.backendId,
                        cityId = site?.cityId ?: route.cityId,
                    ),
                )
            },
            viewModel = koinViewModel { parametersOf(route.routeId, route.backendId, route.cityId) },
        )

        is AppRoute.StationDetail -> StationDetailScreen(
            mapEnabled = mapEnabled,
            onNavigateToMap = {
                pushRoute(
                    AppRoute.StationMap(
                        stopId = route.stopId,
                        routeId = route.routeId,
                        backendId = route.backendId,
                        cityId = route.cityId,
                    ),
                )
            },
            viewModel = koinViewModel {
                parametersOf(route.stopId, route.routeId, route.backendId, route.cityId)
            },
            onPinToWidget = { stop, routeId ->
                WidgetPinner.pin(context, stop, routeId, SiteId.of(route.backendId, route.cityId))
            },
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            onNavigateRoute = { routeId ->
                pushRoute(
                    AppRoute.RouteDetail(
                        routeId = routeId.raw,
                        backendId = route.backendId,
                        cityId = route.cityId,
                    ),
                )
            },
        )

        AppRoute.FavoriteDetail -> FavoriteDetailScreen(
            // 条目自带站点(聚合展示规则 3:按条目自己的站点打开);旧行 → 主站点
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            viewModel = koinViewModel(),
            // 空态「去搜索」:回根页并切搜索 Tab(onSelectTab 本身会 popTo 根)
            onGoSearch = { onSelectTab("search") },
        )

        AppRoute.HistoryDetail -> HistoryDetailScreen(
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            viewModel = koinViewModel(),
        )

        is AppRoute.NearbyDetail -> NearbyStopDetailScreen(
            mapEnabled = mapEnabled,
            onNavigateToNearbyMap = { pushRoute(AppRoute.NearbyMap) },
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            viewModel = koinViewModel(),
        )

        // 工单 19:地图三屏(WebView 页,实心材质自绘,见 feature:map)+ 公告/关于/天气。
        is AppRoute.RouteMap,
        is AppRoute.StationMap,
        AppRoute.NearbyMap,
        is AppRoute.NoticeDetail,
        AppRoute.About,
        AppRoute.PrivacyPolicy,
        AppRoute.UserAgreement,
        AppRoute.ThirdPartySharing,
        AppRoute.CollectedPersonalInfo,
        AppRoute.ThirdPartySdk,
        is AppRoute.Weather,
        -> SecondaryRouteContent(
            route = route,
            pushRoute = pushRoute,
            onNavigateUp = onNavigateUp,
            saveAlertRule = saveAlertRule,
        )

        // 设置域路由(工单 04/13/14):拆到独立函数,避免本分派函数过长。
        else -> SettingsRouteContent(
            route = route,
            pushRoute = pushRoute,
            onNavigateUp = onNavigateUp,
        )
    }
}

/** 地图三屏、公告详情、关于与法律文档、天气等次要路由。 */
@Composable
private fun SecondaryRouteContent(
    route: AppRoute,
    pushRoute: (AppRoute) -> Unit,
    onNavigateUp: () -> Unit,
    saveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
) {
    when (route) {
        is AppRoute.RouteMap -> RouteMapScreen(
            viewModel = koinViewModel {
                parametersOf(route.routeId, route.directionId, route.backendId, route.cityId)
            },
            onNavigateUp = onNavigateUp,
            onSaveAlertRule = saveAlertRule,
        )

        is AppRoute.StationMap -> StationMapScreen(
            viewModel = koinViewModel {
                parametersOf(route.stopId, route.routeId, route.backendId, route.cityId)
            },
            onNavigateUp = onNavigateUp,
            onSaveAlertRule = saveAlertRule,
            onOpenRoute = { routeId ->
                pushRoute(
                    AppRoute.RouteDetail(
                        routeId = routeId.raw,
                        backendId = route.backendId,
                        cityId = route.cityId,
                    ),
                )
            },
        )

        AppRoute.NearbyMap -> NearbyMapScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
        )

        is AppRoute.NoticeDetail -> NoticeDetailScreen(
            viewModel = koinViewModel { parametersOf(route.noticeId) },
            onNavigateUp = onNavigateUp,
        )

        AppRoute.About -> AboutScreen(
            onNavigateUp = onNavigateUp,
            onNavigateToPrivacyPolicy = { pushRoute(AppRoute.PrivacyPolicy) },
            onNavigateToUserAgreement = { pushRoute(AppRoute.UserAgreement) },
            onNavigateToThirdPartySharing = { pushRoute(AppRoute.ThirdPartySharing) },
            onNavigateToCollectedPersonalInfo = { pushRoute(AppRoute.CollectedPersonalInfo) },
            onNavigateToThirdPartySdk = { pushRoute(AppRoute.ThirdPartySdk) },
        )

        AppRoute.PrivacyPolicy -> PrivacyPolicyScreen(onNavigateUp = onNavigateUp)

        AppRoute.UserAgreement -> UserAgreementScreen(onNavigateUp = onNavigateUp)

        AppRoute.ThirdPartySharing -> ThirdPartySharingScreen(onNavigateUp = onNavigateUp)

        AppRoute.CollectedPersonalInfo -> CollectedPersonalInfoScreen(onNavigateUp = onNavigateUp)

        AppRoute.ThirdPartySdk -> ThirdPartySdkScreen(onNavigateUp = onNavigateUp)

        is AppRoute.Weather -> WeatherScreen(onNavigateUp = onNavigateUp)

        else -> Unit
    }
}

/** 设置域路由:设置主页、外观设置、通知设置、下车提醒、通勤任务。 */
@Composable
private fun SettingsRouteContent(
    route: AppRoute,
    pushRoute: (AppRoute) -> Unit,
    onNavigateUp: () -> Unit,
) {
    when (route) {
        AppRoute.Settings -> SettingsScreen(
            viewModel = koinViewModel(),
            onNavigateToAbout = { pushRoute(AppRoute.About) },
            onNavigateToAppearance = { pushRoute(AppRoute.AppearanceSettings) },
            onNavigateToNotification = { pushRoute(AppRoute.NotificationSettings) },
            onNavigateToAlightAlert = { pushRoute(AppRoute.AlightAlert()) },
            onNavigateToCommuteTasks = { pushRoute(AppRoute.CommuteTasks) },
            onNavigateUp = onNavigateUp,
        )

        AppRoute.AppearanceSettings -> AppearanceSettingsScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
        )

        AppRoute.NotificationSettings -> NotificationSettingsScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
        )

        // 工单 13:下车提醒页真屏(创建上下文 / 已有提醒 / 设置页默认解析)
        is AppRoute.AlightAlert -> AlightAlertScreen(
            viewModel = koinViewModel {
                parametersOf(
                    AlightAlertArgs(
                        alertId = route.alertId,
                        routeId = route.routeId,
                        directionId = route.directionId,
                        vehicleId = route.vehicleId,
                        boardingStopId = route.boardingStopId,
                        backendId = route.backendId,
                        cityId = route.cityId,
                    ),
                )
            },
            onNavigateUp = onNavigateUp,
        )

        // 工单 14:定时通勤推送列表页 / 编辑页真屏
        AppRoute.CommuteTasks -> CommuteTasksScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
            onOpenTask = { taskId -> pushRoute(AppRoute.CommuteTaskEdit(taskId = taskId)) },
            onCreateTask = { pushRoute(AppRoute.CommuteTaskEdit()) },
        )

        is AppRoute.CommuteTaskEdit -> CommuteTaskEditScreen(
            viewModel = koinViewModel { parametersOf(route.taskId) },
            onNavigateUp = onNavigateUp,
        )

        else -> Unit
    }
}

/** 面板详情的线路跳转回调(工单 02:条目自带站点;null site = 旧行 → 按主站点解析)。 */
private fun openRoute(pushRoute: (AppRoute) -> Unit): (String, String, SiteId?) -> Unit =
    { id, _, site ->
        pushRoute(
            AppRoute.RouteDetail(
                routeId = id,
                backendId = site?.backendId?.raw,
                cityId = site?.cityId,
            ),
        )
    }

/** 面板详情的站点跳转回调(同上)。 */
private fun openStop(pushRoute: (AppRoute) -> Unit): (String, SiteId?) -> Unit =
    { id, site ->
        pushRoute(
            AppRoute.StationDetail(
                stopId = id,
                backendId = site?.backendId?.raw,
                cityId = site?.cityId,
            ),
        )
    }

/**
 * 根页内 4 个 Tab:不压返回栈,用 [rememberSaveableStateHolder] 分别保存各 Tab
 * 的 rememberSaveable/滚动状态;切回时恢复。返回键在非首页 Tab 上先回首页
 * (栈可弹时由 MochiNavHost 接管,本处理器禁用)。
 */
@Composable
private fun MainTabs(
    selectedTabKey: String,
    onSelectTab: (String) -> Unit,
    pushRoute: (AppRoute) -> Unit,
) {
    val tabStateHolder = rememberSaveableStateHolder()
    val backStack = LocalMochiNavBackStack.current
    val canPop = backStack != null && backStack.size > 1
    BackHandler(enabled = !canPop && selectedTabKey != DockTabKeys.first()) {
        onSelectTab(DockTabKeys.first())
    }
    tabStateHolder.SaveableStateProvider(selectedTabKey) {
        when (selectedTabKey) {
            "notification" -> NoticesScreen(
                viewModel = koinViewModel(),
                // 点击公告卡先 markRead（09 已在 NoticesScreen 内做），再压栈公告详情
                onOpenNotice = { notice -> pushRoute(AppRoute.NoticeDetail(notice.id)) },
            )
            "profile" -> ProfileScreen(
                viewModel = koinViewModel(),
                onNavigateToFavorites = { pushRoute(AppRoute.FavoriteDetail) },
                onNavigateToNotificationSettings = { pushRoute(AppRoute.NotificationSettings) },
                onNavigateToHistory = { pushRoute(AppRoute.HistoryDetail) },
                onNavigateToSettings = { pushRoute(AppRoute.Settings) },
            )

            "search" -> SearchScreen(
                // 搜索结果带 site:跳到该后端/城市的详情,而不是主站点(docs §9.1)
                onNavigateRoute = { site, route ->
                    pushRoute(
                        AppRoute.RouteDetail(
                            routeId = route.id.raw,
                            backendId = site.backendId.raw,
                            cityId = site.cityId,
                        ),
                    )
                },
                onNavigateStop = { site, stopId ->
                    pushRoute(
                        AppRoute.StationDetail(
                            stopId = stopId,
                            backendId = site.backendId.raw,
                            cityId = site.cityId,
                        ),
                    )
                },
                viewModel = koinViewModel(),
            )

            else -> HomeScreen(
                // 条目自带站点(工单 02:跳转带站点,旧行 site=null → 按主站点解析)
                onNavigateRoute = openRoute(pushRoute),
                onNavigateStop = openStop(pushRoute),
                // 附近扇出带 site:跳到该后端/城市的站点详情(docs multi-backend.md §9.1)
                onNavigateNearbyStop = { site, id ->
                    pushRoute(
                        AppRoute.StationDetail(
                            stopId = id,
                            backendId = site.backendId.raw,
                            cityId = site.cityId,
                        ),
                    )
                },
                // 工单 06:出行面板「详情」进关注详情,附近面板「详情」进附近详情,天气卡进全屏天气页
                onOpenFavorites = { pushRoute(AppRoute.FavoriteDetail) },
                onOpenNearbyDetail = { pushRoute(AppRoute.NearbyDetail) },
                onOpenWeather = {
                    pushRoute(AppRoute.Weather(mochiSource = HOME_WEATHER_SOURCE_KEY))
                },
                // 空态「去搜索线路」切到搜索 Tab(与底部 dock 相同的 Tab 切换语义)
                onGoSearch = { onSelectTab("search") },
                viewModel = koinViewModel(),
            )
        }
    }
}

/** dock 项:标签走资源,图标 MochiIonicon 描边/实心成对(§四 #7)。 */
@Composable
private fun rememberDockItems(): ImmutableList<MochiTabItem<String>> {
    val homeLabel = stringResource(R.string.nav_home)
    val noticesLabel = stringResource(R.string.nav_notices)
    val profileLabel = stringResource(R.string.nav_profile)
    val searchLabel = stringResource(R.string.nav_search)
    return remember(homeLabel, noticesLabel, profileLabel, searchLabel) {
        listOf(
            MochiTabItem(
                value = DockTabKeys[0],
                label = homeLabel,
                icon = { tint -> MochiIonicon(name = "home", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "home", style = MochiIconStyle.Filled, tint = tint) },
            ),
            MochiTabItem(
                value = DockTabKeys[1],
                label = noticesLabel,
                icon = { tint -> MochiIonicon(name = "notifications", tint = tint) },
                selectedIcon = { tint ->
                    MochiIonicon(name = "notifications", style = MochiIconStyle.Filled, tint = tint)
                },
            ),
            MochiTabItem(
                value = DockTabKeys[2],
                label = profileLabel,
                icon = { tint -> MochiIonicon(name = "person", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "person", style = MochiIconStyle.Filled, tint = tint) },
            ),
            MochiTabItem(
                value = DockTabKeys[3],
                label = searchLabel,
                icon = { tint -> MochiIonicon(name = "search", tint = tint) },
                selectedIcon = { tint -> MochiIonicon(name = "search", style = MochiIconStyle.Filled, tint = tint) },
            ),
        ).toImmutableList()
    }
}

/** 同路由不重复压栈(替代 launchSingleTop)。 */
private fun NavBackStack<NavKey>.pushOnce(route: AppRoute) {
    if (lastOrNull() != route) add(route)
}
