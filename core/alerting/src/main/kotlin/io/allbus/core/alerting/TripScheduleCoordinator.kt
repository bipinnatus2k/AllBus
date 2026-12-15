package io.allbus.core.alerting

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
                    .collect { anyActive ->
                        if (anyActive) {
                            // Android 12+ 后台启动 FGS 可能被系统拒绝(同到站提醒):
                            // 失败时由用户下一次打开应用/Service 的 START_STICKY 继续。
                            runCatching { startAlightAlertService(context) }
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
}
