package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class RealtimeInfoListKt(
    var BusID: String,
    var BusName: String,
    var ArriveStaName: String,
    var ArriveTime: String,
    var BusPostion: BusPostion,
    var StationID: String,
    var SpaceNum: Int,
    var RunTime: Int,
    var Distance: String? = null,
    var ISLast: Int,
    var SendTime: String? = null,
    var ForeCastInfo1: String,
    var ForeCastInfo2: String,
    var Areaconglevel: String? = null,
    var Bussid: String? = null,
    var Temperature: String? = null,
    var Productid: Int = 0,
    var SubRouteID: Int = 0,
    var LeaveOrStop: Int = 0,
    var islovebus: String? = null,
)