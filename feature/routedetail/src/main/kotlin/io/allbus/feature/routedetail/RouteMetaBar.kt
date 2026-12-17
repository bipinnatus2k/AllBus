package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.FareInfo
import io.allbus.core.model.FarePaymentMethod
import io.allbus.core.model.FrequencyInfo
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

/**
 * 线路信息卡(设计稿 Line Info Glass Card 视觉形态):起终点 + 首末/频率/票价信息胶囊 + 发车时刻表入口。
 * 数据字段、文案口径与显示门控保持原 SQL/Schema 口径不变,仅把原型 plain 信息条收敛为 22dp 玻璃卡面,
 * 调整卡内层级/间距/颜色;方向切换入口按设计稿去重(底栏「换向」键承载)。
 * 玻璃语境:信息胶囊继续读 Mochi 分组卡槽(surfaceContainerHigh),与玻璃关的分组形态同源。
 */
@Composable
fun RouteMetaBar(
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = startName,
                    style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MochiIonicon(
                    name = "arrow-down",
                    contentDescription = null,
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                    size = 16.dp,
                )
                Text(
                    text = endName,
                    style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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

/** 线路信息卡:起终点竖排 + 首末班/票价胶囊 + 发车时刻表入口。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteMetaBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        RouteMetaBar(
            startName = "客运站",
            endName = "科技园区",
            firstBus = LocalTime.of(6, 0),
            lastBus = LocalTime.of(22, 30),
            fare = "¥2",
            onOpenSchedule = {},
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
            startName = "火车站",
            endName = "科技园区",
            firstBus = LocalTime.of(6, 0),
            lastBus = LocalTime.of(22, 30),
            fare = "¥2",
            frequency = FrequencyInfo(headwaySeconds = 600),
            onOpenSchedule = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}

// endregion
