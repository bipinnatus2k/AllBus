package io.allbus.feature.alert

import io.allbus.core.alerting.AlightAlert
import io.allbus.core.alerting.AlightObservation
import io.allbus.core.alerting.AlightTriggerMode
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import kotlin.math.abs

// 下车提醒页的纯逻辑(工单 13):无 Android 依赖,可直接单测。
// 站序口径见 .scratch/v3-alignment/map.md:seq 0 起始、沿行进方向递增,
// 因此「上车站之后」= seq > boardingSeq。

/** 可选的按站数阈值(设计稿「按站数」右侧取值未取到;取 1..6 站,覆盖下一站到较远站)。 */
val AlightStopThresholdOptions: List<Int> = (1..6).toList()

/** 可选的按时间阈值(设计稿「按时间」右侧取值未取到;取 1/2/3/5/10 分钟)。 */
val AlightMinuteThresholdOptions: List<Int> = listOf(1, 2, 3, 5, 10)

/** 提醒方式分段顺序(照设计稿:按站数 / 按时间 / 任一条件)。 */
val AlightTriggerModeOrder: List<AlightTriggerMode> = listOf(
    AlightTriggerMode.STOPS,
    AlightTriggerMode.TIME,
    AlightTriggerMode.EITHER,
)

/** 新建提醒的默认阈值(与 core:alerting 的 AlightAlert 默认值一致)。 */
const val DEFAULT_ALIGHT_STOP_THRESHOLD: Int = 2
const val DEFAULT_ALIGHT_MINUTE_THRESHOLD: Int = 3

/** 页面可见期间的轮询间隔(工单要求 10–15 秒)。 */
const val ALIGHT_HINT_POLL_INTERVAL_MS: Long = 12_000L

/** 提醒方式 → 分段文案资源(界面拼文案,纯逻辑不写死语言)。 */
fun alightTriggerModeLabelRes(mode: AlightTriggerMode): Int = when (mode) {
    AlightTriggerMode.STOPS -> R.string.alight_mode_stops
    AlightTriggerMode.TIME -> R.string.alight_mode_time
    AlightTriggerMode.EITHER -> R.string.alight_mode_either
}

// ── 车辆与下车站选择 ────────────────────────────────────────────────────────────

/**
 * 下车站候选:方向站点中排在上车站之后的站(seq > 上车站 seq)。
 * 上车站不在该方向站点表 → 空列表(无候选,不能创建)。
 */
fun alightStopOptions(direction: RouteDirection, boardingStopId: StopId): List<StopOnRoute> {
    val boarding = direction.stop(boardingStopId) ?: return emptyList()
    return direction.stops.filter { it.seq > boarding.seq }
}

/** 默认下车站:上车站的下一站(候选项第一个;若上车站是终点站则无默认值)。 */
fun defaultAlightStop(options: List<StopOnRoute>): StopOnRoute? = options.firstOrNull()

/** 下车站必须严格排在上车站之后(不允许选上车站或其之前)。 */
fun isValidAlightStop(direction: RouteDirection, boardingStopId: StopId, alightStopId: StopId): Boolean {
    val boarding = direction.stop(boardingStopId) ?: return false
    val alight = direction.stop(alightStopId) ?: return false
    return alight.seq > boarding.seq
}

/**
 * 默认跟踪车辆:atStopSeq 与上车站 seq 最近的一辆。
 * 距离相同优先尚未过站的(未过站比已过站更有跟踪意义),再按 atStopSeq / vehicleId 定序保证稳定。
 */
fun nearestAlightVehicle(vehicles: List<BusOnRoute>, boardingSeq: Int): BusOnRoute? =
    vehicles.minWithOrNull(
        compareBy<BusOnRoute>(
            { abs(it.atStopSeq - boardingSeq) },
            { if (it.atStopSeq > boardingSeq) 1 else 0 },
            { it.atStopSeq },
            { it.vehicleId.raw },
        ),
    )

/** 创建上下文带了指定车辆且仍在车辆列表中 → 用它;否则回退离上车站最近的一辆。 */
fun defaultAlightVehicle(
    vehicles: List<BusOnRoute>,
    boardingSeq: Int,
    preferredVehicleId: String? = null,
): BusOnRoute? =
    preferredVehicleId?.let { id -> vehicles.firstOrNull { it.vehicleId.raw == id } }
        ?: nearestAlightVehicle(vehicles, boardingSeq)

// ── 创建校验 ────────────────────────────────────────────────────────────────────

/** 创建/开启按钮不可用的原因(界面映射到资源文案并禁用开启按钮)。 */
enum class AlightCreateBlocker {
    VEHICLES_LOADING,
    NO_VEHICLES,
    NO_ALIGHT_STOPS,
    NO_VEHICLE_SELECTED,
    NO_ALIGHT_STOP_SELECTED,
}

/** 创建参数校验:缺少车辆/下车站、无车可跟踪、上车站即终点站都会禁用开启。 */
fun alightCreateBlocker(
    vehicleId: String?,
    alightStopId: String?,
    vehicles: List<BusOnRoute>,
    alightStops: List<StopOnRoute>,
    vehiclesLoading: Boolean = false,
): AlightCreateBlocker? = when {
    vehiclesLoading -> AlightCreateBlocker.VEHICLES_LOADING
    vehicles.isEmpty() -> AlightCreateBlocker.NO_VEHICLES
    alightStops.isEmpty() -> AlightCreateBlocker.NO_ALIGHT_STOPS
    vehicles.none { it.vehicleId.raw == vehicleId } -> AlightCreateBlocker.NO_VEHICLE_SELECTED
    alightStops.none { it.stopId.raw == alightStopId } -> AlightCreateBlocker.NO_ALIGHT_STOP_SELECTED
    else -> null
}

// ── 摘要提示 ────────────────────────────────────────────────────────────────────

/**
 * 行程摘要卡上的剩余提示(结构化值;中文/英文文案由界面资源拼,设计原文见 design-reference)。
 * 取不到车/取数失败 → [Waiting](界面显示「等待车辆实时」降级文案)。
 */
sealed interface AlightHint {
    data class Both(val stops: Int, val minutes: Int) : AlightHint
    data class Stops(val stops: Int) : AlightHint
    data class Minutes(val minutes: Int) : AlightHint
    data object AtStop : AlightHint
    data object Waiting : AlightHint
}

/** 把 AlightAlertController 的一轮观测转成剩余提示。 */
fun alightHint(observation: AlightObservation?): AlightHint {
    if (observation == null || observation.error != null || !observation.vehicleSeen) {
        return AlightHint.Waiting
    }
    val stops = observation.stopsAway?.coerceAtLeast(0)
    val minutes = observation.minutes?.coerceAtLeast(0)
    return when {
        stops == 0 || minutes == 0 -> AlightHint.AtStop
        stops != null && minutes != null -> AlightHint.Both(stops, minutes)
        stops != null -> AlightHint.Stops(stops)
        minutes != null -> AlightHint.Minutes(minutes)
        else -> AlightHint.Waiting
    }
}

// ── 页面状态 ────────────────────────────────────────────────────────────────────

/** 下车提醒页 UI 状态(创建上下文 / 已有行程 / 空态 / 错误)。 */
sealed interface AlightAlertUiState {
    data object Loading : AlightAlertUiState
    data object Empty : AlightAlertUiState
    data object NotFound : AlightAlertUiState

    /** 创建上下文无效(缺上车站/方向)或线路静态数据加载失败。 */
    data class Error(
        val error: TransitError? = null,
        val invalidContext: Boolean = false,
    ) : AlightAlertUiState

    /** 从线路详情进入的创建态:已加载上车站/候选下车站/车辆列表。 */
    data class Create(
        val routeName: String,
        val boardingStopName: String,
        val boardingSeq: Int,
        val alightStops: List<StopOnRoute>,
        val selectedAlightStopId: String?,
        val vehicles: List<BusOnRoute>,
        val selectedVehicleId: String?,
        val vehiclesLoading: Boolean = false,
    ) : AlightAlertUiState {
        val selectedVehicle: BusOnRoute?
            get() = vehicles.firstOrNull { it.vehicleId.raw == selectedVehicleId }

        val selectedAlightStop: StopOnRoute?
            get() = alightStops.firstOrNull { it.stopId.raw == selectedAlightStopId }

        val blocker: AlightCreateBlocker?
            get() = alightCreateBlocker(
                vehicleId = selectedVehicleId,
                alightStopId = selectedAlightStopId,
                vehicles = vehicles,
                alightStops = alightStops,
                vehiclesLoading = vehiclesLoading,
            )

        val canCreate: Boolean get() = blocker == null
    }

    /** 已有行程(进行中 / 已提醒 / 已结束)。 */
    data class Trip(val alert: AlightAlert) : AlightAlertUiState
}
