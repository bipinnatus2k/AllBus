package io.allbus.core.data

import io.allbus.core.backend.BackendId
import io.allbus.core.backend.CITY_AUTO
import io.allbus.core.model.CityInfo
import io.allbus.core.model.GeoPoint
import io.allbus.core.model.distanceMetersTo
import java.time.Clock

/**
 * 聚合型后端的**自动选城**(docs/multi-backend.md §7.2/§8)。
 *
 * 回答一个问题:用户现在在哪座城 → 这个后端该用哪个 cityId?
 * 判据只有城市目录里的城市中心(离定位最近且不超过 [maxDistanceMeters])。
 *
 * **为什么不做成"在查询时裁决"的并行路由层**:城市选择的唯一真相源是配置
 * (`city.param` 的值,可在设置页看见与修改)。这个模块只产出"自动该填什么",
 * 由宿主在物化 site 时喂进配置——只有一条选择路径,不会出现
 * "配置说上海、路由说北京"的两套状态。
 *
 * 拿不到结论时返回 null(无定位/目录不可用/无城市在阈值内):调用方**不产出 site**,
 * 宁可"未确定城市",也不要拿作者填的默认城市乱查。
 */
class AutoCityResolver(
    private val directories: CityDirectoryRepository,
    private val location: LocationProvider,
    private val clock: Clock,
    /** 城市中心到定位的最大接受距离;超出即"不在这座城"。 */
    private val maxDistanceMeters: Double = DEFAULT_MAX_DISTANCE_METERS,
    /** 结果缓存时长:避免每次扇出都读一次定位与目录(需求是"城市级"精度,不必实时)。 */
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
) {

    private class Cached(val cityId: String?, val atMs: Long)

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    /** 该后端当前应使用的城市;null = 无法自动确定。 */
    suspend fun cityFor(backend: BackendId): String? {
        val now = clock.millis()
        cache[backend.raw]?.let { cached ->
            if (now - cached.atMs < cacheTtlMs) return cached.cityId
        }
        val resolved = resolve(backend)
        cache[backend.raw] = Cached(resolved, now)
        return resolved
    }

    private suspend fun resolve(backend: BackendId): String? {
        val point = location.lastKnownLocation() ?: return null
        val cities = (directories.directory(backend) as? CityDirectory.Ready)?.cities ?: return null
        return nearestCity(cities, point)
    }

    private fun nearestCity(cities: List<CityInfo>, point: GeoPoint): String? =
        cities.asSequence()
            // 无坐标的城市不参与自动选择(只能手选),这不是缺陷而是数据上限
            .mapNotNull { city -> city.center?.let { city to point.distanceMetersTo(it) } }
            .filter { (_, distance) -> distance <= maxDistanceMeters }
            .minByOrNull { (_, distance) -> distance }
            ?.first
            ?.id

    /** 清空缓存:插件启停/目录更新/权限变化后调用。 */
    fun invalidate() = cache.clear()

    companion object {
        /**
         * 城市选择的**唯一优先级规则**(docs/multi-backend.md §7.2):
         * 手动指定永远优先于自动;`@auto`/空白/未设置 → 用自动结果。
         *
         * 单独成函数是为了让这条规则有名字、可测——散在装配处各写一遍时,
         * "手动被自动覆盖"这类 bug 只会表现为"设置改了没用"。
         */
        fun selectCity(stored: String?, auto: String?): String? = when {
            stored.isNullOrBlank() -> auto
            stored == CITY_AUTO -> auto
            else -> stored
        }

        /**
         * 120km:城市级匹配的宽松上限。城市中心之间通常相隔数十公里,
         * 这个阈值既容得下"在城郊",又不会把邻市认成本市;精确到街区不是本功能的目标。
         */
        const val DEFAULT_MAX_DISTANCE_METERS = 120_000.0

        const val DEFAULT_CACHE_TTL_MS = 60_000L
    }
}
