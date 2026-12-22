package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.revenuecat.placeholder.placeholder
import io.allbus.core.component.list.AppListItem
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.designsystem.semantic.ArrivalBadge
import io.allbus.core.designsystem.semantic.RouteArrivalRow
import io.allbus.core.designsystem.semantic.RouteBadge
import io.allbus.core.designsystem.semantic.StopBadgeSpec
import io.allbus.core.designsystem.semantic.StopBadges
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.theme.MochiTheme

private val clockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 紧凑线路行静态信息(附近详情「附近线路」卡):路线徽章 + 到站 + 底行「在 xxx 上车」。
 * loading 表现由列表决定,不在这里分支。
 */
data class RouteRowStatic(
    val routeName: String,
    val headsign: String? = null,
    /** 底行小字(如附近详情「在 xxx 上车」);null 不渲染。 */
    val footerText: String? = null,
)

/**
 * 紧凑线路行(附近详情):路线徽章 + 到站槽 + 底行「在 xxx 上车」。
 * 点击行进入线路详情;长按经 [RowContextMenu] 呼出上下文菜单(设置到站提醒)。
 */
@Composable
fun RouteListItem(
    static: RouteRowStatic,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    menuItems: List<MochiItem> = emptyList(),
    realtime: @Composable () -> Unit = {},
) = RowContextMenu(items = menuItems, modifier = modifier) {
    val clickModifier = onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickModifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RouteBadge(routeName = static.routeName)
            static.headsign?.takeIf { it.isNotBlank() }?.let { headsign ->
                Text(
                    text = stringResource(R.string.home_row_to, headsign),
                    style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        realtime()
        static.footerText?.takeIf { it.isNotBlank() }?.let { footer ->
            Text(
                text = footer,
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.primary,
                modifier = Modifier.testTag("home/nearby-boarding-footer"),
            )
        }
    }
}

/**
 * 实时槽叶子(状态提升):有到站 → [ArrivalBadge](颜色语义内建);
 * 无到站 → 「暂无实时」浅色文案;[routeName] 可选小字(站点行)。
 */
@Composable
fun RealtimeStatus(routeName: String?, arrival: Arrival?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.End) {
        routeName?.let {
            Text(text = it, style = MochiTheme.textStyles.labelSmall)
        }
        if (arrival != null) {
            ArrivalBadge(eta = arrival.eta, stopsAway = arrival.stopsAway)
        } else {
            Text(
                text = noRealtimeText(),
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 实时槽(状态提升的收集位):实时流在本槽作用域内收集 → 刷新只重组本槽,不重排整行。
 * 冷流(行池上游)以 Loading 起步、静默不占位(loading 表现由各列表决定);热流(StateFlow)首帧即当前值;
 * Ready 无到站 → 「暂无实时」。
 */
@Composable
fun RealtimeSlot(realtimeFlow: Flow<RowRealtime>, modifier: Modifier = Modifier) {
    val realtime by realtimeFlow.collectAsStateWithLifecycle(
        initialValue = (realtimeFlow as? StateFlow<RowRealtime>)?.value ?: RowRealtime.Loading,
    )
    when (val value = realtime) {
        RowRealtime.Loading -> Unit
        is RowRealtime.Ready -> RealtimeStatus(
            routeName = value.routeName,
            arrival = value.arrival,
            modifier = modifier,
        )
    }
}

/** 分页/加载中的行骨架(shimmer 直接覆盖 ListItem 内容)。 */
@Composable
fun RouteListItemPlaceholder(modifier: Modifier = Modifier) {
    AppListItem(
        modifier = modifier.placeholder(true),
        leadingContent = { MochiIonicon(name = "trail-sign", contentDescription = null) },
        headlineContent = { Text("", style = MochiTheme.textStyles.titleSmall) },
        supportingContent = { Text("", style = MochiTheme.textStyles.bodySmall) },
        trailingContent = { Text("", style = MochiTheme.textStyles.bodyLarge) },
    )
}

/** 站点卡片:标题行可点进站点详情,卡内是线路行(附近站点);组卡换 [MochiListCard](§四 #9)。 */
@Composable
fun StopCard(
    stopName: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    badges: List<StopBadgeSpec> = emptyList(),
    onOpenStop: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    MochiListCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStop)
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("stop/title"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stopName,
                    style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badges.isNotEmpty()) {
                    StopBadges(
                        specs = badges,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (meta != null) {
                    Text(
                        text = meta,
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
                MochiIonicon(
                    name = "chevron-forward",
                    tint = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            content()
        }
    }
}

/**
 * 附近站点卡(附近详情):
 * 标题行 → 站点详情;卡内每条线路一行紧凑 [RouteListItem](路线徽章 + 到站 + 底行)。
 * loading → 卡内骨架;空 routes → 「暂无实时」。
 *
 * [showBoardingFooter](默认 false,仅附近详情传 true):卡内线路行底行显
 * 「在 xxx 上车」(H4:原底行与卡头重复,去掉「旁边的」字样;站名以「站」结尾时不重复补「站」)。
 */
@Composable
fun NearbyStopCard(
    stopName: String,
    meta: String?,
    loading: Boolean,
    routes: List<StopArrivalRow>,
    modifier: Modifier = Modifier,
    badges: List<StopBadgeSpec> = emptyList(),
    showBoardingFooter: Boolean = false,
    onOpenStop: () -> Unit = {},
    onNavigateRoute: ((RouteId, String) -> Unit)? = null,
    onClickClock: ((StopArrivalRow) -> Unit)? = null,
) = StopCard(
    stopName = stopName,
    meta = meta,
    badges = badges,
    onOpenStop = onOpenStop,
    modifier = modifier,
) {
    val boardingText = if (showBoardingFooter) boardingStopText(stopName) else null
    val setAlertLabel = stringResource(R.string.home_row_set_alert)
    when {
        loading -> RouteListItemPlaceholder()
        routes.isEmpty() -> Text(
            text = noRealtimeText(),
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )

        else -> routes.forEach { route ->
            val setAlert = onClickClock
            val menuItems = if (setAlert != null) {
                listOf(
                    MochiItem(
                        label = setAlertLabel,
                        icon = { tint ->
                            MochiIonicon(name = "notifications", contentDescription = null, tint = tint)
                        },
                        onClick = { setAlert(route) },
                    ),
                )
            } else {
                emptyList()
            }
            val firstArrival = route.arrivals.firstOrNull()
            RouteListItem(
                static = RouteRowStatic(
                    routeName = route.routeName,
                    footerText = boardingText,
                ),
                onClick = onNavigateRoute?.let { navigate -> { navigate(route.routeId, route.routeName) } },
                menuItems = menuItems,
                realtime = { RouteArrivalRow(eta = firstArrival?.eta, stopsAway = firstArrival?.stopsAway) },
            )
        }
    }
}

/** 站名以「站」结尾时不再补「站」,避免出现「科技园②站 站上车」。 */
internal fun stopNameEndsWithStation(stopName: String): Boolean = stopName.trimEnd().endsWith("站")

/** 附近详情底行上车文案:站名已含「站」用无空格模板,否则补「站」。 */
@Composable
internal fun boardingStopText(stopName: String): String = stringResource(
    if (stopNameEndsWithStation(stopName)) {
        R.string.home_nearby_boarding_stop_named
    } else {
        R.string.home_nearby_boarding_stop
    },
    stopName,
)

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

// region Preview

/** 紧凑线路行:到站 + 底行「在 xxx 上车」(站名已含「站」不重复补字)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteListItemPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column {
                RouteListItem(
                    static = RouteRowStatic(
                        routeName = "B737",
                        headsign = "世界之窗",
                        footerText = boardingStopText("科技园②站"),
                    ),
                    onClick = {},
                    realtime = { RouteArrivalRow(eta = Eta.In(3), stopsAway = 2) },
                )
                RouteListItem(
                    static = RouteRowStatic(
                        routeName = "M245",
                        footerText = boardingStopText("高新园"),
                    ),
                    onClick = null,
                    realtime = { RouteArrivalRow(eta = null, stopsAway = null) },
                )
            }
        }
    }
}

/** 分页/加载中的行骨架(shimmer 占位)。 */
@Preview(showBackground = true)
@Composable
private fun RouteListItemPlaceholderPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            RouteListItemPlaceholder()
        }
    }
}

/** 附近站点卡三态:加载骨架 / 暂无实时 / 两路到站(卡标题行可点进站点详情)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NearbyStopCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NearbyStopCard(
                    stopName = "科技园②站",
                    meta = stopMeta(350.0, 3),
                    loading = true,
                    routes = emptyList(),
                )
                NearbyStopCard(
                    stopName = "人民广场",
                    meta = stopMeta(1200.0, 1),
                    loading = false,
                    routes = emptyList(),
                    badges = listOf(
                        StopBadgeSpec.Platform("A"),
                        StopBadgeSpec.Wheelchair(accessible = true),
                    ),
                )
                NearbyStopCard(
                    stopName = "科技园②站",
                    meta = stopMeta(2400.0, 2),
                    loading = false,
                    routes = listOf(
                        StopArrivalRow(
                            routeId = RouteId("B737"),
                            routeName = "B737",
                            arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
                        ),
                        StopArrivalRow(routeId = RouteId("M245"), routeName = "M245", arrivals = emptyList()),
                    ),
                    showBoardingFooter = true,
                    onOpenStop = {},
                    onNavigateRoute = { _, _ -> },
                    onClickClock = {},
                )
            }
        }
    }
}

// endregion
