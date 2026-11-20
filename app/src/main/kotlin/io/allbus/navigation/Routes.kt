package io.allbus.navigation

import kotlinx.serialization.Serializable

/** 类型安全路由(docs/architecture.md §12)。 */
@Serializable
data object HomeRoute

@Serializable
data object SearchRoute

@Serializable
data class RouteDetailRoute(val routeId: String)

@Serializable
data class StationDetailRoute(val stopId: String, val routeId: String? = null)

/** 主页面板「更多」详情页(收藏/历史/附近,标题取 home_tab_* 资源)。 */
@Serializable
data object FavoriteDetailRoute

@Serializable
data object HistoryDetailRoute

@Serializable
data object NearbyStopDetailRoute

@Serializable
data object NoticesRoute

@Serializable
data object SettingsRoute

@Serializable
data object AboutRoute
