package io.allbus.core.alerting

import kotlinx.coroutines.sync.Mutex

/**
 * 前台 Service 与 WorkManager Worker 共用同一进程:串行化「读规则→观测→通知→写回」,
 * 避免两个消费者并发读到同一个 lastNotifiedVehicleId 而重复通知。
 */
internal object AlertCycleGate {
    val mutex = Mutex()
}
