package io.allbus.navigation

import io.allbus.core.backend.BackendId
import io.allbus.core.data.SiteId
import io.allbus.core.data.SiteResolution
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Navigation 3 typed 路由的序列化往返:参数含转义字符也能往返,坏数据解码失败。 */
class AppRouteSpec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val resolved = SiteResolution.Resolved(SiteId(BackendId("b1"), "sz"))

    @Test
    fun `serialization round trips all destinations`() {
        val routes: List<AppRoute> = listOf(
            AppRoute.HomeRoot,
            AppRoute.NoticesRoot,
            AppRoute.ProfileRoot,
            AppRoute.SearchRoot,
            AppRoute.RouteDetail(RouteId("1路/©")),
            AppRoute.RouteDetail(RouteId("r1"), site = resolved),
            AppRoute.StationDetail(StopId("s-1"), routeId = null),
            AppRoute.StationDetail(StopId("s/2"), routeId = RouteId("r\"3"), site = resolved),
            AppRoute.FavoriteDetail(),
            AppRoute.HistoryDetail(),
            AppRoute.NearbyDetail(),
            AppRoute.Secondary.RouteMap(RouteId("1路/©"), DirectionId("0\"down"), site = resolved),
            AppRoute.Secondary.RouteMap(RouteId("r2"), DirectionId("1")),
            AppRoute.Secondary.StationMap(StopId("s-1")),
            AppRoute.Secondary.StationMap(StopId("s/2"), routeId = RouteId("r\"3"), site = resolved),
            AppRoute.Secondary.NearbyMap(),
            AppRoute.Secondary.Weather(),
            AppRoute.Secondary.Weather(mochiSource = "home-weather-card"),
            AppRoute.Secondary.NoticeDetail("n-1"),
            AppRoute.Secondary.NoticeDetail("n/\"2"),
            AppRoute.Secondary.About,
            AppRoute.Secondary.PrivacyPolicy,
            AppRoute.Secondary.UserAgreement,
            AppRoute.Secondary.ThirdPartySharing,
            AppRoute.Secondary.CollectedPersonalInfo,
            AppRoute.Secondary.ThirdPartySdk,
            AppRoute.SettingsDomain.Settings,
            AppRoute.SettingsDomain.AppearanceSettings,
            AppRoute.SettingsDomain.NotificationSettings,
            AppRoute.SettingsDomain.AlightAlert(alertId = 7, routeId = RouteId("r1"), site = resolved),
            AppRoute.SettingsDomain.CommuteTasks(),
            AppRoute.SettingsDomain.CommuteTaskEdit(taskId = 9),
        )
        routes.forEach { route ->
            assertEquals(route, json.decodeFromString<AppRoute>(json.encodeToString(route)))
        }
    }

    @Test
    fun `broken or unknown route fails to decode`() {
        assertThrows(SerializationException::class.java) {
            json.decodeFromString<AppRoute>("")
        }
        assertThrows(SerializationException::class.java) {
            json.decodeFromString<AppRoute>("not-json")
        }
        assertThrows(SerializationException::class.java) {
            json.decodeFromString<AppRoute>("""{"type":"unknown"}""")
        }
    }
}
