package io.allbus.feature.home

import io.allbus.core.data.FavoriteEntry
import io.allbus.core.data.FavoriteKind
import io.allbus.core.data.RouteRowState
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页纯逻辑:分段状态、问候分档、Q-a 双指标拼接、收藏计数/空态、运营时间判定。 */
class HomeLogicSpec {

    @Test
    fun `home tab defaults to travel and maps segmented index`() {
        assertEquals(HomeTab.TRAVEL, HomeTab.Default)
        assertEquals(HomeTab.TRAVEL, HomeTab.fromIndex(0))
        assertEquals(HomeTab.NEARBY, HomeTab.fromIndex(1))
        assertEquals(HomeTab.TRAVEL, HomeTab.fromIndex(2))
        assertEquals(HomeTab.TRAVEL, HomeTab.fromIndex(-1))
    }

    @Test
    fun `greeting buckets follow time of day`() {
        assertEquals(Greeting.EVENING, greetingFor(0))
        assertEquals(Greeting.EVENING, greetingFor(4))
        assertEquals(Greeting.MORNING, greetingFor(5))
        assertEquals(Greeting.MORNING, greetingFor(11))
        assertEquals(Greeting.AFTERNOON, greetingFor(12))
        assertEquals(Greeting.AFTERNOON, greetingFor(17))
        assertEquals(Greeting.EVENING, greetingFor(18))
        assertEquals(Greeting.EVENING, greetingFor(23))
    }

    @Test
    fun `realtime dual text joins both metrics without middle dot`() {
        val both = realtimeDualText(etaText = "3 分钟", stopsText = "还有 2 站")
        assertFalse(both.isEmpty)
        assertEquals("3 分钟 还有 2 站", both.joined())
        assertFalse(both.joined().orEmpty().contains("·"))
    }

    @Test
    fun `realtime dual text keeps single metric when one is missing`() {
        val etaOnly = realtimeDualText(etaText = "3 分钟", stopsText = null)
        assertEquals("3 分钟", etaOnly.joined())
        assertNull(etaOnly.stops)

        val stopsOnly = realtimeDualText(etaText = "  ", stopsText = "还有 2 站")
        assertEquals("还有 2 站", stopsOnly.joined())
        assertNull(stopsOnly.eta)
    }

    @Test
    fun `realtime dual text is empty when both metrics are missing`() {
        val none = realtimeDualText(etaText = null, stopsText = null)
        assertTrue(none.isEmpty)
        assertNull(none.joined())
    }

    @Test
    fun `favorite route count excludes stop favorites and reports empty state`() {
        val routes = listOf(
            FavoriteEntry(type = FavoriteKind.ROUTE, refId = "B737", name = "B737"),
            FavoriteEntry(type = FavoriteKind.STOP, refId = "s1", name = "科技园②站"),
            FavoriteEntry(type = FavoriteKind.ROUTE, refId = "M245", name = "M245"),
        )
        val state = HomeUiState(favorites = routes)
        assertEquals(2, state.favoriteRouteCount)
        assertEquals(listOf("B737", "M245"), state.favoriteRoutes.map { it.name })
        assertFalse(state.isFavoritesEmpty)
    }

    @Test
    fun `empty or stop-only favorites report empty followed lines`() {
        assertTrue(HomeUiState().isFavoritesEmpty)
        val stopOnly = HomeUiState(
            favorites = listOf(FavoriteEntry(type = FavoriteKind.STOP, refId = "s1", name = "科技园②站")),
        )
        assertEquals(0, stopOnly.favoriteRouteCount)
        assertTrue(stopOnly.isFavoritesEmpty)
    }

    @Test
    fun `service open covers normal and overnight ranges`() {
        val first = LocalTime.of(6, 0)
        val last = LocalTime.of(22, 30)
        assertTrue(isServiceOpen(LocalTime.of(6, 0), first, last))
        assertTrue(isServiceOpen(LocalTime.of(22, 30), first, last))
        assertFalse(isServiceOpen(LocalTime.of(5, 59), first, last))
        assertFalse(isServiceOpen(LocalTime.of(22, 31), first, last))

        val nightFirst = LocalTime.of(22, 0)
        val nightLast = LocalTime.of(5, 0)
        assertTrue(isServiceOpen(LocalTime.of(23, 0), nightFirst, nightLast))
        assertTrue(isServiceOpen(LocalTime.of(4, 0), nightFirst, nightLast))
        assertFalse(isServiceOpen(LocalTime.of(12, 0), nightFirst, nightLast))
    }

    @Test
    fun `boarding stop prefers recorded stop then falls back to first stop`() {
        val stops = listOf(
            StopOnRoute(StopId("s0"), "科技园总站", 0),
            StopOnRoute(StopId("s1"), "世界之窗", 1),
        )
        val withRef = RouteRowState(
            key = "k",
            routeId = RouteId("B737"),
            routeName = "B737",
            refStopId = StopId("s0"),
            refStopName = "科技园总站",
            stops = stops,
        )
        assertEquals("科技园总站", withRef.boardingStopName())
        assertEquals("科技园总站", withRef.copy(refStopName = null).boardingStopName())
        assertEquals("科技园总站", withRef.copy(refStopId = null, refStopName = null).boardingStopName())
    }
}
