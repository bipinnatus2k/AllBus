package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

/**
 * Auto-generated: 2023-01-20 15:51:41
 *
 * @author json.cn (i@json.cn)
 * @website http://www.json.cn/java2pojo/
 */
@Serializable
data class RouteStatData(
    var IsNewData: String? = null,
    var RouteID: Int? = null,
    var RouteName: String? = null,
    var RouteType: String? = null,
    var SegmentList: List<SegmentList>?,
    var TimeStamp: String? = null,
    var RouteMemo: String? = null,
    var IsBRT: String? = null,
    var BrotherRoute: String? = null,
    var Ismainsub: String? = null,
)

/**
 * Copyright 2023 json.cn
 */
@Serializable
data class SegmentList(
    var SegmentID: Int,
    var SegmentName: String,
    var FirstTime: String,
    var LastTime: String,
    var RoutePrice: String? = null,
    var NormalTimeSpan: Int = 0,
    var PeakTimeSpan: Int = 0,
    var StationList: List<StationNode>,
    var FirtLastShiftInfo: String? = null,
    var FirtLastShiftInfo2: String? = null,
    var Memos: String? = null,
    var RunDirection: String? = null,
    var Baidumapid: String? = null,
    var Amapid: String? = null,
    var DrawType: String? = null,
)

/**
 * Copyright 2023 json.cn
 */

/**
 * Auto-generated: 2023-01-20 15:51:41
 *
 * @author json.cn (i@json.cn)
 * @website http://www.json.cn/java2pojo/
 */
@Serializable
data class StationList(
    var stationID: String? = null,
    var stationName: String? = null,
    var stationNO: String? = null,
    var stationPostion: StationPosition? = null,
    var stationmemo: String? = null,
    var speed: String? = null,
    var dualSerial: Int = 0,
    var stationSort: Int = 0,
    var stationSectionList: String? = null,
)