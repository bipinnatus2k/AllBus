package io.allbus.core.alerting

/**
 * 下车判断的纯函数内核(参照 [AlertMachine],JVM 虚拟时间测试覆盖)。
 *
 * 输入是一次实时观测:这辆车是否还在线路上、距下车站还有几站、预计还有几分钟,
 * 以及距「最近一次看到这辆车」过了多久。输出三种结果之一。
 */
sealed interface AlightDecision {
    /** 继续跟踪,不发通知。 */
    data object Continue : AlightDecision

    /** 触发提醒:站数/时间条件已满足。 */
    data class Notify(val stopsAway: Int?, val minutes: Int?) : AlightDecision

    /** 结束跟踪:车辆过站,或从实时中消失过久。 */
    data object Finish : AlightDecision
}

data class AlightMachine(
    val mode: AlightTriggerMode,
    val stopThreshold: Int,
    val minuteThreshold: Int,
    /** 车辆从实时中消失多久后结束跟踪;避免一趟车永远占着前台服务。 */
    val missingTimeoutMs: Long = DEFAULT_MISSING_TIMEOUT_MS,
) {
    /**
     * 判定规则:
     * - 没看到车:消失未超时 → 继续;超时 → 结束(从 [createdAtMs] 起算的「从未看到」同样适用)。
     * - 看到车但已过下车站(`stopsAway < 0`)→ 结束(坐过站了,提醒没有意义)。
     * - 按站数:剩余站数 ≤ [stopThreshold];按时间:预计分钟数 ≤ [minuteThreshold];
     *   任一条件:两个条件有一个满足即可(缺一个数据时用另一个)。
     * - 条件数据缺失 → 继续(宁可晚提醒,不误提醒)。
     */
    fun decide(
        vehicleSeen: Boolean,
        stopsAway: Int?,
        minutes: Int?,
        msSinceLastSeen: Long,
    ): AlightDecision {
        if (!vehicleSeen) {
            return if (msSinceLastSeen >= missingTimeoutMs) AlightDecision.Finish else AlightDecision.Continue
        }
        if (stopsAway != null && stopsAway < 0) return AlightDecision.Finish
        val stopsReached = stopsAway != null && stopsAway <= stopThreshold
        val timeReached = minutes != null && minutes <= minuteThreshold
        val reached = when (mode) {
            AlightTriggerMode.STOPS -> stopsReached
            AlightTriggerMode.TIME -> timeReached
            AlightTriggerMode.EITHER -> stopsReached || timeReached
        }
        return if (reached) AlightDecision.Notify(stopsAway, minutes) else AlightDecision.Continue
    }

    companion object {
        /** 车辆消失的容忍时长:10 分钟。一趟市内公交的站间间隔通常远小于此。 */
        const val DEFAULT_MISSING_TIMEOUT_MS = 10 * 60 * 1000L
    }
}
