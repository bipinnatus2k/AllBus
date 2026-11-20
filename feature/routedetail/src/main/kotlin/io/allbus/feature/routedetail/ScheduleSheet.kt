package io.allbus.feature.routedetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDirection

/**
 * 发车时刻表弹层(smartbus-beijing ScheduleSheet 还原):方向 Tab + 每方向运营信息。
 * 协议无 timetable 网格(allbus.gtfs/1 仅 firstBus/lastBus/fare),诚实展示方向级字段。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleSheet(
    routeName: String,
    directions: List<RouteDirection>,
    initialDirectionId: DirectionId,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selected by remember(directions) { mutableIntStateOf(selectedIndex(directions, initialDirectionId)) }
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.route_schedule_title, routeName),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            TabRow(selectedTabIndex = selected) {
                directions.forEachIndexed { index, direction ->
                    Tab(
                        selected = index == selected,
                        onClick = { selected = index },
                        text = {
                            Text(
                                text = stringResource(R.string.route_depart_to, directionLabel(direction)),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            DirectionSchedule(directions[selected])
        }
    }
}

@Composable
private fun DirectionSchedule(direction: RouteDirection) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleChip(direction.firstBus.metaText()?.let { stringResource(R.string.route_first_bus, it) })
            ScheduleChip(direction.lastBus.metaText()?.let { stringResource(R.string.route_last_bus, it) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleChip(direction.fare?.let { stringResource(R.string.route_fare, it) })
            ScheduleChip(stringResource(R.string.route_stop_count, direction.stops.size))
        }
    }
}

@Composable
private fun ScheduleChip(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun selectedIndex(directions: List<RouteDirection>, id: DirectionId): Int =
    directions.indexOfFirst { it.id == id }.coerceAtLeast(0)

/** Tab 标签:headsign 优先,其次方向名。 */
internal fun directionLabel(direction: RouteDirection): String = direction.headsign ?: direction.name
