package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class RouteList(
    var RouteID: Int,
    var RouteName: String,
    var IsHaveSubRouteCombine: String? = null,
    var RouteNameExt: String,
    var SubRouteName: String? = null,
)
