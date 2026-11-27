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
 */
@Serializable
sealed interface AppRoute {
    @Serializable
    @SerialName("main")
    data object Main : AppRoute

    /**
     * 线路详情。[backendId]/[cityId] 指明来源站点(docs/multi-backend.md §10.2);
     * 缺省(null)= 主站点(P3 持久化前的过渡,也是旧深链的兼容路径)。
     */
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
