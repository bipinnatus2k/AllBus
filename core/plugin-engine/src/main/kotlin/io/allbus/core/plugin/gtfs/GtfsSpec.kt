package io.allbus.core.plugin.gtfs

import io.allbus.core.backend.BackendManifest
import io.allbus.core.gtfs.fare.FareTables
import io.allbus.core.model.Capability
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import io.allbus.core.model.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** GTFS-RT feed 声明类别;缺省 = all(合并 feed,解码按字段存在分类)。 */
enum class GtfsFeedKind { VEHICLE_POSITIONS, TRIP_UPDATES, ALERTS, ALL }

/**
 * gtfs 声明块校验与派生(docs/gtfs-native.md §5):派生即真相——capabilities/pollHint 由宿主计算,
 * 作者无法说谎;不支持的字段出现即 Parse 报「此字段不生效」;auth.setting 必须引用 SECRET;
 * 顶层 auth 为缺省,static.auth/feeds[].auth 逐 URL 覆盖(§9)。
 */
class GtfsSpec private constructor(
    val staticUrl: String,
    val staticAuth: AuthSpec?,
    val feeds: List<FeedSpec>,
    val topAuth: AuthSpec?,
    val includeRouteTypes: Set<Int>,
    val attribution: String?,
    val derivedCaps: Set<Capability>,
    val pollHints: Map<Capability, Int>,
    val cacheHours: Long,
) {
    class AuthSpec(val location: Location, val name: String, val settingKey: String) {
        enum class Location { HEADER, QUERY }
    }

    class FeedSpec(val url: String, val kind: GtfsFeedKind, val auth: AuthSpec?)

    companion object {
        const val FAMILY = "allbus.gtfs"

        /** 纯校验(peek 与 load 共用;gtfs 块错误尽早以可读 Parse 出现)。 */
        fun validate(manifest: BackendManifest): TransitOutcome<Unit> =
            ofOutcome(manifest).map { }

        /** 校验 + 解析声明块。 */
        fun ofOutcome(manifest: BackendManifest): TransitOutcome<GtfsSpec> = try {
            TransitOutcome.Ok(ofInner(manifest))
        } catch (e: SpecFailure) {
            TransitOutcome.Err(TransitError.Parse(e.detail))
        }

        /**
         * 票价能力只能在摄入后派生(manifest 无法预知 zip 内容):
         * 任一票价文件存在 → FARE_INFO;v2 产品/leg 规则或 v1 票价存在 → FARE_QUOTE。
         * 由 GtfsBackend 在静态索引就绪时并入 manifest.capabilities。
         */
        fun fareCapabilities(tables: FareTables?): Set<Capability> = buildSet {
            if (tables == null) return@buildSet
            if (tables.hasAnyFareFile || tables.hasV1 || tables.hasV2) add(Capability.FARE_INFO)
            if (tables.hasV2 || tables.hasV1) add(Capability.FARE_QUOTE)
        }

        /** 频率制能力同样只能在摄入后派生(frequencies.txt 是否存在):空 feed 不声明。 */
        fun frequencyCapabilities(hasFrequencies: Boolean): Set<Capability> =
            if (hasFrequencies) setOf(Capability.FREQUENCY_INFO) else emptySet()

        private class SpecFailure(val detail: String) : RuntimeException(detail)

        private fun fail(msg: String): Nothing = throw SpecFailure(msg)

        @Suppress("CyclomaticComplexMethod") // 声明式字段白名单校验
        private fun ofInner(m: BackendManifest): GtfsSpec {
            val raw = m.declaration ?: fail("gtfs 声明块缺失")
            // 未知字段忽略(前向兼容);这些字段在 gtfs 族不生效 → Parse。
            // scope 例外(docs/multi-backend.md §6.3):由 PluginManifestParser 解析进 manifest.scope
            // (作者显式声明覆盖);未声明时宿主从静态索引派生 bbox。city 恒不生效——一个 feed 就是一个城市。
            for (f in listOf("capabilities", "pollHintSeconds", "minHostApi", "city")) {
                if (raw.containsKey(f)) fail("$f 此字段不生效(gtfs 包由宿主派生)")
            }
            val entry = raw.str("entry")
            val net = raw.arr("net")
            if (entry == null && net != null) fail("net 此字段不生效(无 entry 钩子脚本)")

            val settings = raw.arr("settings").orEmpty().mapNotNull { it as? JsonObject }
            for (s in settings) {
                val kind = s.str("kind")
                if (kind != "SECRET") fail("gtfs 包 settings 仅允许 SECRET(${s.str("key")}: $kind)")
            }
            val secretKeys = settings.mapNotNull { it.str("key") }.toSet()

            val staticObj = raw.obj("static") ?: fail("static 缺失(gtfs 包必须有静态包 URL)")
            val staticUrl = staticObj.str("url") ?: fail("static.url 必填")
            if (!staticUrl.startsWith("http://") && !staticUrl.startsWith("https://")) {
                fail("static.url 必须是 http(s) URL")
            }
            val staticAuth = staticObj.obj("auth")?.let { parseAuth(it, secretKeys) }
            val cacheH = staticObj.long("cacheHours") ?: 24L

            val topAuth = raw.obj("auth")?.let { parseAuth(it, secretKeys) }
            val feeds = raw.arr("feeds").orEmpty().mapNotNull { el ->
                val f = el as? JsonObject ?: return@mapNotNull null
                val url = f.str("url") ?: fail("feeds[].url 必填")
                if (!url.startsWith("http://") && !url.startsWith("https://")) fail("feeds[].url 必须是 http(s): $url")
                val kind = when (f.str("kind")) {
                    null, "all" -> GtfsFeedKind.ALL
                    "vehicle_positions" -> GtfsFeedKind.VEHICLE_POSITIONS
                    "trip_updates" -> GtfsFeedKind.TRIP_UPDATES
                    "alerts" -> GtfsFeedKind.ALERTS
                    else -> fail("feeds[].kind 非法: ${f.str("kind")}")
                }
                FeedSpec(url, kind, f.obj("auth")?.let { parseAuth(it, secretKeys) })
            }

            // auth 继承(§9):feed/static 未显式声明 → 顶层 auth 为缺省
            val feedsResolved = feeds.map { if (it.auth == null) FeedSpec(it.url, it.kind, topAuth) else it }
            val staticAuthResolved = staticAuth ?: topAuth

            val includeRouteTypes = raw.obj("include")?.arr("routeTypes").orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.intOrNull }.toSet()
            val attribution = raw.str("attribution")

            // 能力派生:静态恒有六能力(含就近站点与站点层级);站点层级是否真有数据在摄入后才知,
            // 因此始终派生 STATION_DETAIL —— UI 在 StationInfo/平台为空时隐藏区块。
            val caps = mutableSetOf(
                Capability.ROUTE_CATALOG,
                Capability.ROUTE_DETAIL,
                Capability.STOP_ARRIVALS,
                Capability.STOP_SEARCH,
                Capability.STOP_NEARBY,
                Capability.STATION_DETAIL,
            )
            if (feedsResolved.any {
                    it.kind == GtfsFeedKind.VEHICLE_POSITIONS || it.kind == GtfsFeedKind.ALL
                }
            ) {
                caps.add(Capability.ROUTE_REALTIME)
            }
            if (feedsResolved.any { it.kind == GtfsFeedKind.ALERTS || it.kind == GtfsFeedKind.ALL }) {
                caps.add(Capability.NOTICES)
                // GTFS-RT Alert 天然含 informed_entity(线路/站点/方向/行程/机构)与分类/富内容
                caps.add(Capability.NOTICE_SCOPES)
            }
            // 到站可信度增强来自 TU/VP(纯 alerts feed 没有);纯静态包不派生。
            // FREQUENCY_INFO 由摄入后 frequencies.txt 动态并入(见 frequencyCapabilities)。
            // TRIP_MODIFICATIONS 是 FeedEntity 级可选实体:任何 VP/TU/ALL feed 都可能携带,
            // 但实际是否有数据由 UI/引擎按空列表门控(声明只表示有能力)。
            if (feedsResolved.any {
                    it.kind == GtfsFeedKind.VEHICLE_POSITIONS ||
                        it.kind == GtfsFeedKind.TRIP_UPDATES ||
                        it.kind == GtfsFeedKind.ALL
                }
            ) {
                caps.add(Capability.ARRIVAL_DETAILS)
                caps.add(Capability.TRIP_MODIFICATIONS)
            }
            val hints = buildMap {
                if (Capability.ROUTE_REALTIME in caps) put(Capability.ROUTE_REALTIME, 15)
                put(Capability.STOP_ARRIVALS, 15)
                if (Capability.NOTICES in caps) put(Capability.NOTICES, 300)
            }

            return GtfsSpec(
                staticUrl = staticUrl,
                staticAuth = staticAuthResolved,
                feeds = feedsResolved,
                topAuth = topAuth,
                includeRouteTypes = includeRouteTypes,
                attribution = attribution,
                derivedCaps = caps,
                pollHints = hints,
                cacheHours = cacheH,
            )
        }

        private fun parseAuth(obj: JsonObject, secretKeys: Set<String>): GtfsSpec.AuthSpec {
            val location = when (obj.str("in")) {
                "header" -> GtfsSpec.AuthSpec.Location.HEADER
                "query" -> GtfsSpec.AuthSpec.Location.QUERY
                else -> fail("auth.in 必须是 header 或 query")
            }
            val name = obj.str("name") ?: fail("auth.name 必填")
            val setting = obj.str("setting") ?: fail("auth.setting 必填")
            if (setting !in secretKeys) fail("auth.setting 必须指向本 manifest 的 SECRET 设置: $setting")
            return GtfsSpec.AuthSpec(location, name, setting)
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
        private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    }
}
