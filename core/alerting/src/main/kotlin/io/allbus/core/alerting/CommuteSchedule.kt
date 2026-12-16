package io.allbus.core.alerting

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 通勤任务的定时计算(纯函数,JVM 测试覆盖)。
 *
 * 现有 [AlertMonitorWorker] 是 15 分钟周期,做不到准点;通勤推送按「下一次触发时刻」
 * 计算延迟调度一次性任务,每次触发后再算下一次。时间一律按 [ZoneId] 的本地日历计算,
 * 因此跨午夜、跨周末与夏令时都由 `java.time` 处理。
 */
object CommuteSchedule {

    /**
     * 下一次触发时刻;null = 不再有下一次:
     * - 任务未启用;
     * - 「仅一次」任务已经触发过。
     *
     * 规则:
     * - 今天的目标时刻已过(或正好等于 [now])→ 从明天起找,避免同一时刻重复触发;
     * - 每天:明天见;
     * - 工作日:跳过周六周日;
     * - 仅一次:最近的一个未来时刻(到点触发后由调用方停用任务)。
     */
    fun nextTriggerAt(
        task: CommuteTask,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Instant? {
        if (!task.enabled) return null
        if (task.repeat == CommuteRepeat.ONCE && task.lastTriggeredAtMs != null) return null
        // 库里的时刻被写坏时宁可不排期,也不要让 LocalTime 抛异常把对账协程打死
        if (task.hour !in 0..23 || task.minute !in 0..59) return null
        val localNow = now.atZone(zone)
        var candidate = localNow.toLocalDate().atTime(task.hour, task.minute).atZone(zone)
        if (!candidate.isAfter(localNow)) candidate = candidate.plusDays(1)
        return when (task.repeat) {
            CommuteRepeat.DAILY -> candidate.toInstant()
            CommuteRepeat.ONCE -> candidate.toInstant()
            CommuteRepeat.WEEKDAYS -> nextWeekday(candidate).toInstant()
        }
    }

    /**
     * 本次执行是否应当跳过(防 WorkManager 重跑/重复入队导致同一天推送两次):
     * - 「仅一次」任务只要触发过就跳过;
     * - 其余任务上次触发与 [now] 是同一个本地日期就跳过。
     */
    fun alreadyTriggered(
        task: CommuteTask,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val last = task.lastTriggeredAtMs ?: return false
        if (task.repeat == CommuteRepeat.ONCE) return true
        val lastDate = Instant.ofEpochMilli(last).atZone(zone).toLocalDate()
        return lastDate == now.atZone(zone).toLocalDate()
    }

    /**
     * 本次执行是否已经迟到太久(设备关机/重启/严重省电后 WorkManager 补跑):
     * 晚于排期时刻超过 [staleWindowMs] 的旧推送不再发出(早上 7 点的通勤推送不该在晚上 8 点才响),
     * 但本次执行仍视为「触发过」并排下一次。[triggerAtMs] 来自排期时写入的 inputData。
     */
    fun isStale(
        triggerAtMs: Long,
        now: Instant,
        staleWindowMs: Long = DEFAULT_STALE_WINDOW_MS,
    ): Boolean = now.toEpochMilli() - triggerAtMs > staleWindowMs

    /** 从 [candidate] 起找到最近的周一至周五(含当天)。 */
    private fun nextWeekday(candidate: ZonedDateTime): ZonedDateTime {
        var next = candidate
        while (next.dayOfWeek.value > 5) next = next.plusDays(1)
        return next
    }

    /** 迟到容忍窗:30 分钟(到点时进程被杀,短期内被 WorkManager 拉起仍照常推送)。 */
    const val DEFAULT_STALE_WINDOW_MS = 30 * 60 * 1000L
}
