package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class BusPostion(
    var Longitude: Double,
    var Latitude: Double,
)