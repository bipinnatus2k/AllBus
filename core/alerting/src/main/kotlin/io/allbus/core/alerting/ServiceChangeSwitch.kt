package io.allbus.core.alerting

import kotlinx.coroutines.flow.Flow

/**
 * 全局「运营变动」开关(通知设置页三开关之一,方案 §3.3)。
 *
 * 后台只依赖这条流,不读 `SettingsStore`:开关的存储归数据层工单,后续在 :app 的
 * Koin 注册处把真实读取接上即可(当前默认「开」)。
 * 语义:关只停推送,公告页照常显示;与任务自身的「推送运营变动」是 AND 关系。
 */
fun interface ServiceChangeSwitch {
    /** true = 允许推送运营变动。 */
    fun enabled(): Flow<Boolean>
}
