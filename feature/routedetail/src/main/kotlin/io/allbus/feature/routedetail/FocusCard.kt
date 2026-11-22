package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import io.allbus.core.designsystem.semantic.arrivalBadgeSpec
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val focusTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 选中站到站预报卡(smartbus-beijing FocusCard 还原,锚定在时间轴上方):
 * 前 2 班(分钟大字 + N 站外 / 下辆行),无车 → 等待发车 + 首班时间;
 * 心形 = 收藏线路(以本站为参照),卡片主体点击进站点详情。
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
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("route/focus-card"),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stopName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(
                            if (favorite) R.string.route_unfavorite else R.string.route_favorite,
                        ),
                        tint = if (favorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Box(modifier = Modifier.clickable(onClick = onOpenStop)) {
                if (arrivals.isEmpty()) {
                    WaitingRow(firstBus)
                } else {
                    Column {
                        FirstArrivalRow(arrivals[0])
                        if (arrivals.size > 1) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            NextArrivalRow(arrivals[1])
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
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        if (firstBus != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.route_wait_first_bus, firstBus.format(focusTimeFormatter)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FirstArrivalRow(arrival: Arrival) {
    val spec = arrivalBadgeSpec(arrival.eta, arrival.stopsAway)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            when (spec) {
                is ArrivalBadgeSpec.Minutes -> Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = spec.minutes.toString(),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.route_eta_minutes_unit),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> Text(
                    text = badgeText(spec),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            arrival.stopsAway?.let { stops ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stopsAwayText(stops),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NextArrivalRow(arrival: Arrival) {
    val spec = arrivalBadgeSpec(arrival.eta, arrival.stopsAway)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = stringResource(R.string.route_next_bus, badgeText(spec)),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        arrival.stopsAway?.let { stops ->
            Text(
                text = stopsAwayText(stops),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
        Surface(Modifier.fillMaxWidth()) {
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

// endregion
