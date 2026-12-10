package io.allbus.feature.stationdetail

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.allbus.core.data.FavoriteRepository
import io.allbus.core.data.TransitClient
import io.allbus.core.database.testing.FakeFavoriteDao
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Capability
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteArrivals
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.VehicleId
import io.allbus.core.testing.FakeBackend
import io.allbus.core.testing.fakeManifest
import io.allbus.core.testing.testClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 站点详情到站行回归:
 * - 整行可点并回调线路 id(原来没有任何点击语义);
 * - 车辆内部哈希 id 不落到界面(chelaile 的 busId 是长串 md5 形态)。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN")
class StationDetailArrivalClickSpec {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `点击到站行回调线路id`() {
        var opened: RouteId? = null
        val hash = "9f8a7c6d5e4b3a219f8a7c6d5e4b3a21"
        val fake = FakeBackend(fakeManifest(capabilities = setOf(Capability.STOP_ARRIVALS)))
        fake.arrivalsHandler = { stopId, _, _ ->
            TransitOutcome.Ok(
                StopArrivals(
                    stop = StopSummary(stopId, "中心站"),
                    routes = listOf(
                        RouteArrivals(
                            route = RouteSummary(RouteId("71"), "71路"),
                            directionId = null,
                            arrivals = listOf(
                                Arrival(vehicleId = VehicleId(hash), eta = Eta.In(4), stopsAway = 2),
                            ),
                        ),
                    ),
                ),
            )
        }
        val vm = StationDetailViewModel(
            transit = client(fake),
            favorites = FavoriteRepository(FakeFavoriteDao()),
            stopId = StopId("s1"),
            routeId = null,
        )

        compose.setContent {
            AllBusTheme(isDynamicColor = false) {
                StationDetailScreen(
                    viewModel = vm,
                    onPinToWidget = { _, _ -> true },
                    onNavigateRoute = { opened = it },
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("arrival/card").fetchSemanticsNodes().isNotEmpty()
        }
        // 内部哈希 id 不应作为车辆行展示
        compose.onAllNodesWithText(hash).assertCountEquals(0)
        compose.onNodeWithTag("arrival/card").performClick()
        compose.runOnIdle { assertEquals("71", opened?.raw) }
    }

    private fun client(backend: FakeBackend): TransitClient = testClient(backend)
}
