package io.allbus.core.model

/**
 * 城市目录项(docs/multi-backend.md §6.1),聚合型后端"我服务哪些城市"的自述。
 *
 * [id] 是该后端内部的城市标识,不透明——勿假设数字/长度/前缀;
 * 跨后端不通用(不同后端的"上海"可以有不同 id)。
 *
 * [center] 缺省 = 该城市无法参与自动选城(只能由用户在设置里手动选)。
 * 这不是缺陷而是数据上限:没有坐标就没有任何可靠的自动判据。
 */
data class CityInfo(
    val id: String,
    val name: String,
    /** 上级区划,用于同名城市消歧(如两个「太平」)。 */
    val region: String? = null,
    val center: GeoPoint? = null,
) {
    init {
        require(id.isNotBlank()) { "CityInfo.id 不能为空白" }
        require(name.isNotBlank()) { "CityInfo.name 不能为空白" }
    }
}
