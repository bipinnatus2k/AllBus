package io.allbus.core.alerting

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 下车提醒与通勤任务的调度对账(工单 02,参照 [AlertScheduleCoordinator])。
 *
 * - 有进行中的下车提醒 → 保证 [AlightAlertService] 在跑;全部结束 → 停掉 Service;
 * - 每条启用的通勤任务 → 保证有一份下一次触发的一次性排期;停用/删除 → 撤掉。
 *
 * App 启动时由 :app 组合根解析本单例即开始对账;之后规则变化会再对账
 * (与到站提醒同一个思路:调度不再依赖某个界面被打开)。
 */
class TripScheduleCoordinator(
    private val context: Context,
    private val alights: AlightAlertRepository,
    private val commuteTasks: CommuteTaskRepository,
) {

    private var job: Job? = null

    /** 开始对账(进程级 scope,调用方传入;重复调用无害)。 */
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            launch {
                alights.active()
                    .map { it.isNotEmpty() }
                    .distinctUntilChanged()
                    .collectLatest { anyActive ->
                        if (anyActive) {
                            ensureAlightServiceRunning()
                        } else {
                            stopAlightAlertService(context)
                        }
                    }
            }
            launch {
                commuteTasks.enabled()
                    .distinctUntilChanged()
                    .collect { tasks -> CommutePushWorker.reconcile(context, tasks) }
            }
        }
    }

    /**
     * 保证 [AlightAlertService] 被拉起。Android 12+ 后台启动 FGS 会被系统拒绝
     * (例如进程被 Worker 唤醒时):失败后按 [RETRY_INTERVAL_MS] 重试,直到成功或
     * 提醒全部结束(新值到来取消本协程);用户打开 App 后重试即可恢复跟踪,不会因
     * `distinctUntilChanged` 压制而永远不再尝试。
     */
    private suspend fun ensureAlightServiceRunning() {
        while (currentCoroutineContext().isActive) {
            val started = runCatching { startAlightAlertService(context) }.isSuccess
            if (started) return
            delay(RETRY_INTERVAL_MS)
            if (alights.active().first().isEmpty()) return
        }
    }

    private companion object {
        const val RETRY_INTERVAL_MS = 30_000L
    }
}
