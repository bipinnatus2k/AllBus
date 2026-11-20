package io.allbus.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTimeFilled
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.outlined.MoreTime
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.revenuecat.placeholder.placeholder
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.ArrivalBadge
import io.allbus.core.model.Arrival
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val clockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 线路行 UI 模型:主页预览与详情列表共用同一个 [RouteListItem],保证共享 bounds 过渡前后是同一行。
 * 实时到站用 [ArrivalBadge](颜色语义内建),无实时数据用浅色 fallback;不做裸字符串拼接。
 */
data class RouteRowUi(
    val routeName: String,
    val stopName: String? = null,
    val headsign: String? = null,
    val hasClock: Boolean = false,
    val arrival: Arrival? = null,
    val fallbackText: String? = null,
    val routeStatus: String? = null,
    val showSetClockButton: Boolean = true,
)

/**
 * 线路行:M3 ListItem(线路/开往/记录站点/提醒/实时状态)。
 * 点击行进入线路详情;[onClickSetClock] 拉起上车提醒配置。
 */
@Composable
fun RouteListItem(
    row: RouteRowUi,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickSetClock: () -> Unit = {},
) = ListItem(
    modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    leadingContent = {
        Icon(
            imageVector = Icons.Default.Route,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    },
    overlineContent = if (row.headsign != null) {
        { Text(stringResource(R.string.home_row_to, row.headsign), style = MaterialTheme.typography.labelMedium) }
    } else {
        null
    },
    headlineContent = { Text(row.routeName, style = MaterialTheme.typography.titleSmall) },
    supportingContent = if (row.stopName != null) {
        {
            Text(
                text = row.stopName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        null
    },
    trailingContent = {
        Column(horizontalAlignment = Alignment.End) {
            if (row.showSetClockButton) {
                ClockChip(hasClock = row.hasClock, onClick = onClickSetClock)
            }
            RowStatusView(arrival = row.arrival, fallbackText = row.fallbackText)
            row.routeStatus?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    },
)

@Composable
private fun ClockChip(hasClock: Boolean, onClick: () -> Unit) {
    SuggestionChip(
        onClick = onClick,
        label = {
            Text(
                text = stringResource(if (hasClock) R.string.home_row_clock_on else R.string.home_row_clock_set),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        icon = {
            Icon(
                imageVector = if (hasClock) Icons.Filled.AccessTimeFilled else Icons.Outlined.MoreTime,
                contentDescription = null,
                tint = if (hasClock) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
    )
}

/** 站点行:站名 + 类型 + 首条到站(历史/收藏里的站点条目)。 */
@Composable
fun StopListItem(
    stopName: String,
    modifier: Modifier = Modifier,
    routeName: String? = null,
    arrival: Arrival? = null,
    fallbackText: String? = null,
    onClick: (() -> Unit)? = null,
) = ListItem(
    modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    leadingContent = {
        Icon(
            imageVector = Icons.Filled.Place,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    },
    headlineContent = { Text(stopName, style = MaterialTheme.typography.titleSmall) },
    supportingContent = {
        Text(
            text = stringResource(DesignsystemR.string.search_kind_stop),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    },
    trailingContent = {
        Column(horizontalAlignment = Alignment.End) {
            routeName?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            RowStatusView(arrival = arrival, fallbackText = fallbackText)
        }
    },
)

/** 实时到站角标 / 无数据浅色 fallback;两者互斥。 */
@Composable
private fun RowStatusView(arrival: Arrival?, fallbackText: String?) {
    if (arrival != null) {
        ArrivalBadge(eta = arrival.eta, stopsAway = arrival.stopsAway)
    } else if (fallbackText != null) {
        Text(
            text = fallbackText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 分页/加载中的行骨架(shimmer 直接覆盖 ListItem 内容)。 */
@Composable
fun RouteListItemPlaceholder(modifier: Modifier = Modifier) {
    ListItem(
        modifier = modifier.placeholder(true),
        leadingContent = { Icon(Icons.Default.Route, contentDescription = null) },
        headlineContent = { Text("                 ", style = MaterialTheme.typography.titleSmall) },
        supportingContent = { Text("          ", style = MaterialTheme.typography.bodySmall) },
        trailingContent = { Text("      ", style = MaterialTheme.typography.bodyLarge) },
    )
}

/** 站点卡片:标题行可点进站点详情,卡内是线路行(附近站点)。 */
@Composable
fun StopCard(
    stopName: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    onOpenStop: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStop)
                    .padding(vertical = 4.dp)
                    .testTag("stop/title"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stopName,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (meta != null) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            content()
        }
    }
}

/** 附近站点卡内的一条紧凑线路(主页预览用;详情页用完整 [RouteListItem])。 */
@Composable
fun NearbyRouteLine(routeName: String, arrival: Arrival?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = routeName,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (arrival != null) {
            ArrivalBadge(eta = arrival.eta, stopsAway = arrival.stopsAway)
        }
    }
}

/** 无实时数据时的统一文案落点。 */
@Composable
internal fun noRealtimeText(): String = stringResource(R.string.home_row_no_realtime)

/** 首末班摘要;缺任一字段时不冒充运营信息。 */
@Composable
internal fun operatingText(first: LocalTime?, last: LocalTime?): String? =
    if (first != null && last != null) {
        stringResource(R.string.home_row_first_last, first.format(clockFormatter), last.format(clockFormatter))
    } else {
        null
    }

/** 距离文案(主页附近面板与附近详情共用)。 */
@Composable
fun formatDistance(meters: Double): String =
    if (meters < 1000) {
        stringResource(R.string.home_nearby_distance_m, meters.roundToInt())
    } else {
        stringResource(R.string.home_nearby_distance_km, meters / 1000)
    }

/** 附近站点卡的标题元信息:距离 · 线路数。 */
@Composable
fun stopMeta(distanceMeters: Double?, routeCount: Int): String {
    val distance = distanceMeters?.let { formatDistance(it) } ?: stringResource(R.string.home_nearby_distance_unknown)
    return stringResource(R.string.home_stop_meta, distance, routeCount)
}
