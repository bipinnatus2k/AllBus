package io.allbus.core.alerting

import io.allbus.core.model.Eta
import io.allbus.core.model.StopArrivals
import java.time.Duration
import java.time.Instant

/** 自适应节流的纯策略函数(docs/architecture.md §10)。 */
enum class PollMode { IDLE_SLOW, APPROACH_FAST }

data class SchedulerPolicy(
    /** 粗轮询间隔(WorkManager 周期,分钟)。 */
    val idlePeriodMinutes: Int = 15,
    /** 细轮询间隔(前台 Service,秒)。 */
    val fastPollSeconds: Int = 45,
    /** 预警窗口:某车 eta≤该值(分钟)时切细轮询。 */
    val approachWindowMinutes: Int = 15,
)

object AlertSchedulerPolicy {

    /** 依据最近一次到站快照里的最近 eta,决定粗/细轮询。 */
    fun modeFor(
        arrivals: StopArrivals?,
        policy: SchedulerPolicy = SchedulerPolicy(),
        now: Instant = Instant.now(),
    ): PollMode {
        if (arrivals == null) return PollMode.IDLE_SLOW
        val nearestMinutes = arrivals.routes
            .flatMap { it.arrivals }
            .mapNotNull { arrival ->
                when (val eta = arrival.eta) {
                    is Eta.In -> eta.minutes
                    Eta.AtStop -> 0
                    // 时刻表到站同样参与窗口判断
                    is Eta.Scheduled -> Duration.between(now, eta.time).toMinutes()
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                    else -> null
                }
            }
            .minOrNull() ?: return PollMode.IDLE_SLOW
        return if (nearestMinutes <= policy.approachWindowMinutes) PollMode.APPROACH_FAST else PollMode.IDLE_SLOW
    }
}
