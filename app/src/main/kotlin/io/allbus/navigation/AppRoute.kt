package io.allbus.navigation

import androidx.navigation3.runtime.NavKey
import io.allbus.core.data.SiteResolution
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.VehicleId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import ui.feice.mochi.navigation.MochiNavKey

/**
 * 主导航路由(Navigation 3 的 typed NavKey)。
 *
 * 每栈的根是本密封族的一员([HomeRoot] 等),详情页压栈。参数一律强类型:线路/站点/方向用值类 id,
 * 站点归属用 [SiteResolution](Primary = 主站点;旧深链/旧通知在解析入口就落成它,成为显式状态)。
 *
 * 同栈同目的地二次入栈靠 [instanceId] 破等值:Navigation 3 里等值 key 即同一目的地实例,
 * 同 contentKey 会共享同一 ViewModelStore——详情页每次入栈都是新实例,故每个可重复入栈的路由
 * 自带随机实例键,跨栈/同栈再入都不串台。不可重复入栈的页(设置/关于/根)没有此字段。
 */
@Serializable
sealed interface AppRoute : NavKey {
    /** 首页栈根。 */
    @Serializable
    @SerialName("home_root")
    data object HomeRoot : AppRoute

    /** 公告栈根。 */
    @Serializable
    @SerialName("notices_root")
    data object NoticesRoot : AppRoute

    /** 「我的」栈根。 */
    @Serializable
    @SerialName("profile_root")
    data object ProfileRoot : AppRoute

    /** 搜索栈根。 */
    @Serializable
    @SerialName("search_root")
    data object SearchRoot : AppRoute

    @Serializable
    @SerialName("route")
    data class RouteDetail(
        val routeId: RouteId,
        val site: SiteResolution = SiteResolution.Primary,
        val instanceId: String = randomInstanceId(),
    ) : AppRoute

    @Serializable
    @SerialName("station")
    data class StationDetail(
        val stopId: StopId,
        val routeId: RouteId? = null,
        val site: SiteResolution = SiteResolution.Primary,
        val instanceId: String = randomInstanceId(),
    ) : AppRoute

    @Serializable
    @SerialName("favorites")
    data class FavoriteDetail(val instanceId: String = randomInstanceId()) : AppRoute

    @Serializable
    @SerialName("history")
    data class HistoryDetail(val instanceId: String = randomInstanceId()) : AppRoute

    @Serializable
    @SerialName("nearby")
    data class NearbyDetail(val instanceId: String = randomInstanceId()) : AppRoute

    /**
     * 次级域路由的收口标记:地图三屏、公告详情、关于五文档与天气共用同一标记,
     * 让分派函数的 [when] 在类型层面穷尽——新增次级路由漏接线时编译期即报错,不靠 else 兜底。
     */
    @Serializable
    sealed interface Secondary : AppRoute {
        @Serializable
        @SerialName("route_map")
        data class RouteMap(
            val routeId: RouteId,
            val directionId: DirectionId,
            val site: SiteResolution = SiteResolution.Primary,
            val instanceId: String = randomInstanceId(),
        ) : Secondary

        @Serializable
        @SerialName("station_map")
        data class StationMap(
            val stopId: StopId,
            val routeId: RouteId? = null,
            val site: SiteResolution = SiteResolution.Primary,
            val instanceId: String = randomInstanceId(),
        ) : Secondary

        @Serializable
        @SerialName("nearby_map")
        data class NearbyMap(val instanceId: String = randomInstanceId()) : Secondary

        @Serializable
        @SerialName("notice")
        data class NoticeDetail(
            val noticeId: String,
            val instanceId: String = randomInstanceId(),
        ) : Secondary

        @Serializable
        @SerialName("about")
        data object About : Secondary

        @Serializable
        @SerialName("privacy_policy")
        data object PrivacyPolicy : Secondary

        @Serializable
        @SerialName("user_agreement")
        data object UserAgreement : Secondary

        @Serializable
        @SerialName("third_party_sharing")
        data object ThirdPartySharing : Secondary

        @Serializable
        @SerialName("collected_personal_info")
        data object CollectedPersonalInfo : Secondary

        @Serializable
        @SerialName("third_party_sdk")
        data object ThirdPartySdk : Secondary

        @Serializable
        @SerialName("weather")
        data class Weather(
            override val mochiSource: String? = null,
            val instanceId: String = randomInstanceId(),
        ) : Secondary, MochiNavKey
    }

    /** 设置域路由的收口标记:与 [Secondary] 同理,让设置域分派在类型层面穷尽。 */
    @Serializable
    sealed interface SettingsDomain : AppRoute {
        @Serializable
        @SerialName("settings")
        data object Settings : SettingsDomain

        @Serializable
        @SerialName("appearance_settings")
        data object AppearanceSettings : SettingsDomain

        @Serializable
        @SerialName("notification_settings")
        data object NotificationSettings : SettingsDomain

        @Serializable
        @SerialName("alight_alert")
        data class AlightAlert(
            val alertId: Long? = null,
            val routeId: RouteId? = null,
            val directionId: DirectionId? = null,
            val vehicleId: VehicleId? = null,
            val boardingStopId: StopId? = null,
            val site: SiteResolution = SiteResolution.Primary,
            val instanceId: String = randomInstanceId(),
        ) : SettingsDomain

        @Serializable
        @SerialName("commute_tasks")
        data class CommuteTasks(val instanceId: String = randomInstanceId()) : SettingsDomain

        @Serializable
        @SerialName("commute_task_edit")
        data class CommuteTaskEdit(
            val taskId: Long? = null,
            val instanceId: String = randomInstanceId(),
        ) : SettingsDomain
    }
}

private fun randomInstanceId(): String = java.util.UUID.randomUUID().toString()
