package io.allbus.core.designsystem.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import io.allbus.core.designsystem.semantic.RoadSegment
import io.allbus.core.designsystem.semantic.RoadState
import io.allbus.core.designsystem.semantic.StopTimeline
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import ui.feice.mochi.theme.MochiTheme

/**
 * 线路图模拟操作测试(Robolectric JVM):点击站点 → 断言选中回调,
 * 截取选中前/后金标准(自动滚动 + 橙色高亮)。SDK 由 src/test/resources/robolectric.properties 钉住。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StopTimelineRoborazziSpec {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `点击站点选中并自动滚动 - 浅色`() = captureSelection(isDarkTheme = false)

    @Test
    fun `点击站点选中并自动滚动 - 深色`() = captureSelection(isDarkTheme = true)

    private fun captureSelection(isDarkTheme: Boolean) {
        val suffix = if (isDarkTheme) "dark" else "light"
        val selectedStop: MutableState<StopId?> = mutableStateOf(null)
        var clicked: StopId? = null
        composeRule.setContent {
            // JVM 渲染禁用 dynamic color(金标准必须确定)
            AllBusTheme(isDarkTheme = isDarkTheme, isDynamicColor = false) {
                Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
                    StopTimeline(
                        direction = lineDirection,
                        realtimeViews = lineViews,
                        onStopClick = { stopId ->
                            clicked = stopId
                            selectedStop.value = stopId
                        },
                        selectedStopId = selectedStop.value,
                        trafficSegments = trafficSegments,
                        railwayStops = railwayStops,
                    )
                }
            }
        }

        composeRule.onRoot().captureRoboImage("src/test/screenshots/stop_timeline_initial_$suffix.png")

        // 模拟操作:点击中间站 → 屏级选中(高亮 + 自动滚动到可视区右侧)
        composeRule.onNodeWithContentDescription("火车站广场").performClick()
        composeRule.runOnIdle { assertEquals(StopId("S3"), clicked) }
        composeRule.waitForIdle()

        composeRule.onRoot().captureRoboImage("src/test/screenshots/stop_timeline_selected_$suffix.png")
    }

    private companion object {
        val lineDirection = RouteDirection(
            id = DirectionId("0"),
            name = "开往火车站",
            stops = listOf(
                StopOnRoute(stopId = StopId("S1"), name = "汽车站", seq = 0),
                StopOnRoute(stopId = StopId("S2"), name = "人民路口", seq = 1),
                StopOnRoute(stopId = StopId("S3"), name = "火车站广场", seq = 2),
                StopOnRoute(stopId = StopId("S4"), name = "Ełk Centrum", seq = 3),
                StopOnRoute(stopId = StopId("S5"), name = "机场", seq = 4),
            ),
        )

        val lineViews = stopRealtimeViews(
            direction = lineDirection,
            realtime = RouteRealtime(
                routeId = RouteId("1"),
                directionId = DirectionId("0"),
                vehicles = listOf(
                    BusOnRoute(VehicleId("V-1"), "K1", atStopSeq = 1, status = VehicleStatus.AT_STOP),
                    BusOnRoute(VehicleId("V-2"), "K2", atStopSeq = 3, status = VehicleStatus.MOVING),
                    BusOnRoute(VehicleId("V-3"), atStopSeq = 4, status = VehicleStatus.MOVING),
                ),
            ),
        )

        val trafficSegments = mapOf(
            0 to listOf(RoadSegment(start = 0.0f, ratio = 0.4f, state = RoadState.NORMAL)),
            1 to listOf(RoadSegment(start = 0.4f, ratio = 0.6f, state = RoadState.BLOCK)),
        )

        val railwayStops = setOf(StopId("S1"), StopId("S4"))
    }
}
