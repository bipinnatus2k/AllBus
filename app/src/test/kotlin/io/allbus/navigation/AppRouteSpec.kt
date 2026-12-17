package io.allbus.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** MochiNavigator 的 String 路由编解码:参数含转义字符也能往返,坏数据返回 null。 */
class AppRouteSpec {

    @Test
    fun `encode decode round trips all destinations`() {
        val routes = listOf(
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
            AppRoute.Weather,
            AppRoute.NoticeDetail("n-1"),
            AppRoute.NoticeDetail("n/\"2"),
            AppRoute.About,
        )
        routes.forEach { route ->
            assertEquals(route, AppRoute.decode(route.encode()))
        }
    }

    @Test
    fun `broken or unknown route decodes to null`() {
        assertNull(AppRoute.decode(""))
        assertNull(AppRoute.decode("not-json"))
        assertNull(AppRoute.decode("""{"type":"unknown"}"""))
    }
}
