package io.allbus.feature.routedetail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.allbus.core.model.DirectionId
import io.allbus.core.model.FareQuote
import io.allbus.core.model.RouteDirection
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.theme.MochiTheme

/**
 * 发车时刻表弹层(smartbus-beijing ScheduleSheet 还原):方向 Tab + 每方向运营信息。
 * 协议无 timetable 网格(allbus.gtfs/1 仅 firstBus/lastBus/fare),诚实展示方向级字段。
 * 弹层壳 M3 ModalBottomSheet → MochiSheet(docs/liquid-glass-migration.md §四#13/#16):
 * 半屏档(Medium),单页弹层不传 navigator,面板本体是实色(MochiSheet 不做玻璃)。
 */
@Composable
fun ScheduleSheet(
    routeName: String,
    directions: List<RouteDirection>,
    initialDirectionId: DirectionId,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** 首末站票价试算(FARE_QUOTE 可用时由 ViewModel 注入);null = 不展示明细区。 */
    quote: FareQuote? = null,
) {
    var selected by remember(directions) { mutableIntStateOf(selectedIndex(directions, initialDirectionId)) }
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    MochiSheet(state = sheetState, onDismiss = onDismiss, modifier = modifier) {
        MochiSheetHeader(title = stringResource(R.string.route_schedule_title, routeName))
        MochiSheetContent {
            val tabLabels = directions.map { direction ->
                stringResource(R.string.route_depart_to, directionLabel(direction))
            }.toImmutableList()
            MochiSegmentedControl(
                selectedIndex = selected,
                onSelect = { selected = it },
                items = tabLabels,
            )
            DirectionSchedule(directions[selected], quote)
        }
    }
}

@Composable
internal fun DirectionSchedule(direction: RouteDirection, quote: FareQuote?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScheduleChip(direction.firstBus.metaText()?.let { stringResource(R.string.route_first_bus, it) }, Modifier.weight(1f))
            ScheduleChip(direction.lastBus.metaText()?.let { stringResource(R.string.route_last_bus, it) }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 结构化票价优先;无结构化数据时保留旧 fare 字符串(旧 feed 逐位不变)
            val fareText = direction.fareInfo?.let(FarePresentation::amountLabel) ?: direction.fare
            ScheduleChip(fareText?.let { stringResource(R.string.route_fare, it) }, Modifier.weight(1f))
            ScheduleChip(stringResource(R.string.route_stop_count, direction.stops.size), Modifier.weight(1f))
        }
        FareDetailSection(fareInfo = direction.fareInfo, quote = quote)
    }
}

@Composable
private fun ScheduleChip(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Box(
        modifier = modifier
            .clip(MochiTheme.shapes.small)
            .background(MochiTheme.colorScheme.surfaceVariant),
    ) {
        Text(
            text = text,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun selectedIndex(directions: List<RouteDirection>, id: DirectionId): Int =
    directions.indexOfFirst { it.id == id }.coerceAtLeast(0)

/** Tab 标签:headsign 优先,其次方向名。 */
internal fun directionLabel(direction: RouteDirection): String = direction.headsign ?: direction.name
