package io.allbus.navigation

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

    @Test
    fun `serialization round trips all destinations`() {
        val routes: List<AppRoute> = listOf(
            AppRoute.Main,
            AppRoute.RouteDetail("1路/©"),
            AppRoute.StationDetail("s-1", routeId = null),
            AppRoute.StationDetail("s/2", routeId = "r\"3"),
            AppRoute.FavoriteDetail,
            AppRoute.HistoryDetail,
            AppRoute.NearbyDetail,
            AppRoute.RouteMap("1路/©", "0\"down", backendId = "b1", cityId = "sz"),
            AppRoute.RouteMap("r2", "1"),
            AppRoute.StationMap("s-1"),
            AppRoute.StationMap("s/2", routeId = "r\"3", backendId = "b1", cityId = null),
            AppRoute.NearbyMap,
            AppRoute.Weather(),
            AppRoute.Weather(mochiSource = "home-weather-card"),
            AppRoute.NoticeDetail("n-1"),
            AppRoute.NoticeDetail("n/\"2"),
            AppRoute.About,
            AppRoute.PrivacyPolicy,
            AppRoute.UserAgreement,
            AppRoute.ThirdPartySharing,
            AppRoute.CollectedPersonalInfo,
            AppRoute.ThirdPartySdk,
            AppRoute.Settings,
            AppRoute.AppearanceSettings,
            AppRoute.NotificationSettings,
            AppRoute.AlightAlert(alertId = 7, routeId = "r1", backendId = "b1", cityId = "sz"),
            AppRoute.CommuteTasks,
            AppRoute.CommuteTaskEdit(taskId = 9),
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
