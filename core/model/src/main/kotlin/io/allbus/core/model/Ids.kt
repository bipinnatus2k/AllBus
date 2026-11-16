package io.allbus.core.model

/**
 * 不透明标识符。后端(含插件)可能是 Int、GUID、GTFS id 或字符串拼接,
 * 接缝两侧一律以字符串流动,领域内不允许假设其格式(docs/architecture.md §3)。
 */
@JvmInline
value class RouteId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "RouteId 不能为空" }
    }

    override fun toString(): String = raw
}

@JvmInline
value class StopId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "StopId 不能为空" }
    }

    override fun toString(): String = raw
}

@JvmInline
value class DirectionId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "DirectionId 不能为空" }
    }

    override fun toString(): String = raw
}

@JvmInline
value class VehicleId(val raw: String) {
    init {
        require(raw.isNotEmpty()) { "VehicleId 不能为空" }
    }

    override fun toString(): String = raw
}

data class GeoPoint(val lat: Double, val lon: Double)
