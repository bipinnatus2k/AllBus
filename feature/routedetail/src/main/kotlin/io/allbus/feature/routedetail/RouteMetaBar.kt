package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.RouteBadge
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FrequencyInfo
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.RouteRealtime
import io.allbus.core.model.VehicleStatus
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

private val metaTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** LocalTime → 「HH:mm」;null 返回 null。 */
internal fun LocalTime?.metaText(): String? = this?.format(metaTimeFormatter)

/** 线路信息卡进度:已驶达站数(前车 atStopSeq+1;无车/无实时为 null)与总站数。 */
data class RouteMetaProgress(val reached: Int?, val total: Int)

/** 当前时刻是否在首末班内;跨午夜班次(末班早于首班)按「晚于首班或早于末班」判定。 */
internal fun routeServiceOpen(now: LocalTime, firstBus: LocalTime?, lastBus: LocalTime?): Boolean? {
    if (firstBus == null || lastBus == null) return null
    return if (firstBus <= lastBus) {
        now >= firstBus && now <= lastBus
    } else {
        now >= firstBus || now <= lastBus
    }
}

/**
 * 线路进度(纯函数):取非停运车辆中 atStopSeq 最大者(前车),已驶达 = atStopSeq + 1 并夹到总站数;
 * 无实时、无车辆或空线路 → 无进度(仍返回总站数供只显总站降级;空线路返回 null 不渲染)。
 */
internal fun routeMetaProgress(direction: RouteDirection, realtime: Realtime<RouteRealtime>): RouteMetaProgress? {
    val total = direction.stops.size
    if (total == 0) return null
    val data = (realtime as? Realtime.Ready)?.data
    val front = data?.vehicles?.filter { it.status != VehicleStatus.OFFLINE }?.maxByOrNull { it.atStopSeq }
    val reached = front?.let { (it.atStopSeq + 1).coerceIn(1, total) }
    return RouteMetaProgress(reached = reached, total = total)
}

/**
 * 线路信息卡(设计稿 Line Info Glass Card 视觉形态):
 * 第一行「线路徽章 + 起点 → 终点」,第二行「运营状态 + 已行站数」,其下保留首末/频率/票价胶囊与时刻表入口。
 * 数据字段、文案口径与显示门控保持原口径不变,仅重排版式;方向切换入口由底栏「换向」键承载。
 * 玻璃语境:信息胶囊继续读 Mochi 分组卡槽(surfaceContainerHigh),与玻璃关的分组形态同源。
 */
@Composable
fun RouteMetaBar(
    routeName: String,
    startName: String,
    endName: String,
    firstBus: LocalTime?,
    lastBus: LocalTime?,
    fare: String?,
    onOpenSchedule: () -> Unit,
    modifier: Modifier = Modifier,
    /** 结构化票价(GTFS Fares);null 时回退旧 [fare] 字符串。 */
    fareInfo: FareInfo? = null,
    /** 方向级频率摘要(frequencies.txt);null = 非频率制,不渲染胶囊。 */
    frequency: FrequencyInfo? = null,
    /** 当前是否在首末班内;null = 首末班缺失,不渲染状态文案。 */
    serviceOpen: Boolean? = null,
    /** 已驶达/总站数;null = 不渲染进度。 */
    progress: RouteMetaProgress? = null,
) {
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 22.dp,
        modifier = modifier.fillMaxWidth().testTag("route/meta-card"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RouteMetaHeaderRow(
                routeName = routeName,
                startName = startName,
                endName = endName,
            )
            RouteMetaStatusRow(serviceOpen = serviceOpen, progress = progress)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val firstText = firstBus.metaText()
                val lastText = lastBus.metaText()
                if (firstText != null && lastText != null) {
                    MetaPill(text = stringResource(R.string.route_first_last, firstText, lastText))
                }
                frequencyHeadwayText(frequency)?.let { MetaPill(text = it) }
                val headline = fareHeadline(fare, fareInfo)
                if (headline != null) {
                    Text(
                        text = headline,
                        style = MochiTheme.textStyles.bodySmall,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                // 时刻表入口用与信息胶囊同级的紧凑 chip(原 Outlined 按钮相对胶囊过大),
                // 点击打开发车时刻表弹层。
                MochiChip(
                    label = stringResource(R.string.route_schedule),
                    selected = false,
                    onClick = onOpenSchedule,
                    leadingIcon = {
                        MochiIonicon(
                            name = "time",
                            contentDescription = null,
                            size = 14.dp,
                        )
                    },
                )
            }
            // 结构化票价的支付/换乘/票种/介质:只在有数据时出现,旧 fare 字符串路径零变化
            val fareDetails = fareInfo?.let { fareDetailChips(it) }.orEmpty()
            if (fareDetails.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    fareDetails.forEach { MetaPill(text = it) }
                }
            }
        }
    }
}

/** 标题行:线路徽章 + 起点 → 终点。 */
@Composable
private fun RouteMetaHeaderRow(routeName: String, startName: String, endName: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RouteBadge(routeName)
        Text(
            text = "$startName → $endName",
            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 状态行:左运营中/已收班,右已驶达/总站数;两者皆空时不渲染。 */
@Composable
private fun RouteMetaStatusRow(serviceOpen: Boolean?, progress: RouteMetaProgress?) {
    val serviceText = serviceOpen?.let {
        stringResource(if (it) R.string.route_meta_service_open else R.string.route_meta_service_closed)
    }
    val progressText = progress?.let { p ->
        val reached = p.reached
        if (reached != null) {
            stringResource(R.string.route_meta_progress, reached, p.total)
        } else {
            stringResource(R.string.route_meta_total_stops, p.total)
        }
    }
    if (serviceText == null && progressText == null) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (serviceText != null) {
            Text(
                text = serviceText,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        if (progressText != null) {
            Text(
                text = progressText,
                style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MochiTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

/** 方向级 headway 文案:单一值「每 N 分钟一班」,区间「N–M 分钟一班」;缺省/非法 → null。 */
@Composable
private fun frequencyHeadwayText(info: FrequencyInfo?): String? {
    val (minMinutes, maxMinutes) = info?.headwayMinuteRange() ?: return null
    return if (minMinutes == maxMinutes) {
        stringResource(R.string.route_frequency_minutes, minMinutes)
    } else {
        stringResource(R.string.route_frequency_range, minMinutes, maxMinutes)
    }
}

@Composable
private fun MetaPill(text: String, modifier: Modifier = Modifier) { // 玻璃语境:胶囊底改读 Mochi 分组卡槽(§2.2),透明页底上与玻璃关的分组卡同色系。
    Box(
        modifier = modifier
            .clip(MochiTheme.shapes.small)
            .background(MochiTheme.colorScheme.surfaceContainerHigh),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// region Preview

/** 线路信息卡:徽章 + 起点 → 终点 / 运营状态 + 进度 / 首末班与发车时刻表入口。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteMetaBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        RouteMetaBar(
            routeName = "B737",
            startName = "科技园总站",
            endName = "世界之窗",
            firstBus = LocalTime.of(6, 0),
            lastBus = LocalTime.of(22, 30),
            fare = "¥2",
            onOpenSchedule = {},
            serviceOpen = true,
            progress = RouteMetaProgress(reached = 11, total = 18),
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** 结构化票价(GTFS Fares v1/v2):金额/支付方式/换乘/票种/介质全部来自 fareInfo。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteMetaBarStructuredFarePreview() {
    AllBusTheme(isDynamicColor = false) {
        RouteMetaBar(
            routeName = "M245",
            startName = "火车站",
            endName = "科技园区",
            firstBus = LocalTime.of(6, 0),
            lastBus = LocalTime.of(22, 30),
            fare = "2.00 CNY",
            fareInfo = FareInfo(
                amount = 2.0,
                amountText = "2.00",
                currency = "CNY",
                paymentMethod = FarePaymentMethod.ON_BOARD,
                transfers = 1,
                transferDurationMinutes = 90,
                riderCategory = "成人",
                media = "交通卡",
            ),
            onOpenSchedule = {},
            serviceOpen = false,
            progress = RouteMetaProgress(reached = null, total = 18),
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** 频率制方向:信息条出现「每 N 分钟一班」胶囊。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteMetaBarFrequencyPreview() {
    AllBusTheme(isDynamicColor = false) {
        RouteMetaBar(
            routeName = "E19",
            startName = "火车站",
            endName = "科技园区",
            firstBus = LocalTime.of(6, 0),
            lastBus = LocalTime.of(22, 30),
            fare = "¥2",
            frequency = FrequencyInfo(headwaySeconds = 600),
            onOpenSchedule = {},
            serviceOpen = true,
            modifier = Modifier.padding(16.dp),
        )
    }
}

// endregion
