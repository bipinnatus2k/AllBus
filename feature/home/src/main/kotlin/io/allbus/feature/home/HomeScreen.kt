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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import io.allbus.core.data.FavoriteKind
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.mochiNavSharedElement
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/** 首页天气卡 → 全屏天气页的一镜到底来源 key。 */
const val HOME_WEATHER_SOURCE_KEY = "home-weather-card"

const val WEATHER_TEMP_SHARED_KEY = "weather-temp"
const val WEATHER_ICON_SHARED_KEY = "weather-icon"

/**
 * 首页(v3 设计稿「首页 / 出行 · 附近」):
 * 双面板用 [HorizontalPager] 承载(无手写选中态与独立状态容器);
 * 出行面板 = 定位/问候/天气头部 + 分段「出行|附近」+ 关注线路卡;
 * 附近面板 = 「附近」标题 + 分段 + 附近站点卡 + 定位/网络/空态。
 * 分段进入每个面板内容流(位于头部/标题之后、区块标题之前),由 pagerState 驱动。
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
    val locationPermission = rememberPermissionState(Permission.CoarseLocation)
    LaunchedEffect(locationPermission.status.isGranted) {
        viewModel.refreshLocation()
    }
    val pagerState = rememberPagerState(
        initialPage = HomeTab.Default.ordinal,
        pageCount = { HomeTab.entries.size },
    )
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(
        modifier = modifier.fillMaxSize().statusBarsPadding(),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            // 分段在各面板内容流内(头部/标题之后、区块标题之前),由 pagerState 驱动。
            val tabSwitch: @Composable () -> Unit = {
                HomeTabSwitch(
                    selected = HomeTab.entries[pagerState.currentPage],
                    onValueChange = { tab -> scope.launch { pagerState.animateScrollToPage(tab.ordinal) } },
                )
            }
            when (HomeTab.entries[page]) {
                HomeTab.TRAVEL -> TravelPanel(
                    state = state,
                    observeRowStatic = viewModel::observeFavoriteRowStatic,
                    observeRowRealtime = viewModel::observeFavoriteRowRealtime,
                    onOpenFavorites = onOpenFavorites,
                    onOpenWeather = onOpenWeather,
                    onNavigateRoute = onNavigateRoute,
                    onGoSearch = onGoSearch,
                    now = LocalTime.now(),
                    segmented = tabSwitch,
                    modifier = Modifier.testTag("home/panel-travel"),
                )

                HomeTab.NEARBY -> NearbyPanel(
                    state = state,
                    locationGranted = locationPermission.status.isGranted,
                    onOpenSettings = { openAppSettings(context) },
                    onOpenNearbyDetail = onOpenNearbyDetail,
                    onNavigateNearbyStop = onNavigateNearbyStop,
                    onNavigateStop = onNavigateStop,
                    onRetryNearby = { viewModel.refreshLocation() },
                    segmented = tabSwitch,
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

/** 首页顶部「出行 / 附近」分段(整屏预览与真屏共用)。 */
@Composable
internal fun HomeTabSwitch(
    selected: HomeTab,
    onValueChange: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        MochiSegmentedItem(HomeTab.TRAVEL, stringResource(R.string.home_tab_travel)),
        MochiSegmentedItem(HomeTab.NEARBY, stringResource(R.string.home_tab_nearby)),
    ).toImmutableList()
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        MochiSegmentedControl(
            selected = selected,
            onValueChange = onValueChange,
            items = items,
            modifier = Modifier.testTag("home/segmented"),
        )
    }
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
    now: LocalTime,
    modifier: Modifier = Modifier,
    segmented: @Composable () -> Unit = {},
) {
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
        item(key = "home/segment") {
            segmented()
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
            items(state.favoriteRoutes, key = { entry -> entry.rowKey() }) { entry ->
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
    // 行静态首帧由条目信息打底；realtimeFlow 由卡片内实时槽收集，刷新只重组实时槽。
    val initial = remember(entry) { entry.staticRow() }
    val rowState = remember(entry) { observeRowStatic(entry) }
        .collectAsStateWithLifecycle(initialValue = initial)
    val row = (rowState.value as? HomeRow.Route)?.state ?: return
    FavoriteRouteCard(
        row = row,
        realtimeFlow = remember(entry) { observeRowRealtime(entry) },
        now = now,
        modifier = Modifier.testTag("home/row-favorite-route-${entry.refId}"),
        onClick = { onNavigateRoute(entry.refId, entry.name, entry.site) },
    )
}

/** 头部三件套:定位文案行 + 时段问候 + 右对齐天气文本区(点击进全屏天气页)。 */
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
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = locationText,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home/location"),
            )
            Text(
                text = stringResource(greeting.labelRes),
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home/greeting"),
            )
        }
        WeatherCard(onClick = onOpenWeather)
    }
}

/** 天气入口:设计稿为右对齐温度/状况文本,左侧 18dp 天气图标参与共享元素飞入全屏页。 */
@Composable
internal fun WeatherCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = remember { MochiRoundedRectangle(20.dp) }
    Row(
        modifier = modifier
            .mochiNavSource(
                key = HOME_WEATHER_SOURCE_KEY,
                cornerRadius = 20.dp,
                color = MochiTheme.colorScheme.background,
            )
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp)
            .testTag("home/weather-card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MochiIonicon(
            name = "partly-sunny",
            tint = MochiTheme.colorScheme.primary,
            modifier = Modifier
                .size(18.dp)
                .mochiNavSharedElement(
                    key = WEATHER_ICON_SHARED_KEY,
                    contentScale = ContentScale.Fit,
                ),
        )
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.home_weather_temp_placeholder),
                style = MochiTheme.textStyles.titleLarge.copy(
                    fontSize = 28.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.mochiNavSharedElement(
                    key = WEATHER_TEMP_SHARED_KEY,
                    contentScale = ContentScale.Fit,
                ),
            )
            Text(
                text = stringResource(R.string.home_weather_condition_unavailable),
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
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
            style = MochiTheme.textStyles.navTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MochiButton(
            onClick = onAction,
            style = MochiButtonStyle.Text,
            modifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier,
        ) {
            Text(
                text = actionText,
                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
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

/** 首页 / 出行整屏:定位问候天气 + 面板内分段 + 关注线路卡(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeTravelPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(
            Modifier.fillMaxSize().background(MochiTheme.colorScheme.background).statusBarsPadding(),
        ) {
            TravelPanel(
                state = previewHomeState(),
                observeRowStatic = ::previewHomeObserveStatic,
                observeRowRealtime = ::previewHomeObserveRealtime,
                onOpenFavorites = {},
                onOpenWeather = {},
                onNavigateRoute = { _, _, _ -> },
                onGoSearch = {},
                now = LocalTime.of(8, 30),
                segmented = { HomeTabSwitch(selected = HomeTab.TRAVEL, onValueChange = {}) },
            )
        }
    }
}

/** 首页 / 附近整屏:附近标题/副标题 + 分段「附近」选中 + 附近站点卡(浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeNearbyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(
            Modifier.fillMaxSize().background(MochiTheme.colorScheme.background).statusBarsPadding(),
        ) {
            NearbyPanel(
                state = HomeUiState(
                    nearbyMode = NearbyMode.LOCATION,
                    locationLabel = "深圳 南山区科技园",
                    nearby = previewNearbyStops(),
                ),
                locationGranted = true,
                onOpenSettings = {},
                onOpenNearbyDetail = {},
                onNavigateNearbyStop = { _, _ -> },
                onNavigateStop = { _, _ -> },
                segmented = { HomeTabSwitch(selected = HomeTab.NEARBY, onValueChange = {}) },
            )
        }
    }
}

/** 首页 / 出行空态整屏(States「无关注内容」,浅/深)。 */
@Preview(showBackground = true, widthDp = 393, heightDp = 852)
@Preview(showBackground = true, widthDp = 393, heightDp = 852, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeFavoritesEmptyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(
            Modifier.fillMaxSize().background(MochiTheme.colorScheme.background).statusBarsPadding(),
        ) {
            TravelPanel(
                state = HomeUiState(locationLabel = "深圳 南山区科技园"),
                observeRowStatic = ::previewHomeObserveStatic,
                observeRowRealtime = ::previewHomeObserveRealtime,
                onOpenFavorites = {},
                onOpenWeather = {},
                onNavigateRoute = { _, _, _ -> },
                onGoSearch = {},
                now = LocalTime.of(8, 30),
                segmented = { HomeTabSwitch(selected = HomeTab.TRAVEL, onValueChange = {}) },
            )
        }
    }
}

private fun previewHomeState(): HomeUiState = HomeUiState(
    locationLabel = "深圳 南山区科技园",
    favorites = listOf(
        FavoriteEntry(type = FavoriteKind.ROUTE, refId = "B737", name = "B737", refStopId = StopId("s-B737")),
        FavoriteEntry(type = FavoriteKind.ROUTE, refId = "M245", name = "M245", refStopId = StopId("s-M245")),
        FavoriteEntry(type = FavoriteKind.ROUTE, refId = "E19", name = "E19", refStopId = StopId("s-E19")),
    ),
)

private fun previewHomeObserveStatic(entry: FavoriteEntry): Flow<HomeRow> {
    val (origin, destination) = when (entry.refId) {
        "B737" -> "科技园总站" to "世界之窗"
        "M245" -> "高新园" to "深大地铁站"
        else -> "科技园总站" to "高新园北"
    }
    return flowOf(
        HomeRow.Route(
            previewHomeRoute("favorite:route:${entry.refId}", entry.name, origin, destination)
                .copy(refStopName = origin, headsign = destination),
        ),
    )
}

private fun previewHomeObserveRealtime(entry: FavoriteEntry): Flow<RowRealtime> = MutableStateFlow(
    when (entry.refId) {
        "B737" -> RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2))
        "M245" -> RowRealtime.Ready(arrival = Arrival(eta = Eta.In(12), stopsAway = 4))
        else -> RowRealtime.Ready(arrival = Arrival(eta = Eta.AtStop, stopsAway = 0))
    },
)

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
