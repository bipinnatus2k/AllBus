package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable

@Serializable
data class StationPosition(
    val Longitude: Float,
    val Latitude: Float,
)
