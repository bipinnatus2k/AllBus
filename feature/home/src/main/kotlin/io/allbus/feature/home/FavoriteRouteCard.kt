package io.allbus.feature.home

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.allbus.core.data.RouteRowState
import io.allbus.core.data.RowRealtime
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.RouteCard
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

private val cardClockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 首页「我关注的线路」卡(设计稿 Compact Route Card + H2/H3/Q-a/Q-b):
 * 线号徽章 + 开往方向 + 双指标实时(时间/站距并排) + 起终点区间 + 当前上车站与运营时间。
 * 卡面无常驻铃铛(Q-b);整卡可点进线路详情。视觉骨架复用设计系统 [RouteCard]。
 */
@Composable
internal fun FavoriteRouteCard(
    row: RouteRowState,
    realtimeFlow: Flow<RowRealtime>,
    modifier: Modifier = Modifier,
    now: LocalTime = LocalTime.now(),
    onClick: () -> Unit = {},
) {
    val direction = row.headsign?.takeIf { it.isNotBlank() } ?: row.stops.lastOrNull()?.name
    val origin = row.stops.firstOrNull()?.name
    val destination = row.stops.lastOrNull()?.name
    val boardingStop = row.boardingStopName()
    val first = row.firstBus
    val last = row.lastBus
    val serviceOpen = first != null && last != null && isServiceOpen(now, first, last)
    val serviceText = if (first != null && last != null) {
        stringResource(
            if (serviceOpen) R.string.home_card_service_open else R.string.home_card_service_closed,
            first.format(cardClockFormatter),
            last.format(cardClockFormatter),
        )
    } else {
        null
    }

    RouteCard(
        routeName = row.routeName,
        headsign = direction,
        range = if (origin != null && destination != null) {
            stringResource(R.string.home_card_route_range, origin, destination)
        } else {
            null
        },
        onClick = onClick,
        modifier = modifier,
        footer = if (boardingStop != null || serviceText != null) {
            {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = boardingStop?.let { stringResource(R.string.home_card_boarding_stop, it) }.orEmpty(),
                        style = MochiTheme.textStyles.bodySmall,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (serviceText != null) {
                        Text(
                            text = serviceText,
                            style = MochiTheme.textStyles.bodySmall,
                            color = if (serviceOpen) {
                                MochiTheme.colorScheme.primary
                            } else {
                                MochiTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            null
        },
    ) {
        FavoriteRouteRealtime(realtimeFlow = realtimeFlow, modifier = Modifier.testTag("home/card/realtime"))
    }
}

/**
 * 卡面实时槽(状态提升的收集位):实时流在槽作用域内收集,刷新只重组本槽。
 * Q-a:两值齐备拼成「3 分钟 还有 2 站」(无圆点),缺一显一,都缺回退「暂无实时」;
 * Loading 阶段留出与到站行等高的空白,避免数据到达时卡片高度跳变。
 */
@Composable
private fun FavoriteRouteRealtime(
    realtimeFlow: Flow<RowRealtime>,
    modifier: Modifier = Modifier,
) {
    val realtime by realtimeFlow.collectAsStateWithLifecycle(
        initialValue = (realtimeFlow as? StateFlow<RowRealtime>)?.value ?: RowRealtime.Loading,
    )
    when (val value = realtime) {
        RowRealtime.Loading -> Spacer(Modifier.fillMaxWidth().height(34.dp))
        is RowRealtime.Ready -> RealtimeDualContent(arrival = value.arrival, modifier = modifier)
    }
}

@Composable
private fun RealtimeDualContent(arrival: Arrival?, modifier: Modifier = Modifier) {
    val etaText = arrival?.let { etaLabel(it.eta) }
    val stopsText = arrival?.stopsAway
        ?.takeIf { it > 0 }
        ?.let { pluralStringResource(R.plurals.home_card_stops_away, it, it) }
    val dual = realtimeDualText(etaText, stopsText)
    when {
        dual.eta != null && dual.stops != null -> Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EtaHeadline(text = dual.eta, modifier = Modifier.testTag("home/card/eta"))
            Text(
                text = dual.stops,
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.testTag("home/card/stops"),
            )
        }

        dual.eta != null -> EtaHeadline(text = dual.eta, modifier = modifier.testTag("home/card/eta"))

        dual.stops != null -> Text(
            text = dual.stops,
            style = MochiTheme.textStyles.subhead,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = modifier.testTag("home/card/stops"),
        )

        else -> Text(
            text = stringResource(R.string.home_card_no_realtime),
            style = MochiTheme.textStyles.subhead,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = modifier.testTag("home/card/no-realtime"),
        )
    }
}

@Composable
private fun EtaHeadline(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MochiTheme.textStyles.headlineSmall.copy(
            fontSize = 26.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
        ),
        color = MochiTheme.colorScheme.primary,
        maxLines = 1,
        modifier = modifier,
    )
}

@Composable
private fun etaLabel(eta: Eta): String? = when (eta) {
    is Eta.In -> stringResource(DesignsystemR.string.arrival_badge_minutes, eta.minutes)
    Eta.AtStop -> stringResource(R.string.home_card_at_stop)
    is Eta.Scheduled -> LocalTime.ofInstant(eta.time, ZoneId.systemDefault()).format(cardClockFormatter)
    is Eta.Text -> eta.raw.takeIf { it.isNotBlank() }
    Eta.Unknown -> null
}

/** 当前上车站:已选参照站优先,无则按既有默认口径(方向首站)。 */
internal fun RouteRowState.boardingStopName(): String? =
    refStopName?.takeIf { it.isNotBlank() }
        ?: refStopId?.let { id -> stops.firstOrNull { it.stopId == id }?.name }
        ?: stops.firstOrNull()?.name

// region Preview

/** 关注线路卡:双指标齐备 / 即将到站 / 无实时(含起终点、上车站、运营时间)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FavoriteRouteCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FavoriteRouteCard(
                    row = previewCardRoute("favorite:route:1", "B737", "科技园总站", "世界之窗", "科技园总站"),
                    realtimeFlow = MutableStateFlow(
                        RowRealtime.Ready(arrival = Arrival(eta = Eta.In(3), stopsAway = 2)),
                    ),
                    now = LocalTime.of(10, 0),
                    onClick = {},
                )
                FavoriteRouteCard(
                    row = previewCardRoute("favorite:route:2", "E19", "科技园总站", "高新园北", "高新园北"),
                    realtimeFlow = MutableStateFlow(
                        RowRealtime.Ready(arrival = Arrival(eta = Eta.AtStop, stopsAway = 0)),
                    ),
                    now = LocalTime.of(23, 0),
                    onClick = {},
                )
                FavoriteRouteCard(
                    row = previewCardRoute("favorite:route:3", "M245", "高新园", "深大地铁站", "高新园"),
                    realtimeFlow = MutableStateFlow(RowRealtime.Ready()),
                    now = LocalTime.of(10, 0),
                    onClick = {},
                )
            }
        }
    }
}

private fun previewCardRoute(
    key: String,
    name: String,
    origin: String,
    destination: String,
    refStop: String,
): RouteRowState = RouteRowState(
    key = key,
    routeId = RouteId(name),
    routeName = name,
    refStopId = StopId("s-$name"),
    refStopName = refStop,
    headsign = destination,
    stops = listOf(
        StopOnRoute(StopId("s-$name-0"), origin, 0),
        StopOnRoute(StopId("s-$name-1"), destination, 1),
    ),
    firstBus = LocalTime.of(6, 0),
    lastBus = LocalTime.of(22, 30),
)

// endregion
