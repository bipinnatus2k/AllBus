package io.allbus.feature.settings

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** ProfileViewModel:收藏流按类型统计关注线路/关注站点,并驱动「N 条线路」文案数据。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelSpec {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `empty favorites yield zero counts`() = runTest(dispatcher) {
        val vm = ProfileViewModel(FavoriteRepository(FakeFavoriteDao()))
        try {
            vm.uiState.test {
                val state = awaitUntil { it.favoriteRouteCount == 0 && it.favoriteStopCount == 0 }
                assertEquals(ProfileUiState(favoriteRouteCount = 0, favoriteStopCount = 0), state)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `counts routes and stops by favorite type`() = runTest(dispatcher) {
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        favorites.toggleRoute(RouteSummary(RouteId("B737"), "B737"))
        favorites.toggleRoute(RouteSummary(RouteId("M245"), "M245"))
        favorites.toggleRoute(RouteSummary(RouteId("E19"), "E19"))
        favorites.toggleStop(StopSummary(StopId("s1"), "科技园②站"))
        favorites.toggleStop(StopSummary(StopId("s2"), "高新园地铁站"))
        advanceUntilIdle()

        val vm = ProfileViewModel(favorites)
        try {
            vm.uiState.test {
                val state = awaitUntil { it.favoriteRouteCount == 3 && it.favoriteStopCount == 2 }
                // 统计卡两列与「我的关注」右侧「3 条线路」文案的数据源
                assertEquals(3, state.favoriteRouteCount)
                assertEquals(2, state.favoriteStopCount)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun `counts update when favorites change`() = runTest(dispatcher) {
        val favorites = FavoriteRepository(FakeFavoriteDao(), clock = { 1L })
        val route = RouteSummary(RouteId("B737"), "B737")
        favorites.toggleRoute(route)
        advanceUntilIdle()

        val vm = ProfileViewModel(favorites)
        try {
            vm.uiState.test {
                val withRoute = awaitUntil { it.favoriteRouteCount == 1 }
                assertEquals(0, withRoute.favoriteStopCount)

                // 取消关注后「N 条线路」数据回落为 0
                favorites.toggleRoute(route)
                advanceUntilIdle()
                val cleared = awaitUntil { it.favoriteRouteCount == 0 }
                assertEquals(ProfileUiState(), cleared)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private suspend fun app.cash.turbine.ReceiveTurbine<ProfileUiState>.awaitUntil(
        predicate: (ProfileUiState) -> Boolean,
    ): ProfileUiState {
        var state = awaitItem()
        while (!predicate(state)) state = awaitItem()
        return state
    }
}
