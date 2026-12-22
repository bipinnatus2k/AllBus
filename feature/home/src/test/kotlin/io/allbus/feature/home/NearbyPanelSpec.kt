package io.allbus.feature.home

import io.allbus.core.data.DEFAULT_NEARBY_MAX_DISTANCE_METERS
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.TransitError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 附近面板纯逻辑(工单 07):半径副标题格式化、呈现态判定、站点卡下一班/chips 拼装、
 * 错误类别映射。UI 资源文案在 Preview/截图金标准另行核对。
 */
class NearbyPanelSpec {

    @Test
    fun `radius - actual filter radius is the default nearby radius`() {
        assertEquals(DEFAULT_NEARBY_MAX_DISTANCE_METERS, NEARBY_RADIUS_METERS, 0.0)
        assertEquals(NearbyRadiusLabel.Kilometers("2"), nearbyRadiusLabel(NEARBY_RADIUS_METERS))
    }

    @Test
    fun `radius - km and meters formatting`() {
        assertEquals(NearbyRadiusLabel.Kilometers("2"), nearbyRadiusLabel(2_000.0))
        assertEquals(NearbyRadiusLabel.Kilometers("1.5"), nearbyRadiusLabel(1_500.0))
        assertEquals(NearbyRadiusLabel.Meters(300), nearbyRadiusLabel(300.0))
        assertEquals(NearbyRadiusLabel.Meters(999), nearbyRadiusLabel(999.0))
    }

    @Test
    fun `panel content - permission denied wins over everything`() {
        assertEquals(
            NearbyPanelContent.PERMISSION_DENIED,
            nearbyPanelContent(false, NearbyMode.LOCATION, NearbyErrorKind.NETWORK, nearbyCount = 3),
        )
        assertEquals(
            NearbyPanelContent.PERMISSION_DENIED,
            nearbyPanelContent(false, NearbyMode.FALLBACK, null, nearbyCount = 0),
        )
    }

    @Test
    fun `panel content - error wins over empty only when located`() {
        assertEquals(
            NearbyPanelContent.ERROR,
            nearbyPanelContent(true, NearbyMode.LOCATION, NearbyErrorKind.NETWORK, nearbyCount = 0),
        )
        assertEquals(
            NearbyPanelContent.ERROR,
            nearbyPanelContent(true, NearbyMode.LOCATION, NearbyErrorKind.GENERIC, nearbyCount = 0),
        )
        // FALLBACK(定位未就绪)不把错误伪装成网络态:落空态,按钮重新定位。
        assertEquals(
            NearbyPanelContent.EMPTY,
            nearbyPanelContent(true, NearbyMode.FALLBACK, NearbyErrorKind.NETWORK, nearbyCount = 0),
        )
    }

    @Test
    fun `panel content - empty located and content with stops`() {
        assertEquals(
            NearbyPanelContent.EMPTY,
            nearbyPanelContent(true, NearbyMode.LOCATION, null, nearbyCount = 0),
        )
        assertEquals(
            NearbyPanelContent.CONTENT,
            nearbyPanelContent(true, NearbyMode.LOCATION, null, nearbyCount = 2),
        )
        // 已有缓存站点时不吞数据(FALLBACK 也显示内容)。
        assertEquals(
            NearbyPanelContent.CONTENT,
            nearbyPanelContent(true, NearbyMode.FALLBACK, null, nearbyCount = 1),
        )
    }

    @Test
    fun `error kind - network only for transport failures`() {
        assertEquals(NearbyErrorKind.NETWORK, nearbyErrorKind(TransitError.Network()))
        assertEquals(NearbyErrorKind.GENERIC, nearbyErrorKind(TransitError.Parse()))
        assertEquals(
            NearbyErrorKind.GENERIC,
            nearbyErrorKind(TransitError.Unsupported(Capability.STOP_NEARBY)),
        )
        assertEquals(NearbyErrorKind.GENERIC, nearbyErrorKind(TransitError.Backend("x")))
    }

    @Test
    fun `next minutes - earliest route arrival wins`() {
        val routes = listOf(
            arrivalRow("B737", Eta.In(9)),
            arrivalRow("M245", Eta.In(3)),
            arrivalRow("E19", Eta.In(6)),
        )
        assertEquals(3, nearbyNextMinutes(routes))
    }

    @Test
    fun `next minutes - none when no positive eta`() {
        assertNull(nearbyNextMinutes(emptyList()))
        assertNull(nearbyNextMinutes(listOf(arrivalRow("B737", Eta.AtStop))))
        assertNull(nearbyNextMinutes(listOf(arrivalRow("B737", Eta.Unknown))))
        assertNull(nearbyNextMinutes(listOf(StopArrivalRow(RouteId("1"), "1路", emptyList()))))
    }

    @Test
    fun `route names - distinct in order for chips`() {
        val routes = listOf(
            arrivalRow("B737", Eta.In(3)),
            arrivalRow("M245", Eta.In(6)),
            arrivalRow("B737", Eta.In(9)),
            arrivalRow("E19", Eta.In(9)),
        )
        assertEquals(listOf("B737", "M245", "E19"), nearbyRouteNames(routes))
        assertTrue(nearbyRouteNames(emptyList()).isEmpty())
    }

    @Test
    fun `boarding stop text does not duplicate station suffix`() {
        assertTrue(stopNameEndsWithStation("科技园②站"))
        assertTrue(stopNameEndsWithStation(" 高新园地铁站 "))
        assertFalse(stopNameEndsWithStation("科技园"))
        assertFalse(stopNameEndsWithStation("高新园总站东"))
    }

    private fun arrivalRow(name: String, eta: Eta) = StopArrivalRow(
        routeId = RouteId(name),
        routeName = name,
        arrivals = listOf(Arrival(eta = eta)),
    )
}
