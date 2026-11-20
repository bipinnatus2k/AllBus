package io.allbus.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.data.StopRowState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime

/**
 * 主页面板 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 */
@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomePanelsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            HomePanelSamples()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Composable
private fun HomePanelsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            HomePanelSamples()
        }
    }
}

@Composable
private fun HomePanelSamples() {
    Column(
        modifier = Modifier.padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PanelSection(
            panel = HomePanel.HISTORY,
            title = "历史",
            onMoreClick = {},
        ) {
            RouteRowItem(
                state = sampleRoute(
                    key = "history:route:1",
                    name = "1路",
                    stopName = "中心站",
                    hasClock = false,
                    arrival = Arrival(eta = Eta.In(3), stopsAway = 2),
                ),
            )
            StopRowItem(
                state = StopRowState(
                    key = "history:stop:s1",
                    stopId = StopId("s1"),
                    stopName = "中心站",
                    routes = listOf(
                        StopArrivalRow(
                            routeId = RouteId("1"),
                            routeName = "1路",
                            arrivals = listOf(Arrival(eta = Eta.In(5), stopsAway = 3)),
                        ),
                    ),
                    loading = false,
                ),
            )
        }
        PanelSection(
            panel = HomePanel.FAVORITES,
            title = "收藏",
            onMoreClick = {},
        ) {
            RouteRowItem(
                state = sampleRoute(
                    key = "favorite:route:9",
                    name = "9路",
                    stopName = "人民广场",
                    hasClock = true,
                    arrival = null,
                ),
            )
        }
        PanelSection(
            panel = HomePanel.NEARBY,
            title = "附近站点",
            onMoreClick = {},
        ) {
            StopCard(
                stopName = "中心站",
                meta = stopMeta(350.0, 3),
                onOpenStop = {},
            ) {
                NearbyRouteLine(routeName = "1路", arrival = Arrival(eta = Eta.In(3), stopsAway = 2))
                NearbyRouteLine(routeName = "2路", arrival = null)
            }
        }
    }
}

private fun sampleRoute(
    key: String,
    name: String,
    stopName: String,
    hasClock: Boolean,
    arrival: Arrival?,
): RouteRowState = RouteRowState(
    key = key,
    routeId = RouteId(name),
    routeName = name,
    refStopId = StopId("s-$name"),
    refStopName = stopName,
    headsign = "人民广场",
    stops = listOf(StopOnRoute(StopId("s-$name"), stopName, 0)),
    hasClock = hasClock,
    arrival = arrival,
    firstBus = LocalTime.of(6, 0),
    lastBus = LocalTime.of(22, 30),
    loading = false,
)
