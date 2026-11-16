package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class RouteStatusRealtimeInfoListBean(
    var RouteID: Int,
    var RunBusNum: Int,
    var RStaRealTInfoList: List<RStaRealTInfoList>,
    var IsEnd: String? = null,
)

/**
 * Auto-generated: 2023-01-09 12:15:42
 *
 * @author json.cn (i@json.cn)
 * @website http://www.json.cn/java2pojo/
 */
@Serializable
data class RStaRealTInfoList(
    var StationID: String,
    var RStanum: Int,
    var ExpArriveBusStaNum: Int,
    var StopBusStaNum: Int,
    var BusType: Int,
    var MediaRouteName: String? = null,
    var islovebus: String? = null,
)