package io.allbus.widget.glance.details

import io.allbus.core.model.Eta
import io.allbus.core.model.StopArrivals
import kotlinx.serialization.Serializable

/** 小部件缓存的可序列化投影(领域模型零注解,见 docs/architecture.md §3)。 */
@Serializable
data class WidgetCacheData(
    val stopId: String,
    val stopName: String,
    val fetchedAt: Long,
    val lines: List<Line>,
) {
    @Serializable
    data class Line(val routeName: String, val badge: String)

    companion object {
        fun fromDomain(snapshot: StopArrivals, fetchedAt: Long): WidgetCacheData = WidgetCacheData(
            stopId = snapshot.stop.id.raw,
            stopName = snapshot.stop.name,
            fetchedAt = fetchedAt,
            lines = snapshot.routes.take(3).map { route ->
                val arrival = route.arrivals.firstOrNull()
                Line(
                    routeName = route.route.name,
                    badge = when (val eta = arrival?.eta) {
                        is Eta.In -> "${eta.minutes} 分钟"
                        Eta.AtStop -> "即将进站"
                        is Eta.Text -> eta.raw
                        is Eta.Scheduled -> "时刻表"
                        else -> "无信息"
                    },
                )
            },
        )
    }
}
