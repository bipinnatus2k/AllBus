package io.allbus.feature.routedetail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 线路信息卡头部(徽章 + 起点 → 终点 + 运营状态 + 进度)与派生纯函数。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class RouteMetaBarHeaderSpec {

    @get:Rule
    val compose = createComposeRule()

    private fun setMetaBar(
        serviceOpen: Boolean? = null,
        progress: RouteMetaProgress? = null,
    ) {
        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                RouteMetaBar(
                    routeName = "B737",
                    startName = "科技园总站",
                    endName = "世界之窗",
                    firstBus = LocalTime.of(6, 0),
                    lastBus = LocalTime.of(22, 30),
                    fare = "¥2",
                    onOpenSchedule = {},
                    serviceOpen = serviceOpen,
                    progress = progress,
                )
            }
        }
    }

    @Test
    fun `头部展示徽章起终点运营状态与进度`() {
        setMetaBar(serviceOpen = true, progress = RouteMetaProgress(reached = 11, total = 18))
        compose.onNodeWithText("B737").assertExists()
        compose.onNodeWithText("科技园总站 → 世界之窗").assertExists()
        compose.onNodeWithText("运营中").assertExists()
        compose.onNodeWithText("11 / 18 站").assertExists()
    }

    @Test
    fun `已收班与无实时_只显总站数`() {
        setMetaBar(serviceOpen = false, progress = RouteMetaProgress(reached = null, total = 18))
        compose.onNodeWithText("已收班").assertExists()
        compose.onNodeWithText("18 站").assertExists()
        compose.onAllNodesWithText("运营中").assertCountEquals(0)
    }

    @Test
    fun `首末班缺失且无进度_不渲染状态行`() {
        setMetaBar(serviceOpen = null, progress = null)
        compose.onAllNodesWithText("运营中").assertCountEquals(0)
        compose.onAllNodesWithText("已收班").assertCountEquals(0)
    }

    @Test
    fun `运营状态按首末班判断并支持跨午夜`() {
        val first = LocalTime.of(6, 0)
        val last = LocalTime.of(22, 30)
        assertEquals(true, routeServiceOpen(LocalTime.of(6, 0), first, last))
        assertEquals(true, routeServiceOpen(LocalTime.of(22, 30), first, last))
        assertEquals(false, routeServiceOpen(LocalTime.of(5, 59), first, last))
        assertEquals(false, routeServiceOpen(LocalTime.of(22, 31), first, last))
        val nightFirst = LocalTime.of(23, 0)
        val nightLast = LocalTime.of(4, 0)
        assertEquals(true, routeServiceOpen(LocalTime.of(23, 30), nightFirst, nightLast))
        assertEquals(true, routeServiceOpen(LocalTime.of(3, 0), nightFirst, nightLast))
        assertEquals(false, routeServiceOpen(LocalTime.of(12, 0), nightFirst, nightLast))
        assertNull(routeServiceOpen(LocalTime.NOON, null, last))
        assertNull(routeServiceOpen(LocalTime.NOON, first, null))
    }

    @Test
    fun `进度取前车atStopSeq加一并夹到总站数`() {
        val direction = routeDirection(stopCount = 5)
        val realtime = Realtime.Ready(
            data = RouteRealtime(
                routeId = RouteId("B737"),
                directionId = DirectionId("d1"),
                vehicles = listOf(
                    BusOnRoute(VehicleId("v1"), atStopSeq = 1, status = VehicleStatus.MOVING),
                    BusOnRoute(VehicleId("v2"), atStopSeq = 3, status = VehicleStatus.AT_STOP),
                    BusOnRoute(VehicleId("v3"), atStopSeq = 4, status = VehicleStatus.OFFLINE),
                ),
            ),
            fetchedAtMs = 1L,
        )
        assertEquals(RouteMetaProgress(reached = 4, total = 5), routeMetaProgress(direction, realtime))

        val clamped = Realtime.Ready(
            data = RouteRealtime(
                RouteId("B737"),
                DirectionId("d1"),
                listOf(BusOnRoute(VehicleId("v"), atStopSeq = 9, status = VehicleStatus.MOVING)),
            ),
            fetchedAtMs = 1L,
        )
        assertEquals(RouteMetaProgress(reached = 5, total = 5), routeMetaProgress(direction, clamped))

        val noVehicle = Realtime.Ready(
            data = RouteRealtime(RouteId("B737"), DirectionId("d1"), emptyList()),
            fetchedAtMs = 1L,
        )
        assertEquals(RouteMetaProgress(reached = null, total = 5), routeMetaProgress(direction, noVehicle))
        assertEquals(RouteMetaProgress(reached = null, total = 5), routeMetaProgress(direction, Realtime.Loading))
    }

    private fun routeDirection(stopCount: Int): RouteDirection = RouteDirection(
        id = DirectionId("d1"),
        name = "去程",
        stops = (0 until stopCount).map { StopOnRoute(StopId("s$it"), "站$it", it) },
    )
}
