package io.allbus.core.backend

import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 方向元数据(来自目录/上游归并;站点表待逐方向拉取)。 */
data class DirectionMeta(
    val id: DirectionId,
    val name: String,
    val headsign: String? = null,
    val firstBus: LocalTime? = null,
    val lastBus: LocalTime? = null,
    val fare: String? = null,
)

/**
 * 「逐方向传输」upstream 的编排辅助器(docs/architecture.md §4 方向归一化不变量):
 * 先拿方向目录,再**并行**拉取各方向站点表,合成一次 `routeDetail = 全部方向+有序站点`。
 * 任一方向失败 → 归一该错误(Network/Parse 语义由适配器决定,此处透传首个 Err)。
 * 上游把上/下行建模为两条独立线路时,归并逻辑(按名配对、DirectionId 映射上游 routeId)
 * 在适配器内完成,产出 [DirectionMeta] 列表后同样走本辅助器。
 */
class DirectionAssembler {

    suspend fun assemble(
        directions: List<DirectionMeta>,
        fetchStops: suspend (DirectionId) -> TransitOutcome<List<StopOnRoute>>,
    ): TransitOutcome<List<RouteDirection>> = coroutineScope {
        val results: List<TransitOutcome<List<StopOnRoute>>> = directions
            .map { d ->
                async {
                    try {
                        fetchStops(d.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 适配器异常归一为可重试 Network,不让异常穿过接缝
                        TransitOutcome.Err(TransitError.Network(message = e.message))
                    }
                }
            }
            .awaitAll()
        val firstError = results.firstOrNull { it is TransitOutcome.Err }
        if (firstError != null) {
            return@coroutineScope (firstError as TransitOutcome.Err).let { TransitOutcome.Err(it.error) }
        }
        val stopsList = results.filterIsInstance<TransitOutcome.Ok<List<StopOnRoute>>>().map { it.value }
        TransitOutcome.Ok(
            directions.zip(stopsList) { meta, stops ->
                RouteDirection(
                    id = meta.id,
                    name = meta.name,
                    headsign = meta.headsign,
                    firstBus = meta.firstBus,
                    lastBus = meta.lastBus,
                    fare = meta.fare,
                    stops = stops,
                )
            },
        )
    }
}
