package io.allbus.core.alerting

import io.allbus.core.data.SiteId
import io.allbus.core.database.AlightAlertEntity

/** 提醒方式:按站数、按时间、两者任一。 */
enum class AlightTriggerMode {
    /** 剩余站数 ≤ 阈值时提醒。 */
    STOPS,

    /** 预计到达分钟数 ≤ 阈值时提醒。 */
    TIME,

    /** 两个条件任一满足就提醒。 */
    EITHER,
}

/** 下车提醒的状态:进行中 → 已提醒 / 已结束。只有 [ACTIVE] 进入跟踪。 */
enum class AlightAlertStatus {
    ACTIVE,
    TRIGGERED,
    FINISHED,
}

/**
 * 下车提醒(设计稿「单次行程」)的领域类型(工单 13/14 的界面只见它,不见数据库实体)。
 *
 * 一程一行:用户在线路详情选一辆车和一个下车站,[vehicleId] 锁定这辆车,
 * [stopThreshold]/[minuteThreshold] 按 [mode] 生效。提醒发出后状态变 [AlightAlertStatus.TRIGGERED];
 * 车辆过站或从实时中消失过久则变 [AlightAlertStatus.FINISHED]。
 *
 * [lastSeenAtMs] 是「最近一次在实时里看到这辆车」的时刻;车辆消失的计时从这里算,
 * 从未看到过则从 [createdAtMs] 算。
 */
data class AlightAlert(
    val id: Long = 0,
    val site: SiteId? = null,
    val routeId: String,
    val routeName: String,
    val directionId: String,
    val vehicleId: String,
    val boardingStopId: String,
    val boardingStopName: String,
    val alightStopId: String,
    val alightStopName: String,
    val mode: AlightTriggerMode = AlightTriggerMode.STOPS,
    val stopThreshold: Int = 2,
    val minuteThreshold: Int = 3,
    val vibrate: Boolean = true,
    val showOnLockScreen: Boolean = true,
    val createdAtMs: Long = 0,
    val lastSeenAtMs: Long? = null,
    val status: AlightAlertStatus = AlightAlertStatus.ACTIVE,
)

internal fun AlightAlertEntity.toAlert() = AlightAlert(
    id = id,
    site = SiteId.of(backendId, cityId),
    routeId = routeId,
    routeName = routeName,
    directionId = directionId,
    vehicleId = vehicleId,
    boardingStopId = boardingStopId,
    boardingStopName = boardingStopName,
    alightStopId = alightStopId,
    alightStopName = alightStopName,
    mode = triggerModeOf(triggerMode),
    stopThreshold = stopThreshold,
    minuteThreshold = minuteThreshold,
    vibrate = vibrate,
    showOnLockScreen = showOnLockScreen,
    createdAtMs = createdAt,
    lastSeenAtMs = lastSeenAt,
    status = statusOf(status),
)

internal fun AlightAlert.toEntity() = AlightAlertEntity(
    id = id,
    routeId = routeId,
    routeName = routeName,
    directionId = directionId,
    vehicleId = vehicleId,
    boardingStopId = boardingStopId,
    boardingStopName = boardingStopName,
    alightStopId = alightStopId,
    alightStopName = alightStopName,
    triggerMode = mode.name.lowercase(),
    stopThreshold = stopThreshold,
    minuteThreshold = minuteThreshold,
    vibrate = vibrate,
    showOnLockScreen = showOnLockScreen,
    createdAt = createdAtMs,
    lastSeenAt = lastSeenAtMs,
    status = status.name.lowercase(),
    backendId = site?.backendId?.raw,
    cityId = site?.cityId,
)

/**
 * 列里存枚举的小写名(`active`/`stops`,与表注释一致);读到未知值(手工改库/降级)时
 * 退回安全默认,而不是让整条流的解析崩溃。
 */
private fun triggerModeOf(raw: String): AlightTriggerMode =
    AlightTriggerMode.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        ?: AlightTriggerMode.STOPS

/** 未知状态按「已结束」处理:不跟踪一条看不懂的提醒。 */
private fun statusOf(raw: String): AlightAlertStatus =
    AlightAlertStatus.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        ?: AlightAlertStatus.FINISHED
