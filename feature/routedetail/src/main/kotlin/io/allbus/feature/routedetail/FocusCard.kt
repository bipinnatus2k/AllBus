package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R as DsR
import io.allbus.core.designsystem.semantic.ArrivalBadgeSpec
import io.allbus.core.designsystem.semantic.ArrivalDetailChips
import io.allbus.core.designsystem.semantic.arrivalBadgeSpec
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Congestion
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.WheelchairAccessibility
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

private val focusTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 焦点卡固定高度:车辆班次从 0→1→2 或增强 chips 增减时卡片尺寸不变,
 * 避免轮询/上下车让整页布局跳动。带增强 chips 时多留一行。
 */
private val FocusCardHeight = 152.dp
private val FocusCardHeightWithDetails = 176.dp

/**
 * 选中站到站预报卡(smartbus-beijing FocusCard 还原,锚定在时间轴上方):
 * 前 2 班(分钟大字 + N 站外 / 下辆行),无车 → 等待发车 + 首班时间;
 * 心形 = 收藏线路(以本站为参照),卡片主体点击进站点详情。
 * 卡壳 M3 Surface → MochiGlassSurface(docs/liquid-glass-migration.md §四#12、§3.3):
 * 玻璃开 = Regular 玻璃卡(backdrop 取 LocalMochiBackdrop.current 默认值),玻璃关 = 分组卡底纯色;
 * 圆角取原型内部组档 20dp(§2.5:--r-inner 18 无对应槽位,统一落 largeIncreased)。
 *
 * 固定高度设计:标题行 + 首班固定位 + 次班固定位;详情 chips 只挂首班并横向滚动一行,
 * 任何实时状态变化都不改变卡片尺寸。
 */
@Composable
fun FocusCard(
    stopName: String,
    arrivals: List<Arrival>,
    firstBus: LocalTime?,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenStop: () -> Unit,
    modifier: Modifier = Modifier,
    /** §19:到站增强区块(置信区间/车牌/无障碍/拥挤度…)只在后端声明 ARRIVAL_DETAILS 后展示。 */
    showArrivalDetails: Boolean = true,
) {
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 20.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(if (showArrivalDetails) FocusCardHeightWithDetails else FocusCardHeight)
            .testTag("route/focus-card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stopName,
                    style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                MochiIconButton(
                    onClick = onToggleFavorite,
                    style = MochiButtonStyle.Text,
                    size = 32.dp,
                ) {
                    MochiIonicon(
                        name = "heart",
                        style = if (favorite) MochiIconStyle.Filled else MochiIconStyle.Outline,
                        contentDescription = stringResource(
                            if (favorite) R.string.route_unfavorite else R.string.route_favorite,
                        ),
                        tint = if (favorite) {
                            MochiTheme.colorScheme.primary
                        } else {
                            MochiTheme.colorScheme.onSurfaceVariant
                        },
                        size = 22.dp,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStop),
            ) {
                if (arrivals.isEmpty()) {
                    // 固定高度下等待态内容垂直居中,避免大块留白压在底部
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WaitingRow(firstBus)
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        FirstArrivalRow(arrivals[0], showArrivalDetails)
                        if (arrivals.size > 1) {
                            Box(
                                modifier = Modifier
                                    .padding(vertical = 6.dp)
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(MochiTheme.colorScheme.outlineVariant),
                            )
                            NextArrivalRow(arrivals[1], showArrivalDetails)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaitingRow(firstBus: LocalTime?) {
    Column {
        Text(
            text = stringResource(R.string.route_wait_bus),
            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
        )
        if (firstBus != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.route_wait_first_bus, firstBus.format(focusTimeFormatter)),
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FirstArrivalRow(arrival: Arrival, showArrivalDetails: Boolean) {
    val spec = arrivalBadgeSpec(arrival.eta, arrival.stopsAway)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            when (spec) {
                is ArrivalBadgeSpec.Minutes -> Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = spec.minutes.toString(),
                        style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MochiTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.route_eta_minutes_unit),
                        style = MochiTheme.textStyles.bodySmall,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> Text(
                    text = badgeText(spec),
                    style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MochiTheme.colorScheme.primary,
                )
            }
            arrival.stopsAway?.let { stops ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stopsAwayText(stops),
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 可信度增强(不确定区间/延误/站台/headsign/车牌/无障碍/拥挤度/路况):声明 ARRIVAL_DETAILS 且有数据才占位。
            // 固定一行横向滚动:FlowRow 在无限宽约束下不会换行,卡片高度不随 chips 数量变化。
            if (showArrivalDetails) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    ArrivalDetailChips(arrival)
                }
            }
        }
    }
}

@Composable
private fun NextArrivalRow(arrival: Arrival, showArrivalDetails: Boolean) {
    Column {
        val spec = arrivalBadgeSpec(arrival.eta, arrival.stopsAway)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = stringResource(R.string.route_next_bus, badgeText(spec)),
                style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MochiTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            arrival.stopsAway?.let { stops ->
                Text(
                    text = stopsAwayText(stops),
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        // 可信度增强 chips(次班车):声明 ARRIVAL_DETAILS 且有数据才占位;固定高度由外层保证。
        if (showArrivalDetails) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .horizontalScroll(rememberScrollState()),
            ) {
                ArrivalDetailChips(arrival)
            }
        }
    }
}

/** 角标规格 → 纯文本(复用 designsystem 资源,避免再造文案)。 */
@Composable
internal fun badgeText(spec: ArrivalBadgeSpec): String = when (spec) {
    is ArrivalBadgeSpec.Minutes -> stringResource(DsR.string.arrival_badge_minutes, spec.minutes)
    ArrivalBadgeSpec.AtStop -> stringResource(DsR.string.arrival_badge_at_stop)
    is ArrivalBadgeSpec.Scheduled -> spec.time.format(focusTimeFormatter)
    is ArrivalBadgeSpec.Text -> spec.raw
    is ArrivalBadgeSpec.StopsAway -> stopsAwayText(spec.stops)
    ArrivalBadgeSpec.Dash -> stringResource(DsR.string.arrival_badge_no_info)
}

@Composable
private fun stopsAwayText(stops: Int): String =
    pluralStringResource(DsR.plurals.arrival_badge_stops_away, stops, stops)

// region Preview

/** 焦点卡两态:两班到站(已收藏,前班大字 + 下班行)/ 无车等待发车 + 首班时间(未收藏)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FocusCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FocusCard(
                    stopName = "中心站",
                    arrivals = listOf(
                        Arrival(eta = Eta.In(2), stopsAway = 1, occupancy = Occupancy.FEW),
                        Arrival(eta = Eta.In(9), stopsAway = 4),
                    ),
                    firstBus = LocalTime.of(6, 0),
                    favorite = true,
                    onToggleFavorite = {},
                    onOpenStop = {},
                )
                FocusCard(
                    stopName = "八里庄",
                    arrivals = emptyList(),
                    firstBus = LocalTime.of(6, 30),
                    favorite = false,
                    onToggleFavorite = {},
                    onOpenStop = {},
                )
            }
        }
    }
}

/** 焦点卡可信度增强态:不确定区间/延误/站台/headsign/车牌/无障碍/拥挤度/路况。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FocusCardDetailsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            FocusCard(
                stopName = "天安门西",
                arrivals = listOf(
                    Arrival(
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
                    ),
                    Arrival(
                        vehicleLabel = "K2",
                        eta = Eta.In(11),
                        stopsAway = 6,
                        occupancyPercent = 82,
                        congestion = Congestion.HEAVY,
                        delaySeconds = -60,
                    ),
                ),
                firstBus = LocalTime.of(5, 0),
                favorite = true,
                onToggleFavorite = {},
                onOpenStop = {},
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

// endregion
