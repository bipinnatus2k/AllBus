package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class AllRouteData(
    val TimeStamp: String,
    val RouteList: List<RouteList>,
    val IsNewData: Int
)



