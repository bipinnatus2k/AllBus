package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class StationNode(
    val StationID: String = "",
    val StationName: String,
    val StationNO: String = "",
    val StationPostion: StationPosition = StationPosition(0.0f, 0.0f),
    val Stationmemo: String = "",
    val Speed: String? = null,
    val DualSerial: Int = 0,
    val StationSort: Int = 0,
    val StationSectionList: String? = null,
)


@Serializable
data class StationSearchResult(
    var stationID: String,
    var stationName: String,
    var stationMemo: String? = null,
    var longitude: Double = 0.0,
    var latitude: Double = 0.0,
    var routeid: String? = null,
    var subrouteid: String? = null,
    var segmentid: String? = null,
    var distance: Int = 0,
)