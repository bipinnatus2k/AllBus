package io.allbus.feature.routedetail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import java.time.LocalTime
import ui.feice.mochi.theme.MochiTheme

/**
 * 线路详情屏组件 Preview 金标准(Compose Preview Screenshot Testing,host-side 渲染,无需设备)。
 * reference 由 updateDebugScreenshotTest 生成于 src/screenshotTestDebug/reference,
 * validateDebugScreenshotTest 比对;用法与更新原则见 docs/screenshot-testing.md。
 */
@PreviewTest
@Preview(showBackground = true)
@Suppress("UnusedPrivateFunction") // PreviewTest 由截图框架引用,detekt 不识别
@Composable
private fun RouteDetailComponentsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            RouteDetailSamples()
        }
    }
}

@PreviewTest
@Preview(showBackground = true)
@Suppress("UnusedPrivateFunction") // PreviewTest 由截图框架引用,detekt 不识别
@Composable
private fun RouteDetailComponentsPreviewDark() {
    AllBusTheme(isDarkTheme = true, isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            RouteDetailSamples()
        }
    }
}

@Composable
private fun RouteDetailSamples() {
    Column(
        modifier = Modifier.padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RouteMetaBar(
            startName = "老山公交场站",
            endName = "四惠枢纽站",
            firstBus = LocalTime.of(5, 0),
            lastBus = LocalTime.of(23, 0),
            fare = "2-6元",
            onToggleDirection = {},
            onOpenSchedule = {},
        )
        FocusCard(
            stopName = "天安门西",
            arrivals = listOf(
                Arrival(eta = Eta.In(3), stopsAway = 2),
                Arrival(eta = Eta.In(11), stopsAway = 6),
            ),
            firstBus = LocalTime.of(5, 0),
            favorite = true,
            onToggleFavorite = {},
            onOpenStop = {},
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        FocusCard(
            stopName = "八里庄",
            arrivals = emptyList(),
            firstBus = null,
            favorite = false,
            onToggleFavorite = {},
            onOpenStop = {},
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        RouteDetailBottomBar(
            isVerticalView = false,
            onToggleView = {},
            onOpenAlert = {},
            onPinWidget = {},
        )
        Box(modifier = Modifier.height(280.dp)) {
            VerticalStopTimeline(
                direction = previewDirection(),
                realtimeViews = previewViews(),
                selectedStopId = StopId("s3"),
                onStopClick = {},
            )
        }
    }
}

private fun previewDirection(): RouteDirection = RouteDirection(
    id = DirectionId("0"),
    name = "去程",
    stops = listOf(
        StopOnRoute(StopId("s1"), "老山公交场站", 0),
        StopOnRoute(StopId("s2"), "八里庄", 1),
        StopOnRoute(StopId("s3"), "天安门西", 2),
        StopOnRoute(StopId("s4"), "人民广场", 3),
        StopOnRoute(StopId("s5"), "四惠枢纽站", 4),
    ),
)

private fun previewViews(): List<StopRealtimeView> {
    val vehicles = listOf(
        BusOnRoute(vehicleId = VehicleId("v1"), atStopSeq = 1, status = VehicleStatus.AT_STOP),
        BusOnRoute(vehicleId = VehicleId("v2"), atStopSeq = 3, status = VehicleStatus.MOVING),
    )
    return (0..4).map { seq ->
        StopRealtimeView(seq, vehicles.filter { it.atStopSeq >= seq })
    }
}
