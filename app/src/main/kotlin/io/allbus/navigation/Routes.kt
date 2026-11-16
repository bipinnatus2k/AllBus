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

@Serializable
data object NoticesRoute

@Serializable
data object SettingsRoute

@Serializable
data object AboutRoute
