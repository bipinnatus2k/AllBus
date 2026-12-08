package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.ArrivalBadgeSpec
import io.allbus.core.designsystem.semantic.StopRealtimeView
import io.allbus.core.designsystem.semantic.arrivalBadgeSpec
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import kotlinx.coroutines.flow.first
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/** 单站在纵向时间轴上的运行状态。 */
enum class StopState {
    PASSED,
    CURRENT,
    UPCOMING,
}

/**
 * 纵向时间轴的车辆锚点:[targetSeq] = 该车正驶向/停靠的站;
 * [atStop] = true 停靠在站上,false 在途中(协议无站间插值,取段中 0.5,与横向线路图同近似)。
 */
data class VerticalVehicleAnchor(val targetSeq: Int, val atStop: Boolean)

private val VerticalRowHeight = 96.dp
private val VerticalAxisWidth = 40.dp
private val VerticalVehicleSize = 24.dp

/** 站台码展示值(GTFS platform_code);空白/缺失 → null,不渲染站台行。 */
internal fun platformCodeLabel(stop: StopOnRoute): String? =
    stop.platformCode?.takeIf { it.isNotBlank() }

/**
 * 纵向站点时间轴(smartbus-beijing「纵向视图」还原,由未接线的 BusTimelineScreen 原型改造):
 * 轴线在左、站名卡片在右;front-most 车决定各站状态,车辆图标按锚点绘制
 * (途中车画在其目标站行的上缘,避免被 LazyColumn 后续行覆盖);
 * 选中站高亮并自动滚动到视口中部。配色全部走语义 token。
 */
@Composable
fun VerticalStopTimeline(
    direction: RouteDirection,
    realtimeViews: List<StopRealtimeView>,
    onStopClick: (StopId) -> Unit,
    modifier: Modifier = Modifier,
    selectedStopId: StopId? = null,
) {
    val states = remember(direction.stops, realtimeViews) {
        verticalStopStates(direction.stops, realtimeViews)
    }
    val anchors = remember(realtimeViews) { verticalVehicleAnchors(realtimeViews) }
    // 每行只做 O(1) 查表,替代原来每行 4 次全量 filter。
    val atStopBySeq = remember(anchors) { anchors.filter { it.atStop }.groupBy { it.targetSeq } }
    val approachingBySeq = remember(anchors) { anchors.filterNot { it.atStop }.groupBy { it.targetSeq } }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val selectedSeq = selectedStopId?.let { sel -> direction.stops.firstOrNull { it.stopId == sel }?.seq }
    val frontAnchorSeq = anchors.firstOrNull()?.targetSeq
    var autoScrolled by remember(direction) { mutableStateOf(false) }

    suspend fun scrollToFocus(seq: Int) {
        // 视口高度在 Layout 后才有值;在协程里等非零快照,避免组合期读写 state。
        val viewportHeight = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        val rowPx = with(density) { VerticalRowHeight.roundToPx() }
        listState.scrollToItem(
            index = seq.coerceIn(0, direction.stops.lastIndex),
            scrollOffset = -((viewportHeight - rowPx) / 2).coerceAtLeast(0),
        )
    }

    // 用户选中站:定位到该站(仅随选中态/方向变化触发)。
    LaunchedEffect(selectedSeq, direction.stops.size) {
        val seq = selectedSeq ?: return@LaunchedEffect
        scrollToFocus(seq)
    }
    // 未选中:只在首轮拿到实时数据时定位一次到前车目标站,后续轮询不再打断手动滚动。
    LaunchedEffect(frontAnchorSeq != null, direction.stops.size) {
        if (selectedSeq != null || autoScrolled) return@LaunchedEffect
        val seq = frontAnchorSeq ?: return@LaunchedEffect
        autoScrolled = true
        scrollToFocus(seq)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("route/vertical-timeline"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
    ) {
        itemsIndexed(
            items = direction.stops,
            key = { _, stop -> stop.stopId.raw },
            contentType = { _, _ -> "stop" },
        ) { index, stop ->
            VerticalStopRow(
                stop = stop,
                isFirst = index == 0,
                isLast = index == direction.stops.lastIndex,
                state = states[index],
                etaSpec = verticalEtaSpec(realtimeViews, index),
                selected = stop.stopId == selectedStopId,
                atStopAnchors = atStopBySeq[index].orEmpty(),
                approachingAnchors = approachingBySeq[index].orEmpty(),
                nextSegmentInProgress = approachingBySeq[index + 1].orEmpty().isNotEmpty(),
                onClick = { onStopClick(stop.stopId) },
            )
        }
    }
}

@Composable
private fun VerticalStopRow(
    stop: StopOnRoute,
    isFirst: Boolean,
    isLast: Boolean,
    state: StopState,
    etaSpec: ArrivalBadgeSpec?,
    selected: Boolean,
    atStopAnchors: List<VerticalVehicleAnchor>,
    approachingAnchors: List<VerticalVehicleAnchor>,
    nextSegmentInProgress: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(VerticalRowHeight)
            .clickable(onClick = onClick)
            .semantics { contentDescription = stop.name },
    ) {
        // 轴线绘制层:上下连接线 + 站圈
        VerticalAxisCanvas(
            isFirst = isFirst,
            isLast = isLast,
            state = state,
            nextSegmentInProgress = nextSegmentInProgress,
            modifier = Modifier
                .width(VerticalAxisWidth)
                .fillMaxHeight(),
        )

        // 车辆图标层:停靠车压在站圈上;途中车悬在本行上缘(= 上一段中点,叠画在前一行之上)
        Box(modifier = Modifier.matchParentSize()) {
            val iconStart = VerticalAxisWidth / 2 - VerticalVehicleSize / 2
            atStopAnchors.forEach { _ ->
                VehicleIcon(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = iconStart),
                )
            }
            approachingAnchors.forEach { _ ->
                VehicleIcon(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = iconStart)
                        .offset(y = -VerticalRowHeight / 2),
                )
            }
        }

        // 右侧站点信息(玻璃语境:行卡底读 Mochi 页面底槽,透明容器上与光场同色,与横向时间轴一致)
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = VerticalAxisWidth)
                .fillMaxHeight()
                .padding(vertical = 6.dp)
                .fillMaxWidth()
                .clip(MochiTheme.shapes.medium)
                .background(if (selected) scheme.secondaryContainer else MochiTheme.colorScheme.background),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stop.name,
                        style = MochiTheme.textStyles.titleMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    platformCodeLabel(stop)?.let { code ->
                        Text(
                            text = stringResource(R.string.route_platform_code, code),
                            modifier = Modifier.testTag("route/timeline/platform"),
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                StopStateTag(state, etaSpec)
            }
        }
    }
}

/** 轴线画布:上/下连接线(已过色/未到色/在途分段) + 站圈(实心/空心)。 */
@Composable
private fun VerticalAxisCanvas(
    isFirst: Boolean,
    isLast: Boolean,
    state: StopState,
    nextSegmentInProgress: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val colorPassed = scheme.primary
    val colorUpcoming = scheme.outlineVariant
    // 玻璃语境:站圈底色读 Mochi 页面底槽,透明容器上与光场底色一致(同 designsystem/semantic/StopTimeline)。
    val colorStation = MochiTheme.colorScheme.background
    // 尺寸换算/Stroke 只在行尺寸或状态变化时重建,绘制期零分配。
    Box(
        modifier = modifier.drawWithCache {
            val lineX = size.width / 2f
            val centerY = size.height / 2f
            val stroke = 3.dp.toPx()
            val strokeStyle = Stroke(stroke)
            val stationDot = 7.dp.toPx()
            val innerDot = 2.5.dp.toPx()
            onDrawBehind {
                // 上连接线:本站已过/正停靠 → 已过色;否则未到色(在途段由上一行的下连接线着色)
                if (!isFirst) {
                    drawLine(
                        color = if (state == StopState.PASSED || state == StopState.CURRENT) {
                            colorPassed
                        } else {
                            colorUpcoming
                        },
                        start = Offset(lineX, 0f),
                        end = Offset(lineX, centerY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
                // 下连接线:下一站已过 → 全程已过色;有车驶向下一站 → 已过色半段 + 未到色半段
                if (!isLast) {
                    val nextPassed = state == StopState.PASSED || state == StopState.CURRENT
                    val color = if (nextPassed || nextSegmentInProgress) colorPassed else colorUpcoming
                    drawLine(
                        color = color,
                        start = Offset(lineX, centerY),
                        end = Offset(lineX, size.height),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
                // 站圈(玻璃语境:圆点底读 Mochi 页面底槽,同 designsystem/semantic/StopTimeline 的适配)
                when (state) {
                    StopState.PASSED, StopState.CURRENT -> {
                        drawCircle(colorPassed, stationDot, Offset(lineX, centerY))
                        drawCircle(colorStation, innerDot, Offset(lineX, centerY))
                    }

                    StopState.UPCOMING -> {
                        drawCircle(colorStation, stationDot, Offset(lineX, centerY))
                        drawCircle(colorUpcoming, stationDot, Offset(lineX, centerY), style = strokeStyle)
                    }
                }
            }
        },
    )
}

@Composable
private fun VehicleIcon(modifier: Modifier = Modifier) {
    // 玻璃语境:浮动车辆圆牌底读 Mochi 页面底槽(透明容器适配,与站圈同色)。
    Box(
        modifier = modifier
            .size(VerticalVehicleSize)
            .shadow(4.dp, CircleShape)
            .background(MochiTheme.colorScheme.background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        MochiIonicon(
            name = "bus",
            style = MochiIconStyle.Filled,
            contentDescription = null,
            tint = MochiTheme.colorScheme.primary,
            size = 16.dp,
        )
    }
}

@Composable
private fun StopStateTag(state: StopState, etaSpec: ArrivalBadgeSpec?) {
    val text: String
    val container: Color
    val content: Color
    when (state) {
        StopState.PASSED -> {
            text = stringResource(R.string.route_view_stop_passed)
            container = MochiTheme.colorScheme.secondaryContainer
            content = MochiTheme.colorScheme.onSecondaryContainer
        }

        StopState.CURRENT -> {
            text = stringResource(R.string.route_view_stop_current)
            container = MochiTheme.colorScheme.primaryContainer
            content = MochiTheme.colorScheme.onPrimaryContainer
        }

        StopState.UPCOMING -> {
            text = etaSpec?.let { badgeText(it) } ?: stringResource(R.string.route_view_stop_upcoming)
            container = MochiTheme.colorScheme.surfaceVariant
            content = MochiTheme.colorScheme.onSurfaceVariant
        }
    }
    Box(
        modifier = Modifier
            .clip(MochiTheme.shapes.small)
            .background(container),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MochiTheme.textStyles.labelSmall,
            color = content,
        )
    }
}

// ======================================================
// 纯函数映射(JVM 可测)
// ======================================================

/**
 * 各站状态:front-most 车(非停运、atStopSeq 最大)驶离的站 = PASSED;
 * 其停靠目标站(AT_STOP)= CURRENT;其余 UPCOMING。无车全 UPCOMING。
 */
internal fun verticalStopStates(stops: List<StopOnRoute>, views: List<StopRealtimeView>): List<StopState> {
    val all = views.firstOrNull()?.buses.orEmpty()
    if (all.isEmpty()) return stops.map { StopState.UPCOMING }
    val front = all.maxBy { it.atStopSeq }
    return stops.map { stop ->
        when {
            stop.seq < front.atStopSeq -> StopState.PASSED
            stop.seq == front.atStopSeq && front.status == VehicleStatus.AT_STOP -> StopState.CURRENT
            else -> StopState.UPCOMING
        }
    }
}

/** 车辆锚点(按 vehicleId 去重):AT_STOP → 停靠锚点;MOVING → 途中锚点。 */
internal fun verticalVehicleAnchors(views: List<StopRealtimeView>): List<VerticalVehicleAnchor> =
    views.firstOrNull()?.buses.orEmpty()
        .distinctBy { it.vehicleId }
        .map { VerticalVehicleAnchor(targetSeq = it.atStopSeq, atStop = it.status == VehicleStatus.AT_STOP) }

/** 该站的到站预报规格(驶向该站的最近一辆车);无车或无 eta 时 UPCOMING 标签回退「未到站」。 */
internal fun verticalEtaSpec(views: List<StopRealtimeView>, seq: Int): ArrivalBadgeSpec? =
    views.getOrNull(seq)?.buses?.firstOrNull()?.eta?.let { eta -> arrivalBadgeSpec(eta, null) }

// region Preview

/** 纵向时间轴:5 站 + 2 车,选中第 3 站(静态预览不触发自动滚动,渲染首帧布局)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun VerticalStopTimelinePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background)) {
            Box(modifier = Modifier.height(280.dp)) {
                VerticalStopTimeline(
                    direction = previewDirection(),
                    realtimeViews = previewRealtimeViews(),
                    selectedStopId = StopId("s3"),
                    onStopClick = {},
                )
            }
        }
    }
}

private fun previewDirection(): RouteDirection = RouteDirection(
    id = DirectionId("0"),
    name = "去程",
    stops = listOf(
        StopOnRoute(StopId("s1"), "老山公交场站", 0),
        StopOnRoute(StopId("s2"), "八里庄", 1),
        StopOnRoute(StopId("s3"), "天安门西", 2),
        StopOnRoute(StopId("s4"), "人民广场", 3),
        StopOnRoute(StopId("s5"), "四惠枢纽站", 4),
    ),
)

private fun previewRealtimeViews(): List<StopRealtimeView> {
    val vehicles = listOf(
        BusOnRoute(vehicleId = VehicleId("v1"), atStopSeq = 1, status = VehicleStatus.AT_STOP),
        BusOnRoute(vehicleId = VehicleId("v2"), atStopSeq = 3, status = VehicleStatus.MOVING),
    )
    return (0..4).map { seq -> StopRealtimeView(seq, vehicles.filter { it.atStopSeq >= seq }) }
}

// endregion
