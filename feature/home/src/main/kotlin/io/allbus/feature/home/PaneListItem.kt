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
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.border
import androidx.compose.foundation.style.contentPadding
import androidx.compose.foundation.style.hovered
import androidx.compose.foundation.style.styleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.ArrivalBadge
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
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.theme.MochiTheme

private val clockFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 线路行静态展示信息:主页预览与详情列表共用同一个 [RouteListItem],保证共享 bounds 过渡前后是同一行。
 * 与网络状态无关 —— 名称来自条目/详情,loading 表现(骨架/占位)由各列表决定,不在这里分支。
 */
data class RouteRowStatic(
    val routeName: String,
    val stopName: String? = null,
    val headsign: String? = null,
    val hasClock: Boolean = false,
    val routeStatus: String? = null,
    val showClockButton: Boolean = true,
    /** 底行小字(如附近详情「在 xxx 站上车」);null 不渲染。 */
    val footerText: String? = null,
)

/**
 * 线路行:[AppListItem] 槽位映射(逐行配对/图标对齐首行/尾缀箭头整行居中的契约在组件 KDoc):
 * 左列 线路名/记录站点/开往xx,右列 提醒/实时/首末班。静态信息直读;
 * 实时到站经 [realtime] 槽注入(状态提升,槽内读 State → 刷新只重组槽)。
 * 点击行进入线路详情;[onClickSetClock] 拉起上车提醒配置;行不可点时不画尾缀导航箭头。
 */
@Composable
fun RouteListItem(
    static: RouteRowStatic,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickSetClock: () -> Unit = {},
    realtime: @Composable () -> Unit = {},
    trailingContent: @Composable () -> Unit = {},
) = AppListItem(
    modifier = modifier,
    onClick = onClick,
    leadingContent = {
        MochiIonicon(
            name = "trail-sign",
            size = 24.dp,
            tint = MochiTheme.colorScheme.primary,
        )
    },
    overlineContent = { Text(static.routeName, style = MochiTheme.textStyles.titleMedium) },
    headlineContent = {
        static.stopName?.let {
            Text(
                it,
                style = MochiTheme.textStyles.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
    },
    supportingContent = {
        Column {
            static.headsign?.let {
                Text(stringResource(R.string.home_row_to, it), style = MochiTheme.textStyles.labelMedium)
            }
            static.footerText?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MochiTheme.textStyles.labelSmall,
                    color = MochiTheme.colorScheme.primary,
                    modifier = Modifier.testTag("home/nearby-boarding-footer"),
                )
            }
        }
    },
    trailingContent = {
        if (static.showClockButton) {
            ClockChip(hasClock = static.hasClock, onClick = onClickSetClock)
        }
    },
    secondTrailingContent = realtime,
    thirdTrailingContent = {
        static.routeStatus?.let {
            Text(it, style = MochiTheme.textStyles.labelSmall, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
    },
    endContent = trailingContent,
)

@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
internal fun ClockChip(hasClock: Boolean, onClick: () -> Unit) {
    // 原型 .clock-chip(原型/AceBus.html:461-476):胶囊薄面,已设提醒变主色实心;
    // 色板读 Mochi 槽位(AceBus 映射,Theme.kt),语义色不进玻璃染色(§四 #14)。
    val cs = MochiTheme.colorScheme
    val fill = if (hasClock) cs.primary else cs.surfaceContainerHigh
    val ink = if (hasClock) cs.onPrimary else cs.onSurfaceVariant
    MochiChip(
        modifier = Modifier
            .clickable(onClick = onClick),
        leadingIcon = {
            MochiIonicon(
                name = "time",
//                modifier = Modifier.size(12.dp),
                style = if (hasClock) MochiIconStyle.Filled else MochiIconStyle.Outline,
                tint = ink,
            )
        },
        label = stringResource(if (hasClock) R.string.home_row_clock_on else R.string.home_row_clock_set),
        selected = hasClock,
        onClick = onClick,
    )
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
 * 附近站点卡(主页预览与附近详情共用同一渲染,过渡首帧内容一致):
 * 标题行 → 站点详情;卡内每条线路一行 [RouteListItem](per-route 实时槽)。
 * loading → 卡内骨架;空 routes → 「暂无实时」;主页传 [onNavigateRoute]/[onClickClock] 为 null(无提醒按钮)。
 *
 * [showBoardingFooter](默认 false,仅附近详情传 true):卡内线路行底行显
 * 「在 xxx 站上车」(H4:原底行与卡头重复,去掉「旁边的」字样;资源
 * `home_nearby_boarding_stop`);主页预览不传,不显示底行。
 */
@Composable
fun NearbyStopCard(
    stopName: String,
    meta: String?,
    loading: Boolean,
    routes: List<StopArrivalRow>,
    showClockButton: Boolean,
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
    when {
        loading -> RouteListItemPlaceholder()
        routes.isEmpty() -> Text(
            text = noRealtimeText(),
            style = MochiTheme.textStyles.bodySmall,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )

        else -> routes.forEach { route ->
            RouteListItem(
                static = RouteRowStatic(
                    routeName = route.routeName,
                    stopName = stopName,
                    hasClock = route.hasClock,
                    showClockButton = showClockButton,
                    footerText = if (showBoardingFooter) {
                        stringResource(R.string.home_nearby_boarding_stop, stopName)
                    } else {
                        null
                    },
                ),
                onClick = onNavigateRoute?.let { navigate -> { navigate(route.routeId, route.routeName) } },
                onClickSetClock = { onClickClock?.invoke(route) },
                realtime = { RealtimeStatus(routeName = null, arrival = route.arrivals.firstOrNull()) },
            )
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

// region Preview

/** 线路行两态:实时到站角标 + 可设提醒 / 已设提醒无实时(运营状态走 operatingText)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteListItemPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxWidth().background(MochiTheme.colorScheme.background)) {
            Column {
                RouteListItem(
                    static = RouteRowStatic(
                        routeName = "1路",
                        stopName = "中心站",
                        headsign = "科技园区",
                        routeStatus = operatingText(LocalTime.of(6, 0), LocalTime.of(22, 30)),
                    ),
                    onClick = {},
                    realtime = { RealtimeStatus(routeName = null, arrival = Arrival(eta = Eta.In(3), stopsAway = 2)) },
                )
                RouteListItem(
                    static = RouteRowStatic(
                        routeName = "9路",
                        stopName = "人民广场",
                        hasClock = true,
                        showClockButton = false,
                    ),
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
                    stopName = "中心站",
                    meta = stopMeta(350.0, 3),
                    loading = true,
                    routes = emptyList(),
                    showClockButton = false,
                )
                NearbyStopCard(
                    stopName = "人民广场",
                    meta = stopMeta(1200.0, 1),
                    loading = false,
                    routes = emptyList(),
                    showClockButton = true,
                    badges = listOf(
                        io.allbus.core.designsystem.semantic.StopBadgeSpec.Platform("A"),
                        io.allbus.core.designsystem.semantic.StopBadgeSpec.Wheelchair(accessible = true),
                    ),
                )
                NearbyStopCard(
                    stopName = "科技园站",
                    meta = stopMeta(2400.0, 2),
                    loading = false,
                    routes = listOf(
                        StopArrivalRow(
                            routeId = RouteId("1"),
                            routeName = "1路",
                            arrivals = listOf(Arrival(eta = Eta.In(3), stopsAway = 2)),
                        ),
                        StopArrivalRow(routeId = RouteId("2"), routeName = "2路", arrivals = emptyList(), hasClock = true),
                    ),
                    showClockButton = true,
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
