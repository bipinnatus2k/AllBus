package io.allbus.navigation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 主导航路由(MochiNavigator 的 String 路由)。
 *
 * MochiNavigator 只保存字符串,这里用一个 @Serializable sealed interface 做类型安全编解码:
 * JSON 里的 `type` 区分目的地,参数(线路/站点 id)按字段承载,避免手拼 URI 时的转义问题。
 * 根路由是 [Main](4 个 Tab 由 MochiNavHost 根页内部承载),其余均为压栈的详情页。
 *
 * 站点必填(工单 02):[RouteDetail]/[StationDetail] 用 [SiteId] 的两列承载归属;
 * 旧深链/旧通知缺站点时由解码侧落到 [io.allbus.core.data.SiteResolution.Primary]
 * (按主站点解析),成为显式状态而不是漏参。
 */
@Serializable
sealed interface AppRoute {
    @Serializable
    @SerialName("main")
    data object Main : AppRoute

    /** 线路详情;[backendId]/[cityId] 为空 = 旧深链 → 按主站点解析(docs §10.2)。 */
    @Serializable
    @SerialName("route")
    data class RouteDetail(
        val routeId: String,
        val backendId: String? = null,
        val cityId: String? = null,
    ) : AppRoute

    @Serializable
    @SerialName("station")
    data class StationDetail(
        val stopId: String,
        val routeId: String? = null,
        val backendId: String? = null,
        val cityId: String? = null,
    ) : AppRoute

    @Serializable
    @SerialName("favorites")
    data object FavoriteDetail : AppRoute

    @Serializable
    @SerialName("history")
    data object HistoryDetail : AppRoute

    @Serializable
    @SerialName("nearby")
    data object NearbyDetail : AppRoute

    @Serializable
    @SerialName("notice")
    data class NoticeDetail(val noticeId: String) : AppRoute

    @Serializable
    @SerialName("about")
    data object About : AppRoute

    fun encode(): String = routeJson.encodeToString(serializer(), this)

    companion object {
        fun decode(raw: String): AppRoute? =
            runCatching { routeJson.decodeFromString(serializer(), raw) }.getOrNull()
    }
}

private val routeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
