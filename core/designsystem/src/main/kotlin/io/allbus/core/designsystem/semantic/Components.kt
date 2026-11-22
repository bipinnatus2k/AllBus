package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import io.allbus.core.model.Realtime
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TransitError
import io.allbus.core.model.VehicleId
import kotlinx.coroutines.delay

/**
 * 方向切换器(M3 SegmentedButton,docs/architecture.md §12)。
 */
@Composable
fun DirectionSwitcher(
    directions: List<RouteDirection>,
    selected: DirectionId,
    onSelect: (DirectionId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cdDirection = stringResource(R.string.cd_direction_switch)
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("direction/switcher")
            .semantics { contentDescription = cdDirection },
    ) {
        directions.forEachIndexed { index, d ->
            SegmentedButton(
                selected = d.id == selected,
                onClick = { onSelect(d.id) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = directions.size),
                label = { Text(d.name, maxLines = 1) },
            )
        }
    }
}

/** 满载度圆点(无障碍读出语义)。 */
@Composable
fun OccupancyDot(occupancy: Occupancy?, modifier: Modifier = Modifier) {
    if (occupancy == null) return
    val color = when (occupancy) {
        Occupancy.EMPTY -> MaterialTheme.colorScheme.primary
        Occupancy.FEW -> MaterialTheme.colorScheme.tertiary
        Occupancy.MANY -> MaterialTheme.colorScheme.secondary
        Occupancy.FULL -> MaterialTheme.colorScheme.error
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
 */
@Composable
fun ArrivalCard(
    arrival: Arrival,
    routeLabel: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("arrival/card"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(routeLabel, style = MaterialTheme.typography.titleMedium)
            val vehicle = arrival.vehicleLabel ?: arrival.vehicleId?.raw
            if (vehicle != null) {
                Text(vehicle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                CircularProgressIndicator()
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.state_loading), style = MaterialTheme.typography.bodyMedium)
            }

            is Realtime.Ready -> Column(modifier = Modifier.fillMaxWidth()) {
                if (state.refreshing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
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
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun StaleBanner(banner: ErrorBannerSpec, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("state/stale-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(R.string.state_stale_data) + " · " + errorText(banner.category),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(32.dp).testTag("state/empty"),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ErrorState(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp).testTag("state/error"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry, modifier = Modifier.testTag("state/retry")) {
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

/** 方向切换器:去程/回程两向,可交互切换。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DirectionSwitcherPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            var selected by remember { mutableStateOf(DirectionId("0")) }
            DirectionSwitcher(
                directions = listOf(
                    RouteDirection(
                        id = DirectionId("0"),
                        name = "去程",
                        stops = listOf(StopOnRoute(StopId("s1"), "起点站", 0)),
                    ),
                    RouteDirection(
                        id = DirectionId("1"),
                        name = "回程",
                        stops = listOf(StopOnRoute(StopId("s9"), "终点站", 0)),
                    ),
                ),
                selected = selected,
                onSelect = { selected = it },
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

/** 满载度圆点四级:空 / 少量 / 较多 / 满载。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OccupancyDotPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.padding(16.dp)) {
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
                        Text(stringResource(occupancy.res()), style = MaterialTheme.typography.labelSmall)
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
        Surface(Modifier.fillMaxWidth()) {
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

/** 统一实时状态壳五态:Loading / Ready(下拉刷新中) / Empty / Error(无旧数据) / Error(带旧数据横幅)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RealtimeStateViewPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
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
        Surface(Modifier.fillMaxWidth()) {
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
