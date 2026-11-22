package io.allbus.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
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
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.data.StopRowState
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 主页面板 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 *
 * PanelSection 需要共享过渡双 scope:样本包一层 SharedTransitionLayout + AnimatedContent 提供
 * (空闲态无过渡运行,渲染与线上首帧一致)。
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
    SharedTransitionLayout {
        AnimatedContent(targetState = Unit) { _ ->
            // AnimatedContentScope 即 AnimatedVisibilityScope;先捕获再进 Column(会被 ColumnScope 遮蔽)
            val transitionScope = this
            Column(
                modifier = Modifier.padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PanelSection(
                    panel = HomePanel.HISTORY,
                    title = "历史",
                    onMoreClick = {},
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = transitionScope,
                ) {
                    RouteRowItem(
                        row = sampleRoute(
                            key = "history:route:1",
                            name = "1路",
                            stopName = "中心站",
                            hasClock = false,
                        ),
                        realtimeFlow = MutableStateFlow(
                            RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
                        ),
                        showClockButton = false,
                    )
                    StopRowItem(
                        row = StopRowState(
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
                        realtimeFlow = MutableStateFlow(
                            RowRealtime.Ready(
                                routeName = "1路",
                                arrival = Arrival(eta = Eta.In(5), stopsAway = 3),
                            ),
                        ),
                    )
                }
                PanelSection(
                    panel = HomePanel.FAVORITES,
                    title = "收藏",
                    onMoreClick = {},
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = transitionScope,
                ) {
                    // 主页行不显示到站提醒按钮(showClockButton=false);无实时 → 「暂无实时」文案
                    RouteRowItem(
                        row = sampleRoute(
                            key = "favorite:route:9",
                            name = "9路",
                            stopName = "人民广场",
                            hasClock = true,
                        ),
                        realtimeFlow = MutableStateFlow(RowRealtime.Ready()),
                        showClockButton = false,
                    )
                }
                PanelSection(
                    panel = HomePanel.NEARBY,
                    title = "附近站点",
                    onMoreClick = {},
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = transitionScope,
                ) {
                    // 附近卡与详情页同一渲染(NearbyStopCard):卡内完整线路行
                    NearbyStopCard(
                        stopName = "中心站",
                        meta = stopMeta(350.0, 3),
                        loading = false,
                        routes = listOf(
                            StopArrivalRow(
                                routeId = RouteId("1"),
                                routeName = "1路",
                                arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
                            ),
                            StopArrivalRow(routeId = RouteId("2"), routeName = "2路", arrivals = emptyList()),
                        ),
                        showClockButton = false,
                        onOpenStop = {},
                    )
                }
            }
        }
    }
}

private fun sampleRoute(
    key: String,
    name: String,
    stopName: String,
    hasClock: Boolean,
): RouteRowState = RouteRowState(
    key = key,
    routeId = RouteId(name),
    routeName = name,
    refStopId = StopId("s-$name"),
    refStopName = stopName,
    headsign = "人民广场",
    stops = listOf(StopOnRoute(StopId("s-$name"), stopName, 0)),
    hasClock = hasClock,
    firstBus = LocalTime.of(6, 0),
    lastBus = LocalTime.of(22, 30),
)
