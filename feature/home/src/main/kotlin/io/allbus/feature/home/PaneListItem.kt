package io.allbus.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.border
import androidx.compose.foundation.style.contentPadding
import androidx.compose.foundation.style.hovered
import androidx.compose.foundation.style.styleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTimeFilled
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.outlined.MoreTime
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.revenuecat.placeholder.placeholder
import io.allbus.core.component.list.AppListItem
import io.allbus.core.data.RowRealtime
import io.allbus.core.data.StopArrivalRow
import io.allbus.core.designsystem.R as DesignsystemR
import io.allbus.core.designsystem.semantic.ArrivalBadge
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Arrival
import io.allbus.core.model.Eta
import io.allbus.core.model.RouteId
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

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
) {
    AppListItem(
        modifier = modifier,
        onClick = onClick,
        leadingContent = {
            Icon(Icons.Default.Route, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        },
        overlineContent = { Text(static.routeName, style = MaterialTheme.typography.titleMedium) },
        headlineContent = {
            static.stopName?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        supportingContent = {
            static.headsign?.let {
                Text(stringResource(R.string.home_row_to, it), style = MaterialTheme.typography.labelMedium)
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
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        endContent = trailingContent,
    )
}

@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
private fun ClockChip(hasClock: Boolean, onClick: () -> Unit) {

            Row(
                modifier = Modifier
                    .clickable(onClick = onClick)
                    .clip(RoundedCornerShape(12.dp))
                    .styleable {
                        border(1.dp,Color.DarkGray)
                        background(Color(0xFF388E3C))
                        hovered {
                            background(Color.LightGray)
                        }
                        contentPadding(horizontal = 6.dp, vertical = 3.dp)
                    }
                    ,
            ) {
                Icon(
                    modifier = Modifier.size(12.dp),
                    imageVector = if (hasClock) Icons.Filled.AccessTimeFilled else Icons.Outlined.MoreTime,
                    contentDescription = null,
                    tint = if (hasClock) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = stringResource(if (hasClock) R.string.home_row_clock_on else R.string.home_row_clock_set),
                    style = MaterialTheme.typography.labelSmall,
                )
            }


}

/** 站点行:站名 + 类型(历史/收藏里的站点条目);实时尾槽由列表注入。 */
@Composable
fun StopListItem(
    stopName: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    realtime: @Composable () -> Unit = {},
) = AppListItem(
    modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    leadingContent = {
        Icon(
            imageVector = Icons.Filled.Place,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    },
    overlineContent = { Text(stopName, style = MaterialTheme.typography.titleMedium) },
    supportingContent = {
        Text(
            text = stringResource(DesignsystemR.string.search_kind_stop),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    },
    trailingContent = realtime,
)

/**
 * 实时槽叶子(状态提升):有到站 → [ArrivalBadge](颜色语义内建);
 * 无到站 → 「暂无实时」浅色文案;[routeName] 可选小字(站点行)。
 */
@Composable
fun RealtimeStatus(routeName: String?, arrival: Arrival?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.End) {
        routeName?.let {
            Text(text = it, style = MaterialTheme.typography.labelSmall)
        }
        if (arrival != null) {
            ArrivalBadge(eta = arrival.eta, stopsAway = arrival.stopsAway)
        } else {
            Text(
                text = noRealtimeText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

/**
 * 附近站点卡(主页预览与附近详情共用同一渲染,过渡首帧内容一致):
 * 标题行 → 站点详情;卡内每条线路一行 [RouteListItem](per-route 实时槽)。
 * loading → 卡内骨架;空 routes → 「暂无实时」;主页传 [onNavigateRoute]/[onClickClock] 为 null(无提醒按钮)。
 */
@Composable
fun NearbyStopCard(
    stopName: String,
    meta: String?,
    loading: Boolean,
    routes: List<StopArrivalRow>,
    showClockButton: Boolean,
    modifier: Modifier = Modifier,
    onOpenStop: () -> Unit = {},
    onNavigateRoute: ((RouteId) -> Unit)? = null,
    onClickClock: ((StopArrivalRow) -> Unit)? = null,
) {
    StopCard(
        stopName = stopName,
        meta = meta,
        onOpenStop = onOpenStop,
        modifier = modifier,
    ) {
        when {
            loading -> RouteListItemPlaceholder()
            routes.isEmpty() -> Text(
                text = noRealtimeText(),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 6.dp),
            )

            else -> routes.forEach { route ->
                RouteListItem(
                    static = RouteRowStatic(
                        routeName = route.routeName,
                        stopName = stopName,
                        hasClock = route.hasClock,
                        showClockButton = showClockButton,
                    ),
                    onClick = onNavigateRoute?.let { navigate -> { navigate(route.routeId) } },
                    onClickSetClock = { onClickClock?.invoke(route) },
                    realtime = { RealtimeStatus(routeName = null, arrival = route.arrivals.firstOrNull()) },
                )
            }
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
        Surface(Modifier.fillMaxWidth()) {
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

/** 站点行:实时尾槽挂首条线路名 + 到站角标。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StopListItemPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
            StopListItem(
                stopName = "中心站",
                onClick = {},
                realtime = { RealtimeStatus(routeName = "1路", arrival = Arrival(eta = Eta.In(5), stopsAway = 3)) },
            )
        }
    }
}

/** 分页/加载中的行骨架(shimmer 占位)。 */
@Preview(showBackground = true)
@Composable
private fun RouteListItemPlaceholderPreview() {
    AllBusTheme(isDynamicColor = false) {
        Surface(Modifier.fillMaxWidth()) {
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
        Surface(Modifier.fillMaxWidth()) {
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
                    onOpenStop = {},
                    onNavigateRoute = {},
                    onClickClock = {},
                )
            }
        }
    }
}

// endregion
