package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 站点(site)标识:一个后端的**一座城市**的数据命名空间(docs/multi-backend.md §7)。
 *
 * 为什么需要比 [BackendId] 更细的粒度:聚合型后端的 id 只在城市内唯一。车来了型上游的
 * 路线 id 就是线路名("71"),上海与北京都可能有 71 路——没有城市的引用是**假引用**,
 * 切城后会把收藏静默解析成另一座城市的同名线路。
 *
 * [cityId] 为 null = 单城市后端(GTFS 一个 feed 即一城,或未声明 `city` 块的插件)。
 */
@Serializable
data class SiteId(val backendId: BackendId, val cityId: String? = null) {
    override fun toString(): String = if (cityId == null) backendId.raw else "${backendId.raw}@$cityId"

    companion object {
        /**
         * 由持久化/路由里的原始字符串还原;backendId 缺失 → null(调用方按主站点处理)。
         * 这是导航层与数据层之间唯一的转换点,避免各处重复写「空串当 null」的判空。
         */
        fun of(backendId: String?, cityId: String? = null): SiteId? =
            backendId?.takeIf { it.isNotBlank() }?.let {
                SiteId(BackendId(it), cityId?.takeIf(String::isNotBlank))
            }
    }
}

/**
 * 限定线路引用:site + 该站点的线路 id。跨后端/跨城市唯一。
 */
data class RouteRef(val site: SiteId, val routeId: RouteId)

/** 限定站点引用:site + 该站点的站点 id。 */
data class StopRef(val site: SiteId, val stopId: StopId)

/**
 * 站点解算(工单 01:「没有站点」不是 null,是一个明确的状态)。
 *
 * 四种「site 缺席」在数据模型里区分开:
 * - [Primary]「按主站点解析」:旧行/旧深链/漏传的调用方显式表达——读取时落到主站点;
 * - [Resolved] 带具体站点:正常持久化路径。
 * 行池键、行键、收藏键、到站缓存键对 [Primary] 统一落成主站点段(null 语义与旧格式兼容)。
 */
@Serializable
sealed interface SiteResolution {
    /** 按主站点解析:旧行、旧深链、旧通知、故意不带站点的行键。 */
    @Serializable
    @SerialName("primary")
    data object Primary : SiteResolution

    /** 已带站点:多后端之后写入的行/引用。 */
    @Serializable
    @SerialName("resolved")
    data class Resolved(val site: SiteId) : SiteResolution

    companion object {
        /** 持久化两列(backendId/cityId)→ 解算;null backendId = 旧行 → [Primary]。 */
        fun of(backendId: String?, cityId: String?): SiteResolution =
            SiteId.of(backendId, cityId)?.let { Resolved(it) } ?: Primary
    }
}

/**
 * 一次性把 [SiteResolution] 解算成站点 id(工单 04 的统一入口)。
 * 返回 null = Primary 且当前无可用主站点(无激活后端)。
 */
suspend fun SiteResolution.resolveSite(primary: suspend () -> SiteId?): SiteId? = when (this) {
    is SiteResolution.Resolved -> site
    SiteResolution.Primary -> primary()
}

/** 可空站点(旧行/旧路由参数)→ 显式解算:非 null 即 Resolved,null 表达 Primary。 */
fun SiteId?.toResolution(): SiteResolution = this?.let { SiteResolution.Resolved(it) } ?: SiteResolution.Primary

/**
 * 持久化站点身份(Site.kt 语义的唯一派生口):Resolved 时即该站点,Primary 时为 null——
 * Primary 的行键、收藏键、提醒落库身份落空站点段,与旧格式兼容;切城后旧收藏仍按空段命中,不漂移。
 * 同步纯投影,不读主站点、不缓存异步解算结果。
 */
val SiteResolution.persistedSite: SiteId? get() = (this as? SiteResolution.Resolved)?.site

/**
 * 搜索/附近命中:把来源站点与领域摘要配对。
 *
 * 为什么不把归属塞进 [RouteSummary]:那会让每个构造点都要知道来源,且污染领域模型;
 * 命中是**数据层的产物**,归属只在数据层可见。
 */
data class RouteHit(val site: SiteId, val summary: RouteSummary)

data class StopHit(val site: SiteId, val summary: StopSummary)

/**
 * 一个可查询的站点,连同它的后端视图(docs/multi-backend.md §5 接缝裁定)。
 *
 * [backend] 对单城市站点就是原实例(同一引用);对聚合型站点是 `withConfig(cityParam→cityId)`
 * 的派生视图——共享同一个 QuickJS runtime,只是逐调用注入的 config 不同。
 */
data class SiteHandle(
    val site: SiteId,
    val backend: TransitBackend,
)
