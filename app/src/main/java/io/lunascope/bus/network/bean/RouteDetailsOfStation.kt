package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class RouteDetailsOfStationKt(
    var RouteID: Int = 0,
    var RealtimeInfoList: List<RealtimeInfoListKt> = emptyList(),
    var StationID: String,
    var StationName: String,
    var RouteName: String,
    var EndStaInfo: String,
    var FirstTime: String,
    var LastTime: String,
    var FirtLastShiftInfo: String,
    var FirtLastShiftInfo2: String? = null,
    var MainSubRouteID: String? = null,
    var RoutePrice: String,
)

