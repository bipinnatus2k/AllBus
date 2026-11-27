package io.allbus.core.backend

import io.allbus.core.model.CityInfo
import io.allbus.core.model.GeoBounds
import io.allbus.core.model.TransitOutcome

/**
 * 覆盖元数据的来源,决定 UI 怎么表述可信度,也决定路由时的优先级
 * (docs/multi-backend.md §8)。
 */
enum class CoverageSource {
    /** 作者在 manifest `scope.bounds` 显式声明。 */
    DECLARED,

    /** 原生族从已就绪数据派生(GTFS:静态索引里的 stops 包围盒)。 */
    DERIVED,

    /** 聚合型后端的城市目录项带城市中心。 */
    CITY_CENTER,

    /** 无声明时向后端探测(最近站距阈值内)。 */
    PROBED,

    /** 无任何覆盖信息:不参与自动选择,但仍参与扇出。 */
    UNKNOWN,
}

/**
 * 一个后端(或 site)的覆盖描述。这是覆盖路由的唯一输入形状——声明值、派生值、
 * 城市中心、探测值都归一到这里,**只有 [source] 区分可信度**。
 *
 * [bounds] 为 null 时表示"无覆盖信息",不是"覆盖为零":
 * [CoverageSource.PROBED] 且 bounds 非空 = 探测命中的范围;[CoverageSource.UNKNOWN] 则恒为 null。
 */
data class BackendCoverage(
    val bounds: GeoBounds?,
    /** 展示用城市/机构自称名(`scope.city` ?: agencyName ?: manifest.name);供 UI 文案。 */
    val cityLabel: String?,
    val source: CoverageSource,
)

/**
 * 覆盖元数据上报能力:后端可选实现(与 [PreparationReporter]/[StopArrivalsStreaming] 同一惯例),
 * 由 `BackendRegistry` 在协商时采样,供 `CoverageResolver` 裁决(docs/multi-backend.md §6.4)。
 *
 * **同步**:只读已就绪的内存状态,不做 I/O;未就绪时返回 null,就绪后自然变成有值,
 * 因此调用方(路由)必须是 Flow 而非一次性 suspend —— 准备态推进会触发重算。
 */
interface CoverageReporter {
    /** 未就绪或无信息返回 null。 */
    fun coverage(): BackendCoverage?
}

/**
 * 城市目录能力(docs/multi-backend.md §6.1):聚合型后端列出其服务的全部城市。
 *
 * 与 [CoverageReporter]/[PreparationReporter] 同一惯例——[TransitBackend] 六个方法不动,
 * 新能力以可选接口增量接入。**只对声明了 `Capability.CITY_DIRECTORY` 的后端实现**;
 * 未声明能力的后端天然不具备本接口,调用方据 `manifest.capabilities` 判定先于类型判定。
 */
interface CityDirectoryProvider {
    /** 全量目录;失败是值([io.allbus.core.model.TransitOutcome.Err])。 */
    suspend fun cityDirectory(): TransitOutcome<List<CityInfo>>
}

/** 已缓存的目录快照(带取回时刻,供 TTL 判定与"过期但可用"降级)。 */
data class CachedDirectory(
    val cities: List<CityInfo>,
    val fetchedAtMs: Long,
)

/**
 * 目录快照持久化端口(docs/multi-backend.md §6.1)。适配器:DataStore 实现 / 内存(测试)。
 * 只存成功结果——失败不该污染快照。
 */
interface CityDirectoryCache {
    suspend fun load(backendId: BackendId): CachedDirectory?

    suspend fun store(backendId: BackendId, entry: CachedDirectory)
}

/**
 * 聚合型后端的城市配置的"自动"哨兵(docs/multi-backend.md §7.2)。
 * 存进配置里,由宿主在物化 site 时解析成具体城市 id——**插件永远看不到它**。
 * 空值/缺省也视为自动(与显式 `@auto` 等价),便于旧配置无痛升级。
 */
const val CITY_AUTO = "@auto"

/**
 * 可按城市参数派生的后端(docs/multi-backend.md §7.1)。由 [TransitBackend.CityScoped] 语义的
 * 适配器实现——今天只有 JS 插件(PluginBackend),未来任何"一个端点服务多城"的后端同理。
 *
 * 为什么放在 backend 层:数据层(`:core:data`)只知道 `TransitBackend` 接口,看不到
 * `PluginBackend`。派生"同一 runtime、换一份注入 config 的视图"是能力而非插件细节,
 * 因此以接口形式暴露在这个缝上。
 */
interface CityScopedBackend {
    /**
     * 返回注入了 [overrides] 的后端视图:**共享同一底层连接/runtime**,不新建资源。
     * 派生视图与原实例等价可互换,唯一差别是逐调用注入的配置。
     */
    fun withConfig(overrides: Map<String, String>): TransitBackend
}
