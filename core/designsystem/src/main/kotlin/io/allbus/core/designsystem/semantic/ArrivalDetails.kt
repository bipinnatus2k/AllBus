package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.CarriageOccupancy
import io.allbus.core.model.Congestion
import io.allbus.core.model.Eta
import io.allbus.core.model.FrequencyInfo
import io.allbus.core.model.VehicleId
import io.allbus.core.model.WheelchairAccessibility
import kotlin.math.abs
import kotlin.math.ceil
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 到站/车辆增强信息的小规格(docs/gtfs-native.md §7.2;GTFS-RT 可选字段)。
 * 纯函数产出规格,Composable 只负责资源文案——JVM 可测且无 Android 依赖。
 * **缺省即隐藏**:后端没提供/未声明能力时列表为空,组件不占布局。
 */
sealed interface TransitDetailSpec {
    /** 预测区间(±uncertainty):基础 ETA 仍由 ArrivalBadge 展示。 */
    data class Uncertainty(val lowerMinutes: Int, val upperMinutes: Int) : TransitDetailSpec

    data class VehicleLabel(val label: String) : TransitDetailSpec

    data class Plate(val plate: String) : TransitDetailSpec

    data class Wheelchair(val accessible: Boolean) : TransitDetailSpec

    data class OccupancyPercent(val percent: Int) : TransitDetailSpec

    data class CongestionLevel(val level: Congestion) : TransitDetailSpec

    data class Platform(val code: String) : TransitDetailSpec

    data class Headsign(val text: String) : TransitDetailSpec

    data class TripShortName(val name: String) : TransitDetailSpec

    /** 负值 = 提前。 */
    data class Delay(val seconds: Int) : TransitDetailSpec

    /** 频率制班次的发车间隔(秒,单一 headway 或区间);min/max 相等即单一值。 */
    data class Frequency(val minSeconds: Int, val maxSeconds: Int) : TransitDetailSpec

    /** 单节车厢拥挤度(地铁/多节车辆);label/percent 均可缺省。 */
    data class Carriage(val label: String?, val percent: Int?) : TransitDetailSpec
}

/** 到站增强规格:置信区间、延误、站台、headsign/短名、车牌、无障碍、拥挤度/路况、频率、车厢。 */
fun arrivalDetailSpecs(arrival: Arrival): List<TransitDetailSpec> = buildList {
    val eta = arrival.eta
    val uncertainty = arrival.uncertaintyMinutes
    if (eta is Eta.In && uncertainty != null && uncertainty > 0) {
        add(
            TransitDetailSpec.Uncertainty(
                lowerMinutes = (eta.minutes - uncertainty).coerceAtLeast(0),
                upperMinutes = eta.minutes + uncertainty,
            ),
        )
    }
    arrival.delaySeconds?.takeIf { it != 0 }?.let { add(TransitDetailSpec.Delay(it)) }
    arrival.platformCode?.takeIf { it.isNotBlank() }?.let { add(TransitDetailSpec.Platform(it)) }
    arrival.headsign?.takeIf { it.isNotBlank() }?.let { add(TransitDetailSpec.Headsign(it)) }
    arrival.tripShortName?.takeIf { it.isNotBlank() }?.let { add(TransitDetailSpec.TripShortName(it)) }
    frequencySpec(arrival.frequency)?.let { add(it) }
    arrival.vehiclePlate?.takeIf { it.isNotBlank() }?.let { add(TransitDetailSpec.Plate(it)) }
    wheelchairSpec(arrival.wheelchairAccessible)?.let { add(it) }
    arrival.occupancyPercent?.let { add(TransitDetailSpec.OccupancyPercent(it.coerceIn(0, 100))) }
    arrival.congestion?.let { add(TransitDetailSpec.CongestionLevel(it)) }
    addCarriageSpecs(arrival.carriages)
}

/** 车辆增强规格(线路图角标下方/线路详情车辆信息):标签、车牌、无障碍、拥挤度、路况、车厢。 */
fun vehicleDetailSpecs(vehicle: BusOnRoute): List<TransitDetailSpec> = buildList {
    vehicle.label?.takeIf { it.isNotBlank() }?.let { add(TransitDetailSpec.VehicleLabel(it)) }
    vehicle.licensePlate?.takeIf { it.isNotBlank() }?.let { add(TransitDetailSpec.Plate(it)) }
    wheelchairSpec(vehicle.wheelchairAccessible)?.let { add(it) }
    vehicle.occupancyPercent?.let { add(TransitDetailSpec.OccupancyPercent(it.coerceIn(0, 100))) }
    vehicle.congestion?.let { add(TransitDetailSpec.CongestionLevel(it)) }
    addCarriageSpecs(vehicle.carriages)
}

/** FrequencyInfo → 展示规格;两者皆缺 → null(不渲染)。单一 headway 归一为 min==max。 */
private fun frequencySpec(info: FrequencyInfo?): TransitDetailSpec.Frequency? {
    if (info == null) return null
    val single = info.headwaySeconds?.takeIf { it > 0 }
    val min = info.headwayMinSeconds?.takeIf { it > 0 } ?: single
    val max = info.headwayMaxSeconds?.takeIf { it > 0 } ?: single
    if (min == null || max == null) return null
    return TransitDetailSpec.Frequency(minSeconds = minOf(min, max), maxSeconds = maxOf(min, max))
}

/** 车厢列表 → 规格;空列表不产生任何 chip(零布局)。 */
private fun MutableList<TransitDetailSpec>.addCarriageSpecs(carriages: List<CarriageOccupancy>) {
    for (c in carriages) {
        val label = c.label?.takeIf { it.isNotBlank() }
        val percent = c.occupancyPercent?.coerceIn(0, 100)
        if (label == null && percent == null) continue
        add(TransitDetailSpec.Carriage(label, percent))
    }
}

private fun wheelchairSpec(value: WheelchairAccessibility?): TransitDetailSpec.Wheelchair? = when (value) {
    WheelchairAccessibility.ACCESSIBLE -> TransitDetailSpec.Wheelchair(accessible = true)
    WheelchairAccessibility.NOT_ACCESSIBLE -> TransitDetailSpec.Wheelchair(accessible = false)
    WheelchairAccessibility.UNKNOWN, null -> null
}

/**
 * 到站卡片增强行:仅当 [arrivalDetailSpecs] 非空时渲染;无数据时不产生任何布局节点。
 * 置信区间/延误用强调色,其余用中性 chip。
 */
@Composable
fun ArrivalDetailChips(arrival: Arrival, modifier: Modifier = Modifier) {
    TransitDetailChips(
        specs = arrivalDetailSpecs(arrival),
        modifier = modifier.testTag("arrival/details"),
    )
}

/** 车辆增强行(线路图/线路详情车辆展示):同样空数据零布局。 */
@Composable
fun VehicleDetailChips(vehicle: BusOnRoute, modifier: Modifier = Modifier) {
    TransitDetailChips(
        specs = vehicleDetailSpecs(vehicle),
        modifier = modifier.testTag("vehicle/details"),
    )
}

@Composable
private fun TransitDetailChips(specs: List<TransitDetailSpec>, modifier: Modifier = Modifier) {
    if (specs.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        specs.forEach { spec ->
            DetailChip(
                text = detailText(spec),
                emphasized = spec is TransitDetailSpec.Uncertainty || spec is TransitDetailSpec.Delay,
            )
        }
    }
}

@Composable
private fun DetailChip(text: String, emphasized: Boolean) {
    val scheme = MochiTheme.colorScheme
    val container = if (emphasized) scheme.secondaryContainer else scheme.surfaceVariant
    val content = if (emphasized) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.labelSmall,
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
private fun detailText(spec: TransitDetailSpec): String = when (spec) {
    is TransitDetailSpec.Uncertainty -> stringResource(
        R.string.arrival_uncertainty_range,
        spec.lowerMinutes.coerceAtLeast(0),
        spec.upperMinutes,
    )

    is TransitDetailSpec.VehicleLabel -> stringResource(R.string.arrival_vehicle_label, spec.label)
    is TransitDetailSpec.Plate -> stringResource(R.string.arrival_plate, spec.plate)
    is TransitDetailSpec.Wheelchair -> stringResource(
        if (spec.accessible) R.string.arrival_wheelchair_yes else R.string.arrival_wheelchair_no,
    )

    is TransitDetailSpec.OccupancyPercent -> stringResource(R.string.arrival_occupancy_percent, spec.percent)
    is TransitDetailSpec.CongestionLevel -> stringResource(
        when (spec.level) {
            Congestion.LOW -> R.string.congestion_low
            Congestion.MODERATE -> R.string.congestion_moderate
            Congestion.HEAVY -> R.string.congestion_heavy
            Congestion.SEVERE -> R.string.congestion_severe
        },
    )

    is TransitDetailSpec.Platform -> stringResource(R.string.arrival_platform_code, spec.code)
    is TransitDetailSpec.Headsign -> stringResource(R.string.arrival_headsign_to, spec.text)
    is TransitDetailSpec.TripShortName -> stringResource(R.string.arrival_trip_short_name, spec.name)
    is TransitDetailSpec.Frequency -> frequencyText(spec)
    is TransitDetailSpec.Carriage -> carriageText(spec)
    is TransitDetailSpec.Delay -> {
        val minutes = ceil(abs(spec.seconds) / 60.0).toInt().coerceAtLeast(1)
        stringResource(
            if (spec.seconds > 0) R.string.arrival_delay_minutes else R.string.arrival_early_minutes,
            minutes,
        )
    }
}

/** 频率文案:单一 headway →「每 N 分钟一班」;区间 →「N–M 分钟一班」(向上取整到分钟)。 */
@Composable
private fun frequencyText(spec: TransitDetailSpec.Frequency): String {
    val minMinutes = ceil(spec.minSeconds / 60.0).toInt().coerceAtLeast(1)
    val maxMinutes = ceil(spec.maxSeconds / 60.0).toInt().coerceAtLeast(1)
    return if (minMinutes == maxMinutes) {
        stringResource(R.string.arrival_frequency_minutes, minMinutes)
    } else {
        stringResource(R.string.arrival_frequency_range, minMinutes, maxMinutes)
    }
}

/** 车厢文案:「1车厢 30%」/「1车厢」/「车厢 30%」;两者皆缺时 chip 不会生成。 */
@Composable
private fun carriageText(spec: TransitDetailSpec.Carriage): String {
    val label = spec.label
    val percent = spec.percent
    return when {
        label != null && percent != null -> stringResource(R.string.arrival_carriage, label, percent)
        label != null -> stringResource(R.string.arrival_carriage_label, label)
        percent != null -> stringResource(R.string.arrival_carriage_percent, percent)
        else -> ""
    }
}

// region Preview

/** 到站卡片增强行:不确定区间/延误/站台/headsign/车牌/无障碍/拥挤度/路况全分支。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ArrivalDetailChipsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ArrivalDetailChips(
                    Arrival(
                        vehicleId = VehicleId("v1"),
                        vehicleLabel = "K1",
                        eta = Eta.In(4),
                        stopsAway = 2,
                        uncertaintyMinutes = 1,
                        vehiclePlate = "沪A·12345",
                        wheelchairAccessible = WheelchairAccessibility.ACCESSIBLE,
                        occupancyPercent = 65,
                        congestion = Congestion.MODERATE,
                        platformCode = "P2",
                        headsign = "科技园",
                        tripShortName = "S1",
                        delaySeconds = 120,
                        frequency = FrequencyInfo(headwaySeconds = 600),
                        carriages = listOf(CarriageOccupancy("1", 30), CarriageOccupancy("2", 80)),
                    ),
                )
                ArrivalDetailChips(Arrival(eta = Eta.In(5)))
            }
        }
    }
}

/** 车辆增强行:线路图角标下方信息(标签/车牌/无障碍/拥挤度/路况)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VehicleDetailChipsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                VehicleDetailChips(
                    BusOnRoute(
                        vehicleId = VehicleId("v1"),
                        label = "K1",
                        atStopSeq = 2,
                        status = io.allbus.core.model.VehicleStatus.MOVING,
                        occupancyPercent = 72,
                        congestion = Congestion.HEAVY,
                        licensePlate = "沪B·98765",
                        wheelchairAccessible = WheelchairAccessibility.NOT_ACCESSIBLE,
                        carriages = listOf(CarriageOccupancy("1", 40), CarriageOccupancy("2", 70)),
                    ),
                )
                VehicleDetailChips(
                    BusOnRoute(vehicleId = VehicleId("v2"), atStopSeq = 1, status = io.allbus.core.model.VehicleStatus.AT_STOP),
                )
            }
        }
    }
}

// endregion
