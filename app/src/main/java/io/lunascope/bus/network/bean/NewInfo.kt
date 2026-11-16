package io.lunascope.bus.network.bean

import kotlinx.serialization.Serializable


@Serializable
data class NewInfo(
    val ID: String,
    val Title: String,
    val Content: String,
    val RealeaseTime: String,
    val RouteID: String = "",
    val StationID: String = "",
    val RealeaseDateTime: String,
    val ContentHtml: String,
    val isTop1: Int? = null,
    val isscroll: Int? = null,
)
