package io.allbus.feature.home

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mohamedrejeb.calf.permissions.CoarseLocation
import com.mohamedrejeb.calf.permissions.ExperimentalPermissionsApi
import com.mohamedrejeb.calf.permissions.Permission
import com.mohamedrejeb.calf.permissions.isGranted
import com.mohamedrejeb.calf.permissions.rememberPermissionState
import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.SiteId
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiTheme

/** 首页天气卡 → 全屏天气页的一镜到底来源 key。 */
const val HOME_WEATHER_SOURCE_KEY = "home-weather-card"

const val WEATHER_TEMP_SHARED_KEY = "weather-temp"
const val WEATHER_ICON_SHARED_KEY = "weather-icon"

/**
 * 新首页(v3 对齐工单 06):顶部分段「出行 | 附近」双面板(废弃三面板纵向堆叠,历史入口移出首页 Q-d)。
 *
 * - 「出行」面板([TravelPanel]):头部三件套(定位文案行/时段问候/天气悬浮卡 H5) +
 *   「我关注的线路」标题行 +「详情」文本按钮(进 [AppRoute.FavoriteDetail]) + 关注线路卡(H2/H3/Q-a/Q-b);
 *   天气卡点击经 [onOpenWeather] 打开带来源共享元素的全屏天气页(R2)。
 * - 「附近」面板([NearbyPanel],工单 07 接手):06 保留可编译占位;定位权限关闭时展示
 *   States「定位服务已关闭」与「去设置」动作,附近读取/过滤逻辑留在 [HomeViewModel]。
 * - 两面板共用 [HomeViewModel] 数据;切换不丢面板状态([rememberSaveableStateHolder]),
 *   选中页签保存在 [rememberSaveable]。
 * - 无关注线路时展示设计 States「还没有关注线路」空态,按钮经 [onGoSearch] 切到搜索 Tab。
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun HomeScreen(
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onNavigateStop: (String, SiteId?) -> Unit,
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    onOpenFavorites: () -> Unit = {},
    onOpenNearbyDetail: () -> Unit = {},
    onOpenWeather: () -> Unit = {},
    onGoSearch: () -> Unit = {},
    /**
     * 附近站点跳详情(docs/multi-backend.md §9.1);全部跳转都带站点,
     * 旧行 site=null 时上层按主站点解析(SiteResolution.Primary)。
     */
    onNavigateNearbyStop: (SiteId, String) -> Unit = { _, stopId -> onNavigateStop(stopId, null) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.Default) }
    val panelStateHolder = rememberSaveableStateHolder()

    // 附近面板定位授权:授权后重取最后已知位置(nearbyMode LOCATION ↔ FALLBACK)
    val locationGrantedState = rememberPermissionState(Permission.CoarseLocation)
    SideEffect(locationGrantedState.status.isGranted) {
        viewModel.refreshLocation()
    }

    val context = LocalContext.current
    val openAppSettings = remember(context) { { openAppSettings(context) } }
    val travelLabel = stringResource(R.string.home_tab_travel)
    val nearbyLabel = stringResource(R.string.home_tab_nearby)
    val tabLabels = remember(travelLabel, nearbyLabel) { listOf(travelLabel, nearbyLabel).toImmutableList() }

    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        MochiSegmentedControl(
            selectedIndex = selectedTab.ordinal,
            onSelect = { index -> selectedTab = HomeTab.fromIndex(index) },
            items = tabLabels,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("home/segmented"),
        )
        panelStateHolder.SaveableStateProvider(selectedTab.name) {
            when (selectedTab) {
                HomeTab.TRAVEL -> TravelPanel(
                    state = state,
                    observeRowStatic = viewModel::observeFavoriteRowStatic,
                    observeRowRealtime = viewModel::observeFavoriteRowRealtime,
                    onOpenFavorites = onOpenFavorites,
                    onOpenWeather = onOpenWeather,
                    onNavigateRoute = onNavigateRoute,
                    onGoSearch = onGoSearch,
                    modifier = Modifier.testTag("home/panel-travel"),
                )

                HomeTab.NEARBY -> NearbyPanel(
                    state = state,
                    locationGranted = locationGrantedState.status.isGranted,
                    onOpenSettings = openAppSettings,
                    onOpenNearbyDetail = onOpenNearbyDetail,
                    onNavigateNearbyStop = onNavigateNearbyStop,
                    onNavigateStop = onNavigateStop,
                    onRetryNearby = { viewModel.refreshLocation() },
                )
            }
        }
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

@Composable
private fun TravelPanel(
    state: HomeUiState,
    observeRowStatic: (FavoriteEntry) -> Flow<HomeRow>,
    observeRowRealtime: (FavoriteEntry) -> Flow<RowRealtime>,
    onOpenFavorites: () -> Unit,
    onOpenWeather: () -> Unit,
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    onGoSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val favoriteRoutes = state.favoriteRoutes
    val now = LocalTime.now()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = MochiTabScaffoldDefaults.contentBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "home/header") {
            HomeHeader(
                locationLabel = state.locationLabel,
                now = now,
                onOpenWeather = onOpenWeather,
            )
        }
        item(key = "home/followed-lines-title") {
            HomeSectionHeader(
                title = stringResource(R.string.home_followed_lines_title),
                actionText = stringResource(R.string.home_followed_lines_detail),
                onAction = onOpenFavorites,
                actionTestTag = "home/favorites-detail",
            )
        }
        if (state.isFavoritesEmpty) {
            item(key = "home/favorites-empty") {
                FollowedLinesEmptyState(
                    onGoSearch = onGoSearch,
                    modifier = Modifier.testTag("home/favorites-empty"),
                )
            }
        } else {
            items(favoriteRoutes, key = { entry -> entry.rowKey() }) { entry ->
                FavoriteRouteRow(
                    entry = entry,
                    observeRowStatic = observeRowStatic,
                    observeRowRealtime = observeRowRealtime,
                    onNavigateRoute = onNavigateRoute,
                    now = now,
                )
            }
        }
    }
}

@Composable
private fun FavoriteRouteRow(
    entry: FavoriteEntry,
    observeRowStatic: (FavoriteEntry) -> Flow<HomeRow>,
    observeRowRealtime: (FavoriteEntry) -> Flow<RowRealtime>,
    onNavigateRoute: (String, String, SiteId?) -> Unit,
    now: LocalTime,
) {
    // 静态流首帧由条目信息打底;realtimeFlow 不在列表作用域收集(槽内收集,刷新只重组实时槽)
    val initial = remember(entry) { entry.staticRow() }
    val rowState = remember(entry) { observeRowStatic(entry) }
        .collectAsStateWithLifecycle(initialValue = initial)
    val routeState = (rowState.value as? HomeRow.Route)?.state ?: return
    FavoriteRouteCard(
        row = routeState,
        realtimeFlow = remember(entry) { observeRowRealtime(entry) },
        now = now,
        modifier = Modifier.testTag("home/row-favorite-route-${entry.refId}"),
        onClick = { onNavigateRoute(entry.refId, entry.name, entry.site) },
    )
}

/** 头部三件套(H5):定位文案行 + 时段问候 + 天气悬浮卡(无天气数据源时显示降级占位 R2)。 */
@Composable
internal fun HomeHeader(
    locationLabel: String?,
    now: LocalTime,
    onOpenWeather: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val greeting = greetingFor(now.hour)
    val locationText = locationLabel?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home_location_unknown)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = locationText,
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home/location"),
            )
            Text(
                text = stringResource(greeting.labelRes),
                style = MochiTheme.textStyles.headlineMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home/greeting"),
            )
        }
        Spacer(Modifier.width(12.dp))
        WeatherCard(onClick = onOpenWeather)
    }
}

/** 天气悬浮卡:温度/天气状况占位(本轮无天气数据源,不伪造温度);点击进入全屏天气页。 */
@Composable
internal fun WeatherCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 20.dp,
        modifier = modifier
            .mochiNavSource(
                key = HOME_WEATHER_SOURCE_KEY,
                cornerRadius = 20.dp,
                color = weatherCardSourceColor(),
            )
            .testTag("home/weather-card")
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MochiIonicon(
                name = "partly-sunny",
                tint = MochiTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp).mochiNavSharedElement(
                    key = WEATHER_ICON_SHARED_KEY,
                    contentScale = ContentScale.Fit,
                ),
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stringResource(R.string.home_weather_temp_placeholder),
                    style = MochiTheme.textStyles.titleMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold),
                    color = MochiTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.mochiNavSharedElement(
                        key = WEATHER_TEMP_SHARED_KEY,
                        contentScale = ContentScale.Fit,
                    ),
                )
                Text(
                    text = stringResource(R.string.home_weather_condition_unavailable),
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Mochi 卡底色；GlassSurface 无取样源时使用这份纯色回退，保证来源飞入首帧不透明。 */
@Composable
private fun weatherCardSourceColor(): Color {
    val colors = MochiTheme.colorScheme
    val opaqueCardFill = MochiTheme.materials.bar?.fallbackColor(colors.isDark)
        ?: if (colors.isDark) colors.surfaceContainerHigh else colors.surfaceContainerLowest
    return opaqueCardFill.copy(alpha = 1f)
}

/** 区块标题行:标题 + 右侧文本按钮「详情」(H1:设计稿「管理/地图」统一改「详情」)。 */
@Composable
internal fun HomeSectionHeader(
    title: String,
    actionText: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    actionTestTag: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
        )
        MochiButton(
            onClick = onAction,
            style = MochiButtonStyle.Text,
            modifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier,
        ) {
            Text(actionText)
        }
    }
}

/** 无关注线路空态(设计 States「无关注内容」):标题/副文案/按钮均走资源。 */
@Composable
internal fun FollowedLinesEmptyState(
    onGoSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MochiEmptyState(
        title = stringResource(R.string.home_empty_favorites_title),
        message = stringResource(R.string.home_empty_favorites_message),
        icon = {
            MochiIonicon(
                name = "bus",
                modifier = Modifier.padding(8.dp),
            )
        },
        action = {
            MochiButton(
                onClick = onGoSearch,
                modifier = Modifier.testTag("home/favorites-empty-action"),
            ) {
                Text(stringResource(R.string.home_empty_favorites_action))
            }
        },
        modifier = modifier,
    )
}

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeTravelPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeHeader(
                    locationLabel = "上海",
                    now = LocalTime.of(8, 30),
                    onOpenWeather = {},
                )
                HomeSectionHeader(
                    title = stringResource(R.string.home_followed_lines_title),
                    actionText = stringResource(R.string.home_followed_lines_detail),
                    onAction = {},
                )
                FavoriteRouteCard(
                    row = previewHomeRoute("favorite:route:1", "B737", "科技园总站", "世界之窗"),
                    realtimeFlow = MutableStateFlow(
                        RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
                    ),
                    now = LocalTime.of(10, 0),
                    onClick = {},
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeFavoritesEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            FollowedLinesEmptyState(onGoSearch = {})
        }
    }
}

private fun previewHomeRoute(
    key: String,
    name: String,
    origin: String,
    destination: String,
): RouteRowState = RouteRowState(
    key = key,
    routeId = RouteId(name),
    routeName = name,
    refStopId = StopId("s-$name"),
    refStopName = origin,
    headsign = destination,
    stops = listOf(
        StopOnRoute(StopId("s-$name-0"), origin, 0),
        StopOnRoute(StopId("s-$name-1"), destination, 1),
    ),
    firstBus = LocalTime.of(6, 0),
    lastBus = LocalTime.of(22, 30),
)

// endregion
