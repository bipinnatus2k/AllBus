package io.allbus.widget.glance.details

import io.allbus.core.model.Eta
import io.allbus.core.model.StopArrivals
import kotlinx.serialization.Serializable

/**
 * 小部件缓存的可序列化投影(领域模型零注解,见 docs/architecture.md §3)。
 * 只存结构化 ETA,渲染时再按当前 locale 取文案——避免把中文写死进 Room。
 */
@Serializable
data class WidgetCacheData(
    val stopId: String,
    val routeId: String? = null,
    val stopName: String,
    val fetchedAt: Long,
    val lines: List<Line>,
) {
    @Serializable
    data class Line(
        val routeName: String,
        val etaMinutes: Int? = null,
        val atStop: Boolean = false,
        val scheduledAtEpochMs: Long? = null,
        val text: String? = null,
        /** 旧版缓存字段,仅用于向后兼容读取。 */
        val badge: String? = null,
    )

    companion object {
        fun fromDomain(snapshot: StopArrivals, routeId: String?, fetchedAt: Long): WidgetCacheData =
            WidgetCacheData(
                stopId = snapshot.stop.id.raw,
                routeId = routeId,
                stopName = snapshot.stop.name,
                fetchedAt = fetchedAt,
                lines = snapshot.routes.take(3).map { route ->
                    val arrival = route.arrivals.firstOrNull()
                    Line(
                        routeName = route.route.name,
                        etaMinutes = (arrival?.eta as? Eta.In)?.minutes,
                        atStop = arrival?.eta == Eta.AtStop,
                        scheduledAtEpochMs = (arrival?.eta as? Eta.Scheduled)?.time?.toEpochMilli(),
                        text = (arrival?.eta as? Eta.Text)?.raw,
                    )
                },
            )
    }
}
