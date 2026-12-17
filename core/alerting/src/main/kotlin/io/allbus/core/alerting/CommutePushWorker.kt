package io.allbus.core.alerting

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.allbus.core.data.TransitClient
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 定时通勤推送(设计稿「定时通勤推送」):按「下一次触发时刻」排一个一次性任务,
 * 触发后再为下一次排期。现有 [AlertMonitorWorker] 的 15 分钟周期做不到准点,
 * 这里用一次性任务的 initialDelay 精确到设定的时刻。
 *
 * 重启恢复:WorkManager 自己持久化并跨设备重启重排;App 进程启动时
 * [TripScheduleCoordinator] 再对账一次(任务改动/时钟变化后也能纠正)。
 * 每次执行都重新读库,任务被删除/停用就什么都不做。
 */
class CommutePushWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params), KoinComponent {

    private val transit: TransitClient by inject()
    private val tasks: CommuteTaskRepository by inject()
    private val serviceChanges: ServiceChangeSwitch by inject()
    private val navigation: CommuteNavigation by inject()

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        if (taskId <= 0L) return Result.success()
        // 任务可能已被删除/停用(排期与执行之间),此时静默结束
        val task = tasks.byId(taskId) ?: return Result.success()
        if (!task.enabled) return Result.success()

        val now = Instant.now()
        val triggerAtMs = inputData.getLong(KEY_TRIGGER_AT, -1L)
        try {
            // WorkManager 重跑/重复入队时不要同一天推两次;「仅一次」任务触发过就不再推;
            // 设备关机/重启后补跑且迟到太久也跳过本次推送(仍记触发并排下一次)。
            val stale = triggerAtMs > 0L && CommuteSchedule.isStale(triggerAtMs, now)
            if (!CommuteSchedule.alreadyTriggered(task, now) && !stale) {
                val content = CommutePushComposer(applicationContext, transit, serviceChanges).compose(task, now)
                if (content != null) {
                    AlertNotifications.notifyCommute(
                        context = applicationContext,
                        taskId = task.id,
                        title = content.title,
                        body = content.body,
                        contentIntent = navigation.contentIntent(applicationContext, task),
                    )
                }
                // 即使本轮没组出内容也算触发过:用户设定的是「到点提醒」,不是「有数据才提醒」
                tasks.markTriggered(task.id, now.toEpochMilli())
            } else if (stale) {
                android.util.Log.w(TAG, "通勤推送迟到过久已跳过: task=${task.id} triggerAt=$triggerAtMs now=${now.toEpochMilli()}")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // 单次异常不能把日推链路打断:记录并仍走下面的「排下一次」
            android.util.Log.w(TAG, "通勤推送执行失败: task=${task.id}", e)
        }

        try {
            if (task.repeat == CommuteRepeat.ONCE) {
                // 仅一次:触发后自动停用,不再排下一次
                tasks.setEnabled(task.id, false)
            } else {
                tasks.byId(task.id)?.let { schedule(applicationContext, it, now) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // 排下一次失败:返回 retry 让 WorkManager 稍后重试本次 work(alreadyTriggered 会防重复推送)
            android.util.Log.w(TAG, "通勤推送下次排期失败: task=${task.id}", e)
            return Result.retry()
        }
        return Result.success()
    }

    companion object {
        /** 全部通勤任务的公共 tag(调度对账按它枚举现存排期)。 */
        internal const val TAG = "commute-push"
        private const val KEY_TASK_ID = "taskId"
        private const val KEY_TRIGGER_AT = "triggerAt"
        private const val UNIQUE_PREFIX = "commute-push-"
        private const val TASK_TAG_PREFIX = "commute-task-"
        private const val TRIGGER_TAG_PREFIX = "commute-trigger-"

        /** 为一条任务排下一次;没有下一次(停用/仅一次已触发)时撤掉它的排期。 */
        fun schedule(
            context: Context,
            task: CommuteTask,
            now: Instant = Instant.now(),
            zone: ZoneId = ZoneId.systemDefault(),
        ) {
            val triggerAt = CommuteSchedule.nextTriggerAt(task, now, zone)
            if (triggerAt == null) {
                cancel(context, task.id)
                return
            }
            val request = OneTimeWorkRequestBuilder<CommutePushWorker>()
                .setInitialDelay(
                    Duration.between(now, triggerAt).toMillis().coerceAtLeast(0L),
                    TimeUnit.MILLISECONDS,
                )
                .setInputData(
                    workDataOf(
                        KEY_TASK_ID to task.id,
                        KEY_TRIGGER_AT to triggerAt.toEpochMilli(),
                    ),
                )
                .addTag(TAG)
                .addTag(taskTag(task.id))
                .addTag(triggerTag(triggerAt))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(uniqueName(task.id), ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context, taskId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueName(taskId))
        }

        /**
         * 调度对账(参照 `AlertScheduleCoordinator`):保证每条启用任务恰好有一份
         * 「触发时刻正确」的排期,停用/删除的任务没有排期;App 启动时调用一次。
         *
         * 以 work 的 tag 里记录的任务 id + 目标时刻判断是否已正确,避免每次对账都
         * REPLACE(那会把正在执行的 Worker 取消掉)。**已到点但还没执行的排期要留着**:
         * App 恰好在触发时刻启动时,`nextTriggerAt(now)` 已算到下一次,不能把本次推送当成
         * 过期任务取消。只有「时刻与任务当前设定不一致」(用户改过时间)才撤销。
         */
        suspend fun reconcile(
            context: Context,
            tasks: List<CommuteTask>,
            now: Instant = Instant.now(),
            zone: ZoneId = ZoneId.systemDefault(),
        ) {
            val manager = WorkManager.getInstance(context)
            // WorkManager 的查询是 ListenableFuture;没有编译期的 await 扩展,放到 IO 上阻塞取一次
            val existing = withContext(Dispatchers.IO) { manager.getWorkInfosByTag(TAG).get() }
            val byId = tasks.associateBy { it.id }
            val wanted = tasks.mapNotNull { task ->
                CommuteSchedule.nextTriggerAt(task, now, zone)?.let { task.id to it }
            }
            val kept = mutableSetOf<Long>()
            existing.forEach { info ->
                if (info.state == WorkInfo.State.CANCELLED ||
                    info.state == WorkInfo.State.SUCCEEDED ||
                    info.state == WorkInfo.State.FAILED
                ) {
                    return@forEach
                }
                val taskId = taskIdOf(info)
                val triggerAtMs = triggerAtOf(info)
                val task = taskId?.let(byId::get)
                val wantedAt = wanted.firstOrNull { it.first == taskId }?.second
                val keep = shouldKeep(info, task, triggerAtMs, wantedAt, now, zone)
                if (keep) {
                    taskId?.let(kept::add)
                } else {
                    manager.cancelWorkById(info.id)
                }
            }
            wanted.forEach { (id, _) ->
                if (id !in kept) byId[id]?.let { schedule(context, it, now, zone) }
            }
        }

        /** 现有排期是否仍然有效(见 [reconcile] 的说明)。 */
        private fun shouldKeep(
            info: WorkInfo,
            task: CommuteTask?,
            triggerAtMs: Long?,
            wantedAt: Instant?,
            now: Instant,
            zone: ZoneId,
        ): Boolean {
            if (info.state == WorkInfo.State.RUNNING) return true
            if (task == null || wantedAt == null || triggerAtMs == null) return false
            val wantedMs = wantedAt.toEpochMilli()
            if (triggerAtMs == wantedMs) return true
            // 已到点且时刻与任务当前设定一致:等待执行(可能是刚启动时的本次推送)
            return triggerAtMs <= now.toEpochMilli() && matchesTaskTime(triggerAtMs, task, zone)
        }

        /** 排期时刻的本地「时:分」是否等于任务当前设定(用于识别用户改过时间)。 */
        private fun matchesTaskTime(triggerAtMs: Long, task: CommuteTask, zone: ZoneId): Boolean {
            val local = Instant.ofEpochMilli(triggerAtMs).atZone(zone)
            return local.hour == task.hour && local.minute == task.minute
        }

        private fun taskIdOf(info: WorkInfo): Long? = info.tags
            .firstOrNull { it.startsWith(TASK_TAG_PREFIX) }
            ?.removePrefix(TASK_TAG_PREFIX)
            ?.toLongOrNull()

        private fun triggerAtOf(info: WorkInfo): Long? = info.tags
            .firstOrNull { it.startsWith(TRIGGER_TAG_PREFIX) }
            ?.removePrefix(TRIGGER_TAG_PREFIX)
            ?.toLongOrNull()

        private fun uniqueName(taskId: Long): String = "$UNIQUE_PREFIX$taskId"

        private fun taskTag(taskId: Long): String = "$TASK_TAG_PREFIX$taskId"

        private fun triggerTag(triggerAt: Instant): String = "$TRIGGER_TAG_PREFIX${triggerAt.toEpochMilli()}"
    }
}
