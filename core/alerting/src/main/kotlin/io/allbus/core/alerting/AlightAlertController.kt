package io.allbus.core.alerting

import io.allbus.core.data.RouteRef
import io.allbus.core.data.StopRef
import io.allbus.core.data.TransitClient
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteId
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.StopId
import io.allbus.core.model.TransitError
import io.allbus.core.model.TransitOutcome
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * 一次下车提醒观测:这辆车是否还在线路上、距下车站几站、预计几分钟。
 * [error] 非空表示本轮取数失败(网络/静态数据缺失);调用方(Service)本轮跳过判定,
 * 不把失败计入「车辆消失」计时,避免一次接口抖动把在途提醒误判为结束。
 */
data class AlightObservation(
    val vehicleSeen: Boolean,
    val stopsAway: Int? = null,
    val minutes: Int? = null,
    val error: TransitError? = null,
)

/**
 * 下车提醒控制器:观测线路实时里跟踪的那辆车(工单 13)。
 *
 * 站数来自 `observeRouteRealtime` 的 `BusOnRoute.atStopSeq` 与线路静态数据里下车站的 seq 之差;
 * 预计时间优先取「下车站到站」里这辆车的 eta,取不到再退回路实时的 eta(仅当它正开往下车站)。
 * 每次调用只做一轮观测,轮询节奏由 [AlightAlertService] 决定。
 */
class AlightAlertController(
    private val transit: TransitClient,
    private val clock: Clock = Clock.systemUTC(),
) {

    suspend fun observe(alert: AlightAlert): AlightObservation {
        val routeId = RouteId(alert.routeId)
        val directionId = DirectionId(alert.directionId)
        val direction = when (val outcome = directionOf(alert, routeId, directionId)) {
            is TransitOutcome.Ok -> outcome.value
            is TransitOutcome.Err -> return AlightObservation(vehicleSeen = false, error = outcome.error)
        }
        val alightSeq = direction.stop(StopId(alert.alightStopId))?.seq
            ?: return AlightObservation(
                vehicleSeen = false,
                error = TransitError.Parse("下车站不在方向站点表: ${alert.alightStopId}"),
            )

        val moment = clock.instant()
        val realtime = observeRoute(alert, routeId, directionId)
        return when (realtime) {
            is Realtime.Ready -> observationOf(alert, routeId, realtime, alightSeq, moment)
            Realtime.Empty -> AlightObservation(vehicleSeen = false)
            Realtime.Loading -> AlightObservation(vehicleSeen = false)
            is Realtime.Error -> AlightObservation(vehicleSeen = false, error = realtime.error)
        }
    }

    private suspend fun observationOf(
        alert: AlightAlert,
        routeId: RouteId,
        realtime: Realtime.Ready<RouteRealtime>,
        alightSeq: Int,
        moment: Instant,
    ): AlightObservation {
        val vehicle = realtime.data.vehicles.firstOrNull { it.vehicleId.raw == alert.vehicleId }
            ?: return AlightObservation(vehicleSeen = false)
        val stopsAway = alightSeq - vehicle.atStopSeq
        val minutes = if (alert.mode == AlightTriggerMode.STOPS) {
            null
        } else {
            arrivalsMinutes(alert, routeId, moment)
                ?: if (vehicle.atStopSeq == alightSeq) vehicle.eta?.minutesUntil(moment) else null
        }
        return AlightObservation(vehicleSeen = true, stopsAway = stopsAway, minutes = minutes)
    }

    /** 线路静态数据里的方向(带下车站 seq);取不到/方向不存在 → Err(本轮按取数失败处理)。 */
    private suspend fun directionOf(
        alert: AlightAlert,
        routeId: RouteId,
        directionId: DirectionId,
    ): TransitOutcome<RouteDirection> {
        val outcome = alert.site?.let { transit.route(RouteRef(it, routeId)) } ?: transit.route(routeId)
        return when (outcome) {
            is TransitOutcome.Ok -> outcome.value.direction(directionId)
                ?.let { TransitOutcome.Ok(it) }
                ?: TransitOutcome.Err(TransitError.Parse("方向不存在: ${directionId.raw}"))
            is TransitOutcome.Err -> outcome
        }
    }

    private suspend fun observeRoute(
        alert: AlightAlert,
        routeId: RouteId,
        directionId: DirectionId,
    ): Realtime<RouteRealtime> {
        val flow = alert.site?.let { transit.observeRouteRealtime(RouteRef(it, routeId), directionId) }
            ?: transit.observeRouteRealtime(routeId, directionId)
        return flow.firstSettled()
    }

    /** 下车站到站里这辆车的预计时间;取数失败/没这辆车 → null(按时间的方式本轮不判断)。 */
    private suspend fun arrivalsMinutes(alert: AlightAlert, routeId: RouteId, now: Instant): Int? {
        val stopId = StopId(alert.alightStopId)
        val flow = alert.site?.let { transit.observeStopArrivals(StopRef(it, stopId), routeId) }
            ?: transit.observeStopArrivals(stopId, routeId)
        val arrivals = (flow.firstSettled() as? Realtime.Ready)?.data ?: return null
        val arrival = arrivals.routes
            .firstOrNull { it.route.id == routeId }
            ?.arrivals
            ?.firstOrNull { it.vehicleId?.raw == alert.vehicleId }
        return arrival?.eta?.minutesUntil(now)
    }

    /** 领域 eta → 剩余分钟数(时刻表时间按当前钟换算;文案/未知不给数字)。 */
    private fun Eta.minutesUntil(now: Instant): Int? = when (this) {
        is Eta.In -> minutes
        Eta.AtStop -> 0
        is Eta.Scheduled -> Duration.between(now, time).toMinutes()
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        else -> null
    }
}
