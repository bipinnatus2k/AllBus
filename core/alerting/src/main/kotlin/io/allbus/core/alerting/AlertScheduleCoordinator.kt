package io.allbus.core.alerting

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 调度对账的唯一归属(工单 12):收集规则流,增减/启停立即对账定时任务与前台 Service。
 * 此前调度只由设置页的 LaunchedEffect 触发——从线路详情/主页新建的规则在用户进设置页
 * 之前不会被调度;App 启动时本协调器即开始收集,修复该缺口。
 */
class AlertScheduleCoordinator(
    private val context: Context,
    private val rules: AlertRuleRepository,
) {

    private var job: Job? = null

    /** 开始对账(进程级 scope,调用方传入;重复调用无害)。 */
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            rules.enabledRules()
                .map { it.isNotEmpty() }
                .distinctUntilChanged()
                .collect { anyEnabled ->
                    if (anyEnabled) {
                        AlertMonitorWorker.schedule(context)
                        // 前台 Service 立即跟随(旧设置页行为);后台启动被系统拒绝时由
                        // 下一次 15 分钟粗轮询继续尝试,与本轮通知不冲突。
                        runCatching { startArrivalAlertService(context) }
                    } else {
                        AlertMonitorWorker.cancel(context)
                        stopArrivalAlertService(context)
                    }
                }
        }
    }
}
