package io.allbus.core.plugin

import io.allbus.core.backend.BackendManifest
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.backend.CityDirectoryProvider
import io.allbus.core.backend.CityScopedBackend
import io.allbus.core.backend.LoadedPlugin
import io.allbus.core.backend.Negotiation
import io.allbus.core.backend.ProtocolCodec
import io.allbus.core.backend.ProviderConfig
import io.allbus.core.backend.TransitBackend
import io.allbus.core.model.Capability
import io.allbus.core.model.CityInfo
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareQuery
import io.allbus.core.model.FareQuote
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.Notice
import io.allbus.core.model.Page
import io.allbus.core.model.RouteDetail
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.RouteSummary
import io.allbus.core.model.StationInfo
import io.allbus.core.model.StopArrivals
import io.allbus.core.model.StopId
import io.allbus.core.model.StopSummary
import io.allbus.core.model.TransitOutcome
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * JS 插件 → TransitBackend 适配器(docs/architecture.md §4):
 * 构造 `{v, op, q, config}` 请求 → [LoadedPlugin.call] 原始信封 → [ProtocolCodec] 校验并解码为领域模型。
 * 引擎崩溃在 call 内归一为 parse 信封;本类不吞任何异常。
 */
class PluginBackend(
    internal val plugin: LoadedPlugin,
    override val manifest: BackendManifest,
    private val codec: ProtocolCodec,
    private val config: ProviderConfig,
) : TransitBackend, CityDirectoryProvider, CityScopedBackend {

    private val pluginId: String = manifest.id.raw

    private suspend fun call(op: Capability, q: JsonObject): JsonObject {
        val params = buildJsonObject {
            put("v", Negotiation.HOST_PROTOCOL_MAJOR)
            put("op", op.wireName)
            put("q", q)
            put("config", config.configAsJson())
        }
        return plugin.call(op.wireName, params)
    }

    /**
     * 同一 runtime 的配置视图(docs/multi-backend.md §7.1):聚合型后端切城市 = 覆盖
     * [BackendManifest.cityParam] 那一个键,插件代码零改动(config 本就逐调用进信封)。
     * 无状态、廉价,可按需派生;插件须不在模块级持有城市相关状态(plugin-authoring.md §4.1)。
     */
    override fun withConfig(overrides: Map<String, String>): PluginBackend =
        PluginBackend(plugin, manifest, codec, config.withOverrides(overrides))

    /** 城市目录(docs/multi-backend.md §6.1):q 恒为空——目录请求不得依赖 cityId。 */
    override suspend fun cityDirectory(): TransitOutcome<List<CityInfo>> =
        codec.cityDirectory(call(Capability.CITY_DIRECTORY, JsonObject(emptyMap())), pluginId)

    override suspend fun routeCatalog(query: String?): TransitOutcome<List<RouteSummary>> {
        val raw = call(Capability.ROUTE_CATALOG, buildJsonObject { query?.let { put("query", it) } })
        return codec.routeCatalog(raw, pluginId)
    }

    override suspend fun routeDetail(routeId: RouteId): TransitOutcome<RouteDetail> =
        codec.routeDetail(
            call(Capability.ROUTE_DETAIL, buildJsonObject { put("routeId", routeId.raw) }),
            pluginId,
        )

    override suspend fun routeRealtime(routeId: RouteId, directionId: DirectionId): TransitOutcome<RouteRealtime> =
        codec.routeRealtime(
            call(
                Capability.ROUTE_REALTIME,
                buildJsonObject {
                    put("routeId", routeId.raw)
                    put("directionId", directionId.raw)
                },
            ),
            pluginId,
        )

    override suspend fun stopArrivals(stopId: StopId, routeId: RouteId?, limit: Int?): TransitOutcome<StopArrivals> =
        codec.stopArrivals(
            call(
                Capability.STOP_ARRIVALS,
                buildJsonObject {
                    put("stopId", stopId.raw)
                    routeId?.let { put("routeId", it.raw) }
                    limit?.let { put("limit", it) }
                },
            ),
            pluginId,
        )

    override suspend fun stopSearch(query: String): TransitOutcome<List<StopSummary>> =
        codec.stopSearch(
            call(Capability.STOP_SEARCH, buildJsonObject { put("query", query) }),
            pluginId,
        )

    override suspend fun stopNearby(center: GeoPoint, limit: Int?): TransitOutcome<List<StopSummary>> =
        codec.stopNearby(
            call(
                Capability.STOP_NEARBY,
                buildJsonObject {
                    put("lat", center.lat)
                    put("lon", center.lon)
                    limit?.let { put("limit", it) }
                },
            ),
            pluginId,
        )

    override suspend fun notices(cursor: Int, pageSize: Int): TransitOutcome<Page<Notice>> =
        codec.notices(
            call(
                Capability.NOTICES,
                buildJsonObject {
                    put("cursor", cursor)
                    put("pageSize", pageSize)
                },
            ),
            pluginId,
            cursor,
        )

    override suspend fun stationDetail(stopId: StopId): TransitOutcome<StationInfo> =
        codec.stationDetail(
            call(Capability.STATION_DETAIL, buildJsonObject { put("stopId", stopId.raw) }),
            pluginId,
        )

    override suspend fun fareQuote(query: FareQuery): TransitOutcome<FareQuote> =
        codec.fareQuote(
            call(
                Capability.FARE_QUOTE,
                buildJsonObject {
                    put("fromStopId", query.fromStopId.raw)
                    put("toStopId", query.toStopId.raw)
                    query.routeId?.let { put("routeId", it.raw) }
                    query.directionId?.let { put("directionId", it.raw) }
                    query.riderCategoryId?.let { put("riderCategoryId", it) }
                    query.mediaId?.let { put("mediaId", it) }
                    query.at?.let { put("at", it.toString()) }
                },
            ),
            pluginId,
        )

    override fun toString(): String = "PluginBackend($pluginId)"
}

/**
 * 插件可见配置 = 明文 values + PASSWORD(登录类插件需要原值)。
 * SECRET(hmac 等宿主密钥)只经 host.crypto 按名解析,绝不进入 JS;日志侧不得打印 config。
 *
 * [CITY_AUTO] 哨兵在此剥除(docs/multi-backend.md §7.2):它只属于宿主,物化成具体城市 id 之前
 * 不得以任何形式进入插件——否则插件会把 `"@auto"` 当城市 id 发给上游。剥除后回到"未配置"语义,
 * 插件按自身缺省处理(与实际选城由宿主在物化 site 时完成)。
 */
private fun ProviderConfig.configAsJson(): JsonObject = buildJsonObject {
    values.forEach { (k, v) -> if (v != CITY_AUTO) put(k, v) }
    configSecrets.forEach { (k, v) -> if (v != CITY_AUTO) put(k, v) }
}

/** 覆盖指定键(切城市用);不改 SECRET——那些永进 JS 堆,插件按名经 host.crypto 解析。 */
private fun ProviderConfig.withOverrides(overrides: Map<String, String>): ProviderConfig = copy(
    values = values + overrides.filterKeys { it !in secrets },
    configSecrets = configSecrets + overrides.filterKeys { it in configSecrets },
)
