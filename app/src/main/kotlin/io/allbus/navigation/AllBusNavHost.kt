package io.allbus.navigation

import android.content.Context
import android.net.Uri
import android.provider.Settings
import android.util.Log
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
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreProvider
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import io.allbus.R
import io.allbus.core.component.tabbar.AllBusDockBar
import io.allbus.core.component.tabbar.AllBusDockDefaults
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.data.toResolution
import io.allbus.core.datastore.SettingsStore
import io.allbus.core.designsystem.theme.AllBusLightField
import io.allbus.core.model.BackgroundMode
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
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
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavEntriesHost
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

/** 四个 Tab(每 Tab 一栈;顺序即 dock 顺序,HOME 为默认栈)。 */
private enum class AppTab(val root: AppRoute) {
    HOME(AppRoute.HomeRoot),
    NOTIFICATION(AppRoute.NoticesRoot),
    PROFILE(AppRoute.ProfileRoot),
    SEARCH(AppRoute.SearchRoot),
}

/** 一栈的常驻三件套:返回栈 + 本栈装饰器 + 本栈 ViewModelStore 提供者(非活动栈整帧不组合)。 */
private class TabNavState(
    val stack: NavBackStack<NavKey>,
    val decorators: List<androidx.navigation3.runtime.NavEntryDecorator<NavKey>>,
)

/**
 * 主导航入口:四栈多栈模型(Navigation 3 typed [AppRoute] key)。
 *
 * - 每 Tab 一栈([AppTab]),根分别为 HomeRoot/NoticesRoot/ProfileRoot/SearchRoot;只有活动栈的
 *   条目喂给 [MochiNavEntriesHost],非活动栈整帧不组合——decorator 的 onPop 依赖「离屏合成」触发,
 *   非活动条目若被组合一次再摘走会被误判 pop 而清状态,故四个 `rememberDecoratedNavEntries`
 *   只取活动栈那一份的结果(其余三栈每帧照常计算,但不广播给宿主;计算本身不组合内容)。
 * - 每栈独立装饰器实例与 ViewModelStore 提供者(key = Tab 名):同类页在不同栈互不共享 VM 域,
 *   同栈同目的地二次入栈靠路由自带的 instanceId 破等值,不再串台。
 * - 返回语义:活动栈内 pop → 栈根时非 HOME 栈切回 HOME → HOME 栈根交给系统退出(见 onCrossStackBack)。
 * - 宿主不包 Scaffold,各屏自持顶栏/Scaffold;深链在入口一次解析成强类型键(见 [resolveDeepLink])。
 * - 液态玻璃布线(docs/liquid-glass-migration.md §3.2):根级 AllBusGlassBackdrop 提供 backdrop,
 *   光场画在来源层最底部,宿主外层包 mochiBackdropSource;dock 是来源层之外的兄弟。
 * - 地图 WebView 安全(工单 19):`MochiNavEntriesHost(windowGlass = false)` 不录整页 —— 页面含
 *   `MapWebView` 时被玻璃离屏取样会在 Vulkan 设备崩渲染线程;浮层此后回退到页内来源/纯色。
 *   玻璃任意开启 + 地图同屏的组合本轮不支持:地图页内部用 `MochiMaterialsScope(MochiMaterials())`
 *   实心材质兜底,且根层 `anyGlass == false` 时不包 `mochiBackdropSource`(见 AllBusGlassBackdrop),
 *   默认玻璃关即安全;玻璃开启时地图页仍可能与玻璃栏共存但栏不取样 WebView(材质已关,见地图屏)。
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
    val context = LocalContext.current
    // 工单 19:「显示地图」开关(默认关)门控三处详情页入口;关时三处均不出现。
    val settingsStore = koinInject<SettingsStore>()
    val mapEnabled by settingsStore.showMapEnabledFlow()
        .collectAsStateWithLifecycle(initialValue = false)
    val alertRules = koinInject<io.allbus.core.alerting.AlertRuleRepository>()
    val saveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit =
        { stopId, routeId, leadMinutes, site ->
            alertRules.save(site = site, stopId = stopId.raw, routeId = routeId.raw, leadMinutes = leadMinutes)
        }

    val tabStates = rememberTabStates()

    // 当前活动 Tab:以名称跨重建保存(枚举本身不可序列化进 Bundle);切 Tab 只换活动栈,不清任何栈。
    var activeTabName by rememberSaveable { mutableStateOf(AppTab.HOME.name) }
    val activeTab = AppTab.valueOf(activeTabName)
    val activeState = tabStates.getValue(activeTab)

    val screenContent: @Composable (AppRoute) -> Unit = { route ->
        AppNavContent(
            route = route,
            pushRoute = { dest -> activeState.stack.add(dest) },
            pushToProfile = { dest ->
                activeTabName = AppTab.PROFILE.name
                tabStates.getValue(AppTab.PROFILE).stack.add(dest)
            },
            onSelectTab = { tab -> activeTabName = tab.name },
            onNavigateUp = { if (activeState.stack.size > 1) activeState.stack.removeLast() },
            saveAlertRule = saveAlertRule,
            context = context,
            mapEnabled = mapEnabled,
        )
    }
    val navEntryProvider = appEntryProvider(screenContent)

    // 四栈条目每帧计算(只建条目表不组合内容);只把活动栈那份喂给宿主。
    val homeEntries = rememberDecoratedNavEntries(
        tabStates.getValue(AppTab.HOME).stack,
        tabStates.getValue(AppTab.HOME).decorators,
        navEntryProvider,
    )
    val noticesEntries = rememberDecoratedNavEntries(
        tabStates.getValue(AppTab.NOTIFICATION).stack,
        tabStates.getValue(AppTab.NOTIFICATION).decorators,
        navEntryProvider,
    )
    val profileEntries = rememberDecoratedNavEntries(
        tabStates.getValue(AppTab.PROFILE).stack,
        tabStates.getValue(AppTab.PROFILE).decorators,
        navEntryProvider,
    )
    val searchEntries = rememberDecoratedNavEntries(
        tabStates.getValue(AppTab.SEARCH).stack,
        tabStates.getValue(AppTab.SEARCH).decorators,
        navEntryProvider,
    )
    val activeEntries = when (activeTab) {
        AppTab.HOME -> homeEntries
        AppTab.NOTIFICATION -> noticesEntries
        AppTab.PROFILE -> profileEntries
        AppTab.SEARCH -> searchEntries
    }

    // 深链:冷启动 intent / onNewIntent 由 MainActivity 写入;入口一次解析,消费后清空避免重复落栈。
    val currentOnConsumeDeepLink by rememberUpdatedState(onConsumeDeepLink)
    LaunchedEffect(deepLink) {
        val uri = deepLink ?: return@LaunchedEffect
        when (val landing = resolveDeepLink(uri)) {
            is DeepLinkLanding.FixedTab -> {
                activeTabName = landing.tab.name
                tabStates.getValue(landing.tab).stack.add(landing.route)
            }

            is DeepLinkLanding.CurrentTab -> activeState.stack.add(landing.route)
            DeepLinkLanding.Ignored -> Log.w("AllBusNavHost", "未登记的深链已忽略:${uri.scheme}://${uri.host}")
        }
        currentOnConsumeDeepLink()
    }

    ScreenChrome(
        modifier = modifier,
        stack = activeState.stack,
        entries = activeEntries,
        onCrossStackBack = {
            if (activeTab != AppTab.HOME) {
                activeTabName = AppTab.HOME.name
                true
            } else {
                false
            }
        },
        selectedTab = activeTab,
        onSelectTab = { tab -> activeTabName = tab.name },
        dockItems = dockItems(),
        backgroundMode = backgroundMode,
        ambienceStrength = ambienceStrength,
    )
}

/**
 * 四栈常驻表:每栈一份返回栈 + 本栈装饰器 + 本栈 ViewModelStore 提供者(key = Tab 名);
 * 根键跨重建恢复。装配后立即校验不变式——每栈非空且栈根即该 Tab 的根键,
 * 进程重建恢复损坏时在此失败,不静默继续。
 */
@Composable
private fun rememberTabStates(): Map<AppTab, TabNavState> {
    val states = mapOf(
        AppTab.HOME to TabNavState(
            rememberNavBackStack(AppRoute.HomeRoot),
            listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator(
                    rememberViewModelStoreProvider(key = AppTab.HOME.name),
                ),
            ),
        ),
        AppTab.NOTIFICATION to TabNavState(
            rememberNavBackStack(AppRoute.NoticesRoot),
            listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator(
                    rememberViewModelStoreProvider(key = AppTab.NOTIFICATION.name),
                ),
            ),
        ),
        AppTab.PROFILE to TabNavState(
            rememberNavBackStack(AppRoute.ProfileRoot),
            listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator(
                    rememberViewModelStoreProvider(key = AppTab.PROFILE.name),
                ),
            ),
        ),
        AppTab.SEARCH to TabNavState(
            rememberNavBackStack(AppRoute.SearchRoot),
            listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator(
                    rememberViewModelStoreProvider(key = AppTab.SEARCH.name),
                ),
            ),
        ),
    )
    for ((tab, state) in states) {
        check(state.stack.isNotEmpty() && state.stack.first() == tab.root) {
            "Tab $tab 返回栈根损坏:${state.stack.firstOrNull()}"
        }
    }
    return states
}

/** 深链落点(入口解析的强类型出口):固定栈、当前栈、忽略三态,不用可空二元组冒充状态。 */
private sealed interface DeepLinkLanding {
    data class FixedTab(val tab: AppTab, val route: AppRoute) : DeepLinkLanding
    data class CurrentTab(val route: AppRoute) : DeepLinkLanding
    data object Ignored : DeepLinkLanding
}

/**
 * 深链入口解析(唯一解析点):allbus://station → 首页栈、allbus://commute → 我的栈、
 * allbus://alight → 当前栈。未登记 scheme/host 或 station 缺 stopId 时返回 [DeepLinkLanding.Ignored]
 * 并由调用方打显式日志(合法的外部输入防御收敛在此一处,入口外不再传播判空)。
 * 站点归属缺省落 [SiteResolution.Primary]。
 */
private fun resolveDeepLink(uri: Uri): DeepLinkLanding {
    if (uri.scheme != "allbus") return DeepLinkLanding.Ignored
    return when (uri.host) {
        "commute" -> {
            // 工单 14:通勤推送通知深链 allbus://commute?taskId=<id>;无 taskId 落列表页
            val taskId = uri.getQueryParameter("taskId")?.toLongOrNull()
            DeepLinkLanding.FixedTab(
                AppTab.PROFILE,
                if (taskId != null) AppRoute.SettingsDomain.CommuteTaskEdit(taskId) else AppRoute.SettingsDomain.CommuteTasks(),
            )
        }

        "alight" -> {
            // 工单 13:下车提醒通知深链 allbus://alight?alertId=<id>;无 alertId 落默认解析页
            DeepLinkLanding.CurrentTab(
                AppRoute.SettingsDomain.AlightAlert(alertId = uri.getQueryParameter("alertId")?.toLongOrNull()),
            )
        }

        "station" -> {
            // 兼容两种写法:path 段(allbus://station/{stopId})与 query(stopId=…)
            val stopId = uri.getQueryParameter("stopId") ?: uri.pathSegments.firstOrNull()
            val stop = stopId?.takeIf(String::isNotBlank) ?: return DeepLinkLanding.Ignored
            DeepLinkLanding.FixedTab(
                AppTab.HOME,
                AppRoute.StationDetail(
                    stopId = StopId(stop),
                    routeId = uri.getQueryParameter("routeId")
                        ?.takeIf(String::isNotBlank)?.let(::RouteId),
                    // 站点归属(docs §10.2);缺省 = 旧通知,落到主站点
                    site = SiteResolution.of(
                        uri.getQueryParameter("backendId")?.takeIf(String::isNotBlank),
                        uri.getQueryParameter("cityId")?.takeIf(String::isNotBlank),
                    ),
                ),
            )
        }

        else -> DeepLinkLanding.Ignored
    }
}

/** Navigation 3 条目表:每个 [AppRoute] 具体类型注册到统一的 [AppNavContent] 分派。 */
private fun appEntryProvider(
    content: @Composable (AppRoute) -> Unit,
): (NavKey) -> androidx.navigation3.runtime.NavEntry<NavKey> = entryProvider<NavKey> {
    entry<AppRoute.HomeRoot> { content(it) }
    entry<AppRoute.NoticesRoot> { content(it) }
    entry<AppRoute.ProfileRoot> { content(it) }
    entry<AppRoute.SearchRoot> { content(it) }
    entry<AppRoute.RouteDetail> { content(it) }
    entry<AppRoute.StationDetail> { content(it) }
    entry<AppRoute.FavoriteDetail> { content(it) }
    entry<AppRoute.HistoryDetail> { content(it) }
    entry<AppRoute.NearbyDetail> { content(it) }
    entry<AppRoute.Secondary.RouteMap> { content(it) }
    entry<AppRoute.Secondary.StationMap> { content(it) }
    entry<AppRoute.Secondary.NearbyMap> { content(it) }
    entry<AppRoute.Secondary.Weather> { content(it) }
    entry<AppRoute.Secondary.NoticeDetail> { content(it) }
    entry<AppRoute.Secondary.About> { content(it) }
    entry<AppRoute.Secondary.PrivacyPolicy> { content(it) }
    entry<AppRoute.Secondary.UserAgreement> { content(it) }
    entry<AppRoute.Secondary.ThirdPartySharing> { content(it) }
    entry<AppRoute.Secondary.CollectedPersonalInfo> { content(it) }
    entry<AppRoute.Secondary.ThirdPartySdk> { content(it) }
    entry<AppRoute.SettingsDomain.Settings> { content(it) }
    entry<AppRoute.SettingsDomain.AppearanceSettings> { content(it) }
    entry<AppRoute.SettingsDomain.NotificationSettings> { content(it) }
    entry<AppRoute.SettingsDomain.AlightAlert> { content(it) }
    entry<AppRoute.SettingsDomain.CommuteTasks> { content(it) }
    entry<AppRoute.SettingsDomain.CommuteTaskEdit> { content(it) }
}

/**
 * 屏幕外壳:玻璃取样来源层(光场 + 导航宿主)与来源层之外的同级 dock。
 * dock 只在当前栈根页显示;详情页压栈时隐藏,且不再向详情页注入底部 dock 留白,
 * 避免一页出现「详情操作栏 + 首页 dock」两个底栏。
 */
@Composable
private fun ScreenChrome(
    stack: NavBackStack<NavKey>,
    entries: List<androidx.navigation3.runtime.NavEntry<NavKey>>,
    onCrossStackBack: () -> Boolean,
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    dockItems: ImmutableList<MochiTabItem<AppTab>>,
    modifier: Modifier = Modifier,
    backgroundMode: BackgroundMode = BackgroundMode.AUTO,
    ambienceStrength: Int = 50,
) {
    Box(modifier = modifier) {
        // 当前路由是快照状态:压栈后立即隐藏 dock,pop 回根页时恢复
        val showDock = stack.size == 1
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
        // 工单 19 玻璃契约(启动期断言):地图 WebView 页绝不能被整页离屏录进玻璃取样层(Vulkan 崩渲染线程)。
        // 本宿主恒传 windowGlass=false(见下方调用);任一路径改开整页玻璃即在此 fail-fast,不留到真机崩溃。
        val windowGlass = false
        check(
            !windowGlass || stack.none {
                it is AppRoute.Secondary.RouteMap ||
                    it is AppRoute.Secondary.StationMap ||
                    it is AppRoute.Secondary.NearbyMap
            },
        ) {
            "地图 WebView 页与整页玻璃取样不可共存(windowGlass 必须为 false)"
        }
        // 玻璃关闭(默认)时不登记 backdrop 来源——页面含 MapWebView,绝不能把 WebView
        // 录进玻璃离屏层(Vulkan 设备会崩渲染线程);玻璃开启时也需保持 windowGlass=false。
        val sourceModifier = if (MochiTheme.materials.anyGlass) Modifier.mochiBackdropSource(backdrop) else Modifier
        CompositionLocalProvider(LocalMochiBottomBarInset provides if (showDock) dockInset else 0.dp) {
            // 玻璃取样来源层:光场在最底部(玻璃才有可折射的背景)+ 导航宿主;无玻璃时不录来源。
            Box(modifier = sourceModifier) {
                AllBusLightField(
                    backgroundMode = backgroundMode,
                    ambienceStrength = ambienceStrength,
                )
                MochiNavEntriesHost(
                    entries = entries,
                    stack = stack,
                    spec = weatherNavigationSpec(),
                    // 工单 19:页面含 MapWebView,禁止整页离屏录给浮层玻璃取样(见函数 KDoc 与上方断言)
                    windowGlass = windowGlass,
                    onCrossStackBack = onCrossStackBack,
                    modifier = Modifier.nestedScroll(tabScrollBehavior.nestedScrollConnection),
                )
            }
        }

        // dock 画在来源层之外的兄弟(玻璃不能画在来源里面,MochiBackdrop.kt:42);玻璃开关随主题 bar 材质
        if (showDock) {
            AllBusDockBar(
                selected = selectedTab,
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

/** 路由内容:按 [AppRoute] 穷尽分派(无 else 兜底:新增目的地必须在此显式接线,编译期即报错)。 */
@Composable
@Suppress("LongMethod") // 路由分派:每新增一屏 +数行,拆分只增加跳转成本(与 SettingsScreen 同口径)
private fun AppNavContent(
    route: AppRoute,
    pushRoute: (AppRoute) -> Unit,
    pushToProfile: (AppRoute) -> Unit,
    onSelectTab: (AppTab) -> Unit,
    onNavigateUp: () -> Unit,
    saveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
    context: Context,
    mapEnabled: Boolean,
) {
    when (route) {
        AppRoute.HomeRoot -> HomeScreen(
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onNavigateNearbyStop = { site, id ->
                pushRoute(
                    AppRoute.StationDetail(
                        stopId = StopId(id),
                        site = site.toResolution(),
                    ),
                )
            },
            onOpenFavorites = { pushRoute(AppRoute.FavoriteDetail()) },
            onOpenNearbyDetail = { pushRoute(AppRoute.NearbyDetail()) },
            onOpenWeather = { pushRoute(AppRoute.Secondary.Weather(mochiSource = HOME_WEATHER_SOURCE_KEY)) },
            onGoSearch = { onSelectTab(AppTab.SEARCH) },
            viewModel = koinViewModel(),
        )

        AppRoute.NoticesRoot -> NoticesScreen(
            viewModel = koinViewModel(),
            // 点击公告卡先 markRead(已在 NoticesScreen 内做),再压栈公告详情
            onOpenNotice = { notice -> pushRoute(AppRoute.Secondary.NoticeDetail(notice.id)) },
        )

        AppRoute.ProfileRoot -> ProfileScreen(
            viewModel = koinViewModel(),
            onNavigateToFavorites = { pushRoute(AppRoute.FavoriteDetail()) },
            onNavigateToNotificationSettings = { pushRoute(AppRoute.SettingsDomain.NotificationSettings) },
            onNavigateToHistory = { pushRoute(AppRoute.HistoryDetail()) },
            onNavigateToSettings = { pushRoute(AppRoute.SettingsDomain.Settings) },
        )

        AppRoute.SearchRoot -> SearchScreen(
            // 搜索结果带 site:跳到该后端/城市的详情,而不是主站点(docs §9.1)
            onNavigateRoute = { site, route ->
                pushRoute(
                    AppRoute.RouteDetail(
                        routeId = route.id,
                        site = site.toResolution(),
                    ),
                )
            },
            onNavigateStop = { site, stopId ->
                pushRoute(
                    AppRoute.StationDetail(
                        stopId = StopId(stopId),
                        site = site.toResolution(),
                    ),
                )
            },
            viewModel = koinViewModel(),
        )

        is AppRoute.RouteDetail -> RouteDetailScreen(
            mapEnabled = mapEnabled,
            onNavigateStop = { stopId, routeId ->
                pushRoute(
                    AppRoute.StationDetail(
                        stopId = stopId,
                        routeId = routeId,
                        site = route.site,
                    ),
                )
            },
            onPinToWidget = { stop: StopSummary, routeId: String? ->
                WidgetPinner.pin(
                    context,
                    stop,
                    routeId,
                    (route.site as? SiteResolution.Resolved)?.site,
                )
            },
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            onNavigateToAlight = { routeId, directionId, stopId, site ->
                pushRoute(
                    AppRoute.SettingsDomain.AlightAlert(
                        routeId = routeId,
                        directionId = directionId,
                        boardingStopId = stopId,
                        site = site.toResolution(),
                    ),
                )
            },
            onNavigateToMap = { routeId, directionId, site ->
                pushRoute(
                    AppRoute.Secondary.RouteMap(
                        routeId = routeId,
                        directionId = directionId,
                        site = site.toResolution(),
                    ),
                )
            },
            viewModel = koinViewModel { parametersOf(route.routeId, route.site) },
        )

        is AppRoute.StationDetail -> StationDetailScreen(
            mapEnabled = mapEnabled,
            onNavigateToMap = {
                pushRoute(
                    AppRoute.Secondary.StationMap(
                        stopId = route.stopId,
                        routeId = route.routeId,
                        site = route.site,
                    ),
                )
            },
            viewModel = koinViewModel {
                parametersOf(route.stopId, route.routeId, route.site)
            },
            onPinToWidget = { stop: StopSummary, routeId: String? ->
                WidgetPinner.pin(
                    context,
                    stop,
                    routeId,
                    (route.site as? SiteResolution.Resolved)?.site,
                )
            },
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            onNavigateRoute = { routeId ->
                pushRoute(
                    AppRoute.RouteDetail(
                        routeId = routeId,
                        site = route.site,
                    ),
                )
            },
        )

        is AppRoute.FavoriteDetail -> FavoriteDetailScreen(
            // 条目自带站点(聚合展示规则 3:按条目自己的站点打开);旧行 → 主站点
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            viewModel = koinViewModel(),
            // 空态「去搜索」:切到搜索栈(各栈保留,不清栈)
            onGoSearch = { onSelectTab(AppTab.SEARCH) },
        )

        is AppRoute.HistoryDetail -> HistoryDetailScreen(
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            viewModel = koinViewModel(),
        )

        // 附近详情带扇出站点:其内部跳转仍走当前栈
        is AppRoute.NearbyDetail -> NearbyStopDetailScreen(
            mapEnabled = mapEnabled,
            onNavigateToNearbyMap = { pushRoute(AppRoute.Secondary.NearbyMap()) },
            onNavigateRoute = openRoute(pushRoute),
            onNavigateStop = openStop(pushRoute),
            onSaveAlertRule = saveAlertRule,
            onNavigateUp = onNavigateUp,
            viewModel = koinViewModel(),
        )

        // 次级域:地图三屏 + 公告详情 + 关于五文档 + 天气,拆到独立函数(仍穷尽分派)。
        is AppRoute.Secondary.RouteMap,
        is AppRoute.Secondary.StationMap,
        is AppRoute.Secondary.NearbyMap,
        is AppRoute.Secondary.NoticeDetail,
        AppRoute.Secondary.About,
        AppRoute.Secondary.PrivacyPolicy,
        AppRoute.Secondary.UserAgreement,
        AppRoute.Secondary.ThirdPartySharing,
        AppRoute.Secondary.CollectedPersonalInfo,
        AppRoute.Secondary.ThirdPartySdk,
        is AppRoute.Secondary.Weather,
        -> SecondaryRouteContent(
            route = checkNotNull(route as? AppRoute.Secondary) { "次级域分支收到非次级路由:$route" },
            pushRoute = pushRoute,
            onNavigateUp = onNavigateUp,
            saveAlertRule = saveAlertRule,
        )

        // 设置域(工单 04/13/14):拆到独立函数,仍穷尽分派(设置域之外的路由在此不可达,编译器保证)。
        AppRoute.SettingsDomain.Settings,
        AppRoute.SettingsDomain.AppearanceSettings,
        AppRoute.SettingsDomain.NotificationSettings,
        is AppRoute.SettingsDomain.AlightAlert,
        is AppRoute.SettingsDomain.CommuteTasks,
        is AppRoute.SettingsDomain.CommuteTaskEdit,
        -> SettingsRouteContent(
            route = checkNotNull(route as? AppRoute.SettingsDomain) { "设置域分支收到非设置域路由:$route" },
            pushRoute = pushRoute,
            pushToProfile = pushToProfile,
            onNavigateUp = onNavigateUp,
        )
    }
}

/** 次级路由:地图三屏(WebView 页,实心材质自绘,见 feature:map)、公告详情、关于与法律文档、天气(穷尽 when)。 */
@Composable
private fun SecondaryRouteContent(
    route: AppRoute.Secondary,
    pushRoute: (AppRoute) -> Unit,
    onNavigateUp: () -> Unit,
    saveAlertRule: suspend (StopId, RouteId, Int, SiteId?) -> Unit,
) {
    when (route) {
        is AppRoute.Secondary.RouteMap -> RouteMapScreen(
            viewModel = koinViewModel {
                parametersOf(route.routeId, route.directionId, route.site)
            },
            onNavigateUp = onNavigateUp,
            onSaveAlertRule = saveAlertRule,
        )

        is AppRoute.Secondary.StationMap -> StationMapScreen(
            viewModel = koinViewModel {
                parametersOf(route.stopId, route.routeId, route.site)
            },
            onNavigateUp = onNavigateUp,
            onSaveAlertRule = saveAlertRule,
            onOpenRoute = { routeId ->
                pushRoute(
                    AppRoute.RouteDetail(
                        routeId = routeId,
                        site = route.site,
                    ),
                )
            },
        )

        is AppRoute.Secondary.NearbyMap -> NearbyMapScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
        )

        is AppRoute.Secondary.NoticeDetail -> NoticeDetailScreen(
            viewModel = koinViewModel { parametersOf(route.noticeId) },
            onNavigateUp = onNavigateUp,
        )

        AppRoute.Secondary.About -> AboutScreen(
            onNavigateUp = onNavigateUp,
            onNavigateToPrivacyPolicy = { pushRoute(AppRoute.Secondary.PrivacyPolicy) },
            onNavigateToUserAgreement = { pushRoute(AppRoute.Secondary.UserAgreement) },
            onNavigateToThirdPartySharing = { pushRoute(AppRoute.Secondary.ThirdPartySharing) },
            onNavigateToCollectedPersonalInfo = { pushRoute(AppRoute.Secondary.CollectedPersonalInfo) },
            onNavigateToThirdPartySdk = { pushRoute(AppRoute.Secondary.ThirdPartySdk) },
        )

        AppRoute.Secondary.PrivacyPolicy -> PrivacyPolicyScreen(onNavigateUp = onNavigateUp)

        AppRoute.Secondary.UserAgreement -> UserAgreementScreen(onNavigateUp = onNavigateUp)

        AppRoute.Secondary.ThirdPartySharing -> ThirdPartySharingScreen(onNavigateUp = onNavigateUp)

        AppRoute.Secondary.CollectedPersonalInfo -> CollectedPersonalInfoScreen(onNavigateUp = onNavigateUp)

        AppRoute.Secondary.ThirdPartySdk -> ThirdPartySdkScreen(onNavigateUp = onNavigateUp)

        is AppRoute.Secondary.Weather -> WeatherScreen(onNavigateUp = onNavigateUp)
    }
}

/** 设置域路由:设置主页、外观/通知设置、下车提醒、通勤任务(穷尽 when,无兜底)。 */
@Composable
private fun SettingsRouteContent(
    route: AppRoute.SettingsDomain,
    pushRoute: (AppRoute) -> Unit,
    pushToProfile: (AppRoute) -> Unit,
    onNavigateUp: () -> Unit,
) {
    when (route) {
        AppRoute.SettingsDomain.Settings -> SettingsScreen(
            viewModel = koinViewModel(),
            onNavigateToAbout = { pushRoute(AppRoute.Secondary.About) },
            onNavigateToAppearance = { pushRoute(AppRoute.SettingsDomain.AppearanceSettings) },
            onNavigateToNotification = { pushRoute(AppRoute.SettingsDomain.NotificationSettings) },
            onNavigateToAlightAlert = { pushRoute(AppRoute.SettingsDomain.AlightAlert()) },
            onNavigateToCommuteTasks = { pushToProfile(AppRoute.SettingsDomain.CommuteTasks()) },
            onNavigateUp = onNavigateUp,
        )

        AppRoute.SettingsDomain.AppearanceSettings -> AppearanceSettingsScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
        )

        AppRoute.SettingsDomain.NotificationSettings -> NotificationSettingsScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
        )

        // 工单 13:下车提醒页真屏(创建上下文 / 已有提醒 / 设置页默认解析)
        is AppRoute.SettingsDomain.AlightAlert -> AlightAlertScreen(
            viewModel = koinViewModel {
                parametersOf(
                    AlightAlertArgs(
                        alertId = route.alertId,
                        routeId = route.routeId,
                        directionId = route.directionId,
                        vehicleId = route.vehicleId,
                        boardingStopId = route.boardingStopId,
                        resolution = route.site,
                    ),
                )
            },
            onNavigateUp = onNavigateUp,
        )

        // 工单 14:定时通勤推送列表页 / 编辑页真屏
        is AppRoute.SettingsDomain.CommuteTasks -> CommuteTasksScreen(
            viewModel = koinViewModel(),
            onNavigateUp = onNavigateUp,
            onOpenTask = { taskId -> pushRoute(AppRoute.SettingsDomain.CommuteTaskEdit(taskId = taskId)) },
            onCreateTask = { pushRoute(AppRoute.SettingsDomain.CommuteTaskEdit()) },
        )

        is AppRoute.SettingsDomain.CommuteTaskEdit -> CommuteTaskEditScreen(
            viewModel = koinViewModel { parametersOf(route.taskId) },
            onNavigateUp = onNavigateUp,
        )
    }
}

/** 面板详情的线路跳转回调(工单 02:条目自带站点;null site = 旧行 → 按主站点解析)。 */
private fun openRoute(pushRoute: (AppRoute) -> Unit): (String, String, SiteId?) -> Unit =
    { id, _, site ->
        pushRoute(
            AppRoute.RouteDetail(
                routeId = RouteId(id),
                site = site.toResolution(),
            ),
        )
    }

/** 面板详情的站点跳转回调(同上)。 */
private fun openStop(pushRoute: (AppRoute) -> Unit): (String, SiteId?) -> Unit =
    { id, site ->
        pushRoute(
            AppRoute.StationDetail(
                stopId = StopId(id),
                site = site.toResolution(),
            ),
        )
    }

/** dock 项:标签走资源,图标 MochiIonicon 描边/实心成对(§四 #7);value 即 [AppTab](编译期不变,不 remember)。 */
@Composable
private fun dockItems(): ImmutableList<MochiTabItem<AppTab>> {
    val homeLabel = stringResource(R.string.nav_home)
    val noticesLabel = stringResource(R.string.nav_notices)
    val profileLabel = stringResource(R.string.nav_profile)
    val searchLabel = stringResource(R.string.nav_search)
    return listOf(
        MochiTabItem(
            value = AppTab.HOME,
            label = homeLabel,
            icon = { tint -> MochiIonicon(name = "home", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "home", style = MochiIconStyle.Filled, tint = tint) },
        ),
        MochiTabItem(
            value = AppTab.NOTIFICATION,
            label = noticesLabel,
            icon = { tint -> MochiIonicon(name = "notifications", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "notifications", style = MochiIconStyle.Filled, tint = tint) },
        ),
        MochiTabItem(
            value = AppTab.PROFILE,
            label = profileLabel,
            icon = { tint -> MochiIonicon(name = "person", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "person", style = MochiIconStyle.Filled, tint = tint) },
        ),
        MochiTabItem(
            value = AppTab.SEARCH,
            label = searchLabel,
            icon = { tint -> MochiIonicon(name = "search", tint = tint) },
            selectedIcon = { tint -> MochiIonicon(name = "search", style = MochiIconStyle.Filled, tint = tint) },
        ),
    ).toImmutableList()
}
