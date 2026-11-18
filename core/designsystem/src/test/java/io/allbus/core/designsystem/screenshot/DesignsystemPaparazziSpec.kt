package io.allbus.core.designsystem.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.Paparazzi
import io.allbus.core.designsystem.semantic.ArrivalCard
import io.allbus.core.designsystem.semantic.DirectionSwitcher
import io.allbus.core.designsystem.semantic.EmptyState
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.designsystem.semantic.StopTimeline
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import org.junit.Rule
import org.junit.Test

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
    fun `到站卡片 - 浅色`() = snapshotArrivalCard(isDarkTheme = false)

    @Test
    fun `到站卡片 - 深色`() = snapshotArrivalCard(isDarkTheme = true)

    @Test
    fun `方向切换器 - 浅色`() = snapshotDirectionSwitcher(isDarkTheme = false)

    @Test
    fun `方向切换器 - 深色`() = snapshotDirectionSwitcher(isDarkTheme = true)

    @Test
    fun `空态与错误态 - 浅色`() = snapshotStates(isDarkTheme = false)

    @Test
    fun `空态与错误态 - 深色`() = snapshotStates(isDarkTheme = true)

    private fun snapshot(name: String, isDarkTheme: Boolean, content: @Composable () -> Unit) {
        paparazzi.snapshot(name) {
            // JVM 渲染禁用 dynamic color(需 Android 12 动态取色,金标准必须确定);
            // Surface 铺满全屏,避免金标准混入主题外的窗口底色
            AllBusTheme(isDarkTheme = isDarkTheme, isDynamicColor = false) {
                Surface(Modifier.fillMaxSize()) { content() }
            }
        }
    }

    private fun snapshotTimeline(isDarkTheme: Boolean) = snapshot(
        name = "站点时间线_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        StopTimeline(direction = direction, realtimeViews = realtimeViews, onStopClick = {})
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

    private fun snapshotDirectionSwitcher(isDarkTheme: Boolean) = snapshot(
        name = "方向切换器_${themeSuffix(isDarkTheme)}",
        isDarkTheme = isDarkTheme,
    ) {
        DirectionSwitcher(
            directions = listOf(direction, direction.copy(id = DirectionId("1"), name = "开往汽车站")),
            selected = DirectionId("0"),
            onSelect = {},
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

        // 同一辆车(2 站外驶来,3 分钟到站)映到各站的实时视图
        val bus = BusOnRoute(
            vehicleId = VehicleId("V-201"),
            label = "K1",
            atStopSeq = 2,
            status = VehicleStatus.MOVING,
            occupancy = Occupancy.FEW,
            eta = Eta.In(3),
        )

        val realtimeViews = listOf(
            StopRealtimeView(seq = 0, buses = listOf(bus)),
            StopRealtimeView(seq = 1, buses = listOf(bus)),
            StopRealtimeView(seq = 2, buses = emptyList()),
        )
    }
}
