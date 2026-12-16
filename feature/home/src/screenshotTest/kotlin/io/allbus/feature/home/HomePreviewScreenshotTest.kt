package io.allbus.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.theme.MochiTheme

/**
 * 首页 v3 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomePanelsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            HomeTravelSample()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomePanelsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            HomeTravelSample()
        }
    }
}

@Composable
private fun HomeTravelSample() {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val labels = listOf(
            stringResource(R.string.home_tab_travel),
            stringResource(R.string.home_tab_nearby),
        ).toImmutableList()
        MochiSegmentedControl(
            selectedIndex = 0,
            onSelect = {},
            items = labels,
            modifier = Modifier.fillMaxWidth(),
        )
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
            row = sampleCardRoute("favorite:route:B737", "B737", "科技园总站", "世界之窗"),
            realtimeFlow = MutableStateFlow(
                RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
            ),
            now = LocalTime.of(10, 0),
            onClick = {},
        )
        FavoriteRouteCard(
            row = sampleCardRoute("favorite:route:E19", "E19", "科技园总站", "高新园北"),
            realtimeFlow = MutableStateFlow(RowRealtime.Ready()),
            now = LocalTime.of(10, 0),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomeNearbyPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            HomeNearbySample()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomeNearbyPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            HomeNearbySample()
        }
    }
}

@Composable
private fun HomeNearbySample() {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 附近面板占位内容(07 接手前);仅渲染静态站卡以避免 Preview 首帧动画未播放
        ui.feice.mochi.basic.Text(
            text = stringResource(R.string.home_nearby_panel_title),
            style = MochiTheme.textStyles.headlineMedium,
        )
        HomeSectionHeader(
            title = stringResource(R.string.home_tab_nearby_detail),
            actionText = stringResource(R.string.home_followed_lines_detail),
            onAction = {},
        )
        NearbyStopCard(
            stopName = "科技园②站",
            meta = stopMeta(350.0, 3),
            loading = false,
            routes = listOf(
                StopArrivalRow(
                    routeId = RouteId("B737"),
                    routeName = "B737",
                    arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
                ),
            ),
            showClockButton = false,
            onOpenStop = {},
        )
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomeWeatherPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            WeatherContent()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomeWeatherPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            WeatherContent()
        }
    }
}

private fun sampleCardRoute(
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
