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

    /** 线路地图页(工单 19):[directionId] 按线路方向匹配,找不到回落首方向;[backendId]/[cityId] 为空 = 主站点解析。 */
    @Serializable
    @SerialName("route_map")
    data class RouteMap(
        val routeId: String,
        val directionId: String,
        val backendId: String? = null,
        val cityId: String? = null,
    ) : AppRoute

    /**
     * 站点地图页(工单 19):[stopId] 主站,[routeId] 可选线路上下文;
     * [backendId]/[cityId] 为空 = 主站点解析。
     */
    @Serializable
    @SerialName("station_map")
    data class StationMap(
        val stopId: String,
        val routeId: String? = null,
        val backendId: String? = null,
        val cityId: String? = null,
    ) : AppRoute

    /** 独立附近地图页(工单 19):用户位置 + 扇出站点,无定位时空态。 */
    @Serializable
    @SerialName("nearby_map")
    data object NearbyMap : AppRoute

    /** 天气全屏页(工单 06;本轮无天气数据源,静态降级占位)。 */
    @Serializable
    @SerialName("weather")
    data object Weather : AppRoute

    @Serializable
    @SerialName("notice")
    data class NoticeDetail(val noticeId: String) : AppRoute

    @Serializable
    @SerialName("about")
    data object About : AppRoute

    /** 隐私政策页(设计稿 166:1128)。 */
    @Serializable
    @SerialName("privacy_policy")
    data object PrivacyPolicy : AppRoute

    /** 用户协议页(设计稿 166:1199)。 */
    @Serializable
    @SerialName("user_agreement")
    data object UserAgreement : AppRoute

    /** 第三方共享信息清单页(如实:当前版本无第三方共享信息)。 */
    @Serializable
    @SerialName("third_party_sharing")
    data object ThirdPartySharing : AppRoute

    /** 已收集个人信息清单页。 */
    @Serializable
    @SerialName("collected_personal_info")
    data object CollectedPersonalInfo : AppRoute

    /** 第三方SDK列表目录页(承载 aboutlibraries 开源库清单)。 */
    @Serializable
    @SerialName("third_party_sdk")
    data object ThirdPartySdk : AppRoute

    /** 设置主页(工单 04 定义,工单 05 起从「我的」页压栈进入)。 */
    @Serializable
    @SerialName("settings")
    data object Settings : AppRoute

    /** 外观设置页(工单 04)。 */
    @Serializable
    @SerialName("appearance_settings")
    data object AppearanceSettings : AppRoute

    /** 通知设置页(工单 04)。 */
    @Serializable
    @SerialName("notification_settings")
    data object NotificationSettings : AppRoute

    /**
     * 下车提醒页(工单 04 预定义路由,工单 13 实现真屏)。
     * [alertId] 非空 = 打开已有提醒;[routeId]/[directionId]/[vehicleId]/[boardingStopId]
     * 为线路详情带入的创建上下文;[backendId]/[cityId] 为站点归属(缺省落主站点)。
     */
    @Serializable
    @SerialName("alight_alert")
    data class AlightAlert(
        val alertId: Long? = null,
        val routeId: String? = null,
        val directionId: String? = null,
        val vehicleId: String? = null,
        val boardingStopId: String? = null,
        val backendId: String? = null,
        val cityId: String? = null,
    ) : AppRoute

    /** 定时通勤推送任务列表(工单 04 预定义路由,工单 14 实现真屏)。 */
    @Serializable
    @SerialName("commute_tasks")
    data object CommuteTasks : AppRoute

    /** 通勤任务编辑页([taskId] 为空 = 新建;工单 14 实现真屏)。 */
    @Serializable
    @SerialName("commute_task_edit")
    data class CommuteTaskEdit(val taskId: Long? = null) : AppRoute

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
