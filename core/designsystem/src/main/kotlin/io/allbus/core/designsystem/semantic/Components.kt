package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Congestion
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.VehicleId
import io.allbus.core.model.WheelchairAccessibility
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/** 满载度圆点(无障碍读出语义)。 */
@Composable
fun OccupancyDot(occupancy: Occupancy?, modifier: Modifier = Modifier) {
    if (occupancy == null) return
    val color = when (occupancy) {
        Occupancy.EMPTY -> MochiTheme.colorScheme.primary
        Occupancy.FEW -> MochiTheme.colorScheme.tertiary
        Occupancy.MANY -> MochiTheme.colorScheme.secondary
        Occupancy.FULL -> MochiTheme.colorScheme.error
    }
    val cd = stringResource(R.string.cd_occupancy) + " · " + stringResource(occupancy.res())
    Box(
        modifier = modifier
            .size(10.dp)
            .background(color, CircleShape)
            .semantics { contentDescription = cd },
    )
}

/**
 * 到站卡片:线路标签 + 车辆 + 角标 + 满载度。
 * [onClick] 非空时整行可点(站点详情 → 线路详情)。
 *
 * 车辆标签只显示后端给出的人类可读 label:vehicleId 是内部引用,
 * 直接回退会把 chelaile 之类的长哈希(busId)漏到界面上。
 */
@Composable
fun ArrivalCard(
    arrival: Arrival,
    routeLabel: String,
    modifier: Modifier = Modifier,
    /** §19:到站增强 chips 只在后端声明 ARRIVAL_DETAILS 后展示;默认开启(旧调用方视觉不变)。 */
    showDetails: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("arrival/card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(routeLabel, style = MochiTheme.textStyles.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val vehicle = arrival.vehicleLabel?.takeIf { it.isNotBlank() }
            if (vehicle != null) {
                Text(
                    vehicle,
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 可选增强信息:uncertainty/延误/站台/headsign/车牌/无障碍/拥挤度/路况。
            // 无数据时组件零布局,旧后端观感逐字节不变。
            if (showDetails) {
                ArrivalDetailChips(arrival, Modifier.padding(top = 4.dp))
            }
        }
        OccupancyDot(arrival.occupancy)
        Spacer(Modifier.width(12.dp))
        ArrivalBadge(eta = arrival.eta, stopsAway = arrival.stopsAway)
    }
}

/**
 * 统一实时状态壳:Loading/Ready(+refreshing)/Empty/Error(带旧数据横幅)。
 * 所有实时屏共用,消灭逐屏 UiState 分歧(docs/architecture.md §12)。
 */
@Suppress("ContentSlotReused") // readyContent 在互斥分支(Ready / Error+旧数据)复用,不会同时存在两份 slot
@Composable
fun <T> RealtimeStateView(
    state: Realtime<T>,
    onRetry: () -> Unit,
    readyContent: @Composable (T, refreshing: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        when (state) {
            is Realtime.Loading -> Column(
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MochiActivityIndicator()
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.state_loading), style = MochiTheme.textStyles.bodyMedium)
            }

            is Realtime.Ready -> Column(modifier = Modifier.fillMaxWidth()) {
                if (state.refreshing) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MochiActivityIndicator(size = 16.dp)
                    }
                }
                readyContent(state.data, state.refreshing)
                UpdatedCaption(state.fetchedAtMs)
            }

            Realtime.Empty -> EmptyState(stringResource(R.string.state_empty_service), Modifier.fillMaxWidth())

            is Realtime.Error -> {
                val banner = errorBannerSpec(state.error)
                val last = state.last
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (last != null) {
                        StaleBanner(banner = banner, onRetry = onRetry)
                        readyContent(last, false)
                    } else if (banner.category == ErrorCategory.EMPTY) {
                        EmptyState(stringResource(R.string.state_empty_service), Modifier.fillMaxWidth())
                    } else {
                        ErrorState(
                            message = errorText(banner.category),
                            onRetry = onRetry,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 「N 秒/分钟前更新」:时钟只在本叶子自持,不进入屏幕级 UiState,
 * 避免每秒把整屏(以及顶栏配置)重组一遍。
 */
@Composable
private fun UpdatedCaption(fetchedAtMs: Long) {
    var nowMs by remember(fetchedAtMs) { mutableLongStateOf(fetchedAtMs) }
    LaunchedEffect(fetchedAtMs) {
        while (true) {
            delay(1_000)
            nowMs = System.currentTimeMillis()
        }
    }
    val seconds = ((nowMs - fetchedAtMs).coerceAtLeast(0)) / 1000
    val text = if (seconds < 60) {
        pluralStringResource(R.plurals.updated_seconds_ago, seconds.toInt(), seconds)
    } else {
        pluralStringResource(R.plurals.updated_minutes_ago, (seconds / 60).toInt(), seconds / 60)
    }
    Text(
        text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MochiTheme.textStyles.labelMedium,
        color = MochiTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun StaleBanner(banner: ErrorBannerSpec, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MochiTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("state/stale-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(R.string.state_stale_data) + " · " + errorText(banner.category),
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onErrorContainer,
        )
        MochiButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(32.dp).testTag("state/empty"),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MochiTheme.textStyles.bodyLarge, color = MochiTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ErrorState(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp).testTag("state/error"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MochiTheme.textStyles.bodyLarge, color = MochiTheme.colorScheme.error)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            MochiButton(onClick = onRetry, modifier = Modifier.testTag("state/retry")) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}

/** 错误类别 → 资源文案。 */
@Composable
fun errorText(category: ErrorCategory): String = when (category) {
    ErrorCategory.AUTH -> stringResource(R.string.error_auth)
    ErrorCategory.NETWORK -> stringResource(R.string.error_network)
    ErrorCategory.PARSE -> stringResource(R.string.error_parse)
    ErrorCategory.EMPTY -> stringResource(R.string.state_empty_service)
    ErrorCategory.UNSUPPORTED -> stringResource(R.string.error_unsupported)
    ErrorCategory.BACKEND -> stringResource(R.string.error_backend)
}

/** 兼容入口:TransitError 直接转文案。 */
@Composable
fun errorText(error: TransitError): String = errorText(errorBannerSpec(error).category)

// region Preview

/** 满载度圆点四级:空 / 少量 / 较多 / 满载。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OccupancyDotPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.padding(16.dp).background(MochiTheme.colorScheme.background)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(Occupancy.EMPTY, Occupancy.FEW, Occupancy.MANY, Occupancy.FULL).forEach { occupancy ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OccupancyDot(occupancy)
                        Text(stringResource(occupancy.res()), style = MochiTheme.textStyles.labelSmall)
                    }
                }
            }
        }
    }
}

/** 到站卡片两张:带车辆标签与满载度 / 即将进站满载。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ArrivalCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column {
                ArrivalCard(
                    arrival = Arrival(
                        vehicleId = VehicleId("v1"),
                        vehicleLabel = "辽A D0128",
                        eta = Eta.In(3),
                        stopsAway = 2,
                        occupancy = Occupancy.FEW,
                    ),
                    routeLabel = "1路 火车站 → 科技园",
                )
                ArrivalCard(
                    arrival = Arrival(eta = Eta.AtStop, occupancy = Occupancy.FULL),
                    routeLabel = "3路 行政中心 → 客运站",
                )
            }
        }
    }
}

/** 到站卡片可信度增强态:不确定区间/延误/站台/headsign/车牌/无障碍/拥挤度/路况。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ArrivalCardDetailsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column {
                ArrivalCard(
                    arrival = Arrival(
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
                    ),
                    routeLabel = "1路 火车站 → 科技园",
                )
                ArrivalCard(
                    arrival = Arrival(
                        vehicleLabel = "K2",
                        eta = Eta.In(9),
                        stopsAway = 5,
                        vehiclePlate = "沪B·98765",
                        wheelchairAccessible = WheelchairAccessibility.NOT_ACCESSIBLE,
                        occupancyPercent = 82,
                        congestion = Congestion.HEAVY,
                        delaySeconds = -60,
                    ),
                    routeLabel = "3路 行政中心 → 客运站",
                )
            }
        }
    }
}

/** 统一实时状态壳五态:Loading / Ready(下拉刷新中) / Empty / Error(无旧数据) / Error(带旧数据横幅)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RealtimeStateViewPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                RealtimeStateView<String>(
                    state = Realtime.Loading,
                    onRetry = {},
                    readyContent = { data, _ -> Text(data) },
                )
                RealtimeStateView<String>(
                    state = Realtime.Ready(
                        data = "实时到站数据",
                        fetchedAtMs = System.currentTimeMillis(),
                        refreshing = true,
                    ),
                    onRetry = {},
                    readyContent = { data, _ -> Text(data, Modifier.padding(horizontal = 16.dp)) },
                )
                RealtimeStateView<String>(
                    state = Realtime.Empty,
                    onRetry = {},
                    readyContent = { data, _ -> Text(data) },
                )
                RealtimeStateView<String>(
                    state = Realtime.Error(TransitError.Network(message = "网关超时")),
                    onRetry = {},
                    readyContent = { data, _ -> Text(data) },
                )
                RealtimeStateView<String>(
                    state = Realtime.Error(TransitError.Network(message = "网关超时"), last = "上一次的到站数据"),
                    onRetry = {},
                    readyContent = { data, _ -> Text(data, Modifier.padding(horizontal = 16.dp)) },
                )
            }
        }
    }
}

/** 独立状态组件:旧数据横幅 / 空态 / 错误态(可重试与不可重试)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StateWidgetsPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                StaleBanner(
                    banner = ErrorBannerSpec(ErrorCategory.NETWORK, retryable = true),
                    onRetry = {},
                )
                EmptyState("暂无到站信息")
                ErrorState("网络异常,请稍后重试", onRetry = {})
                ErrorState("数据格式无法解析", onRetry = null)
            }
        }
    }
}

// endregion
