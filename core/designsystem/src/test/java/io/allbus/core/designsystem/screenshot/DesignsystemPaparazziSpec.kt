package io.allbus.core.designsystem.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.Paparazzi
import io.allbus.core.designsystem.semantic.ArrivalCard
import io.allbus.core.designsystem.semantic.EmptyState
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.RoadSegment
import io.allbus.core.designsystem.semantic.RoadState
import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.designsystem.semantic.StopTimeline
import io.allbus.core.designsystem.semantic.stopRealtimeViews
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.Congestion
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import io.allbus.core.model.WheelchairAccessibility
import org.junit.Rule
import org.junit.Test
import ui.feice.mochi.theme.MochiTheme

/**
 * 设计系统语义组件的金标准截图(Paparazzi,JVM layoutlib 渲染,无需设备)。
 * 金标准由 recordPaparazziDebug 生成于 src/test/resources,verifyPaparazziDebug 比对;
 * 用法与更新原则见 docs/screenshot-testing.md。
 */
class DesignsystemPaparazziSpec {
    @get:Rule
    val paparazzi = Paparazzi()

    @Test
    fun `站点时间线 - 浅色`() = snapshotTimeline(isDarkTheme = false)

    @Test
    fun `站点时间线 - 深色`() = snapshotTimeline(isDarkTheme = true)

    @Test
    fun `线路图路况与地铁 - 浅色`() = snapshotTimelineTraffic(isDarkTheme = false)

    @Test
    fun `线路图路况与地铁 - 深色`() = snapshotTimelineTraffic(isDarkTheme = true)

    @Test
    fun `到站卡片 - 浅色`() = snapshotArrivalCard(isDarkTheme = false)

    @Test
    fun `到站卡片 - 深色`() = snapshotArrivalCard(isDarkTheme = true)

    @Test
    fun `到站卡片_可信度 - 浅色`() = snapshotArrivalCardDetails(isDarkTheme = false)

    @Test
    fun `到站卡片_可信度 - 深色`() = snapshotArrivalCardDetails(isDarkTheme = true)

    @Test
    fun `空态与错误态 - 浅色`() = snapshotStates(isDarkTheme = false)

    @Test
    fun `空态与错误态 - 深色`() = snapshotStates(isDarkTheme = true)

    private fun snapshot(name: String, isDarkTheme: Boolean, content: @Composable () -> Unit) {
        paparazzi.snapshot(name) {
            // JVM 渲染禁用 dynamic color(需 Android 12 动态取色,金标准必须确定);
            // 全屏铺主题底色,避免金标准混入主题外的窗口底色
            AllBusTheme(isDarkTheme = isDarkTheme, isDynamicColor = false) {
                Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) { content() }
            }
        }
    }

    private fun snapshotTimeline(isDarkTheme: Boolean) = snapshot(
        name = "站点时间线_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        StopTimeline(
            direction = lineDirection,
            realtimeViews = lineViews,
            onStopClick = {},
            selectedStopId = StopId("S3"),
        )
    }

    private fun snapshotTimelineTraffic(isDarkTheme: Boolean) = snapshot(
        name = "线路图路况与地铁_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        StopTimeline(
            direction = lineDirection,
            realtimeViews = lineViews,
            onStopClick = {},
            selectedStopId = StopId("S2"),
            trafficSegments = trafficSegments,
            railwayStops = railwayStops,
        )
    }

    private fun snapshotArrivalCard(isDarkTheme: Boolean) = snapshot(
        name = "到站卡片_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        ArrivalCard(
            arrival = Arrival(
                vehicleId = VehicleId("V-201"),
                vehicleLabel = "K1",
                eta = Eta.In(5),
                stopsAway = 2,
                occupancy = Occupancy.MANY,
            ),
            routeLabel = "1 路",
        )
    }

    private fun snapshotStates(isDarkTheme: Boolean) = snapshot(
        name = "空态与错误态_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            EmptyState(text = "暂无班次")
            ErrorState(message = "网络连接失败,请稍后重试", onRetry = {})
        }
    }

    private fun snapshotArrivalCardDetails(isDarkTheme: Boolean) = snapshot(
        name = "到站卡片_可信度_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        Column {
            ArrivalCard(
                arrival = Arrival(
                    vehicleId = VehicleId("V-201"),
                    vehicleLabel = "K1",
                    eta = Eta.In(4),
                    stopsAway = 2,
                    uncertaintyMinutes = 1,
                    vehiclePlate = "沪A·12345",
                    wheelchairAccessible = WheelchairAccessibility.ACCESSIBLE,
                    occupancyPercent = 65,
                    congestion = Congestion.MODERATE,
                    platformCode = "P2",
                    headsign = "科技园",
                    tripShortName = "S1",
                    delaySeconds = 120,
                ),
                routeLabel = "1 路",
            )
        }
    }

    private fun themeSuffix(isDarkTheme: Boolean) = if (isDarkTheme) "深色" else "浅色"

    private companion object {
        val direction = RouteDirection(
            id = DirectionId("0"),
            name = "开往火车站",
            stops = listOf(
                StopOnRoute(stopId = StopId("S1"), name = "汽车站", seq = 0),
                StopOnRoute(stopId = StopId("S2"), name = "人民路", seq = 1),
                StopOnRoute(stopId = StopId("S3"), name = "火车站", seq = 2),
            ),
        )

        // 线路图夹具:混合中/波兰文站名,含 AT_STOP/MOVING 车(到站时间仅占位,新样式为纯图标)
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

        val vehicles = listOf(
            BusOnRoute(
                vehicleId = VehicleId("V-1"),
                label = "K1",
                atStopSeq = 1,
                status = VehicleStatus.AT_STOP,
                occupancy = Occupancy.FEW,
                eta = Eta.In(1),
            ),
            BusOnRoute(
                vehicleId = VehicleId("V-2"),
                label = "K2",
                atStopSeq = 3,
                status = VehicleStatus.MOVING,
                occupancy = Occupancy.MANY,
                eta = Eta.In(6),
            ),
            BusOnRoute(
                vehicleId = VehicleId("V-3"),
                atStopSeq = 4,
                status = VehicleStatus.MOVING,
            ),
        )

        val lineViews = stopRealtimeViews(
            direction = lineDirection,
            realtime = RouteRealtime(RouteId("1"), DirectionId("0"), vehicles),
        )

        val trafficSegments = mapOf(
            0 to listOf(
                RoadSegment(start = 0.0f, ratio = 0.4f, state = RoadState.NORMAL),
                RoadSegment(start = 0.4f, ratio = 0.6f, state = RoadState.BLOCK),
            ),
            1 to listOf(
                RoadSegment(start = 0.0f, ratio = 0.3f, state = RoadState.BUSY),
                RoadSegment(start = 0.3f, ratio = 0.7f, state = RoadState.NORMAL),
            ),
            2 to listOf(
                RoadSegment(start = 0.0f, ratio = 0.5f, state = RoadState.BUSY),
            ),
        )

        val railwayStops = setOf(StopId("S1"), StopId("S4"))
    }
}
