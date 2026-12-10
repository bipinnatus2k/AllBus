package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.designsystem.theme.Orange40
import io.allbus.core.designsystem.theme.Orange80
import io.allbus.core.designsystem.theme.RoadBlock
import io.allbus.core.designsystem.theme.RoadBusy
import io.allbus.core.designsystem.theme.RoadNormal
import io.allbus.core.model.BusOnRoute
import io.allbus.core.model.DirectionId
import io.allbus.core.model.RouteDirection
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.VehicleId
import io.allbus.core.model.VehicleStatus
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/** 路况状态,沿用原版 BusLine 三色语义(数据源扩展后由调用方传入,见 [RoadSegment])。 */
enum class RoadState { NORMAL, BUSY, BLOCK }

/**
 * 单站段内的路况段:start/ratio 相对本站站宽(仿 BusLine `BusLineItem.RoadState`)。
 * 例如 start=0.3、ratio=0.2 表示该站中心往下一站方向 30%~50% 的路段。
 */
data class RoadSegment(
    val start: Float,
    val ratio: Float,
    val state: RoadState,
)

/** 尺寸/字号常量,取值对齐原版 BusLineView 的密度换算并适度紧凑化。 */
private object BusLineMetrics {
    val stationWidth = 36.dp

    /** 少站均分视口时的站宽上限:超过即失去「线路图」形态(1–2 站线路不做整屏超宽)。 */
    val maxStationWidth = 120.dp
    val busRowTopPadding = 6.dp
    val busRowHeight = 22.dp
    val busRowGap = 2.dp
    val markerSlotHeight = 22.dp
    val numberGap = 4.dp
    val nameLineGap = 1.dp
    val strokeWidth = 3.dp
    val stationRadius = 7.dp
    val markerRadius = 10.dp
    val busIcon = 18.dp
    val busIconSmall = 13.dp
    val pinSize = 12.dp
    val markerArrowSize = 11.dp
    val metroIconSize = 16.dp
    val numberFontSize = 12.sp
    val platformFontSize = 9.sp
    val nameFont = 18.sp
    val nameFontSelected = 20.sp
    val nameFontMin = 9.sp
    val autoSizeStep = 1.sp

    /** 西文旋转站名的最大纵向长度(超出缩字号,仍超长则省略)。 */
    val latinNameMaxLength = 150.dp
    const val LUMINANCE_DARK_THRESHOLD = 0.5f

    /** 连线 Y 坐标 = 站圈槽位中心。 */
    val lineY: Dp = busRowTopPadding + busRowHeight + busRowGap + markerSlotHeight / 2
}

/**
 * 仿《车来了》BusLineView 的横向公交线路图(Compose 重写):
 * 站点横排、站名竖排(CJK 逐字/拉丁逐词)、灰色序号;连线以选中站为界区分
 * 已过(primary)/未到(outlineVariant);[trafficSegments]/[railwayStops] 无数据时
 * 回退为纯双色线、无地铁图标;公交车图标在站上方按驶向站定位(最近的画大图);
 * 选中站橙色高亮并自动滚动到可视区右侧。
 *
 * 选中态由调用方持有([selectedStopId],null 回退首站),组件保持无状态,
 * 便于后续在图上叠加选中站信息卡。
 */
@Suppress("LongMethod") // 线路图装配:自适应站宽 + 连线层 + 站列 + 车辆/图钉/选中标记多个 overlay 在同一画布层级
@Composable
fun StopTimeline(
    direction: RouteDirection,
    realtimeViews: List<StopRealtimeView>,
    onStopClick: (StopId) -> Unit,
    modifier: Modifier = Modifier,
    selectedStopId: StopId? = null,
    trafficSegments: Map<Int, List<RoadSegment>> = emptyMap(),
    railwayStops: Set<StopId> = emptySet(),
) {
    val cdTimeline = stringResource(R.string.cd_stop_list)
    if (direction.stops.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .testTag("route/timeline")
                .semantics { contentDescription = cdTimeline },
        )
        return
    }

    val selected = direction.stops.firstOrNull { it.stopId == selectedStopId } ?: direction.stops.first()
    val colorPass = MochiTheme.colorScheme.primary
    val colorUnreach = MochiTheme.colorScheme.outlineVariant
    // 玻璃语境适配(docs/liquid-glass-migration.md §四#14):站点圆点底色改读 Mochi 主题页面底槽,
    // 透明容器上与光场底色一致(AceBus --bg-2),不再假定 M3 surface 实底;选中站橙/路况三色原样保留
    val colorStation = MochiTheme.colorScheme.background
    val accent = if (MochiTheme.colorScheme.background.luminance() < BusLineMetrics.LUMINANCE_DARK_THRESHOLD) {
        Orange80
    } else {
        Orange40
    }

    val scroll = rememberScrollState()
    val density = LocalDensity.current

    // 车辆列表/最近车只在实时快照或选中站变化时重算(rolling 尺寸/快照逐帧读也不再重复分拣)
    val vehicles = remember(realtimeViews) {
        realtimeViews.firstOrNull()?.buses.orEmpty().distinctBy { it.vehicleId }
    }
    val nearestVehicleId = remember(vehicles, selected.seq) {
        vehicles.minByOrNull { abs(it.atStopSeq - selected.seq) }?.vehicleId
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("route/timeline")
            .semantics { contentDescription = cdTimeline },
    ) {
        // 站宽自适应视口:站点少时均分整屏(线路图不被挤在左边一小截),
        // 站点多时回退最小站宽并横向滚动。必须在 horizontalScroll 外层读宽度,
        // 滚动容器给子项的宽度约束是无限的。
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // 外层已对 stops.isEmpty() 提前返回;站宽 clamp 在 [最小站宽, 最大站宽]:
            // 少站均分视口撑满,但 1–2 站线路不做整屏超宽(读不出线路图形态);多站回退最小站宽滚动
            val stationWidth = remember(maxWidth, direction.stops.size) {
                val even = maxWidth / direction.stops.size.toFloat()
                even.coerceIn(BusLineMetrics.stationWidth, BusLineMetrics.maxStationWidth)
            }
            val stationPx = with(density) { stationWidth.toPx() }

            // 选中站自动滚动到可视区右侧(原版 onTapUp 的 startScroll 行为)。
            // 视口宽度 = 本 BoxWithConstraints 的 maxWidth(滚动容器撑满父宽),Layout 阶段
            // 经 ScrollState 写入;这里在协程里读快照值,不在组合期读写 state(避免反向写入与重组)。
            LaunchedEffect(selected.stopId, direction.stops.size, stationWidth) {
                val viewportPx = snapshotFlow { scroll.viewportSize }.first { it > 0 }
                val maxScroll = scroll.maxValue
                if (maxScroll <= 0) return@LaunchedEffect
                val target = (selectedCenterPx(selected.seq, stationPx) - viewportPx + stationPx).roundToInt()
                scroll.animateScrollTo(target.coerceIn(0, maxScroll))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scroll),
            ) {
                Box(
                    modifier = Modifier
                        .width(stationWidth * direction.stops.size)
                        // 连线层直接画在内容 Box 背后:少一个 Canvas 节点,尺寸换算与 Stroke 只在
                        // 尺寸/参数变化时重建,绘制期不再分配。
                        .stopsLineLayer(
                            stops = direction.stops,
                            selectedSeq = selected.seq,
                            trafficSegments = trafficSegments,
                            colorPass = colorPass,
                            colorUnreach = colorUnreach,
                            colorStation = colorStation,
                            accent = accent,
                            stationWidth = stationWidth,
                        ),
                ) {
                    Row {
                        direction.stops.forEach { stop ->
                            StationColumn(
                                stop = stop,
                                number = stop.seq + 1,
                                selected = stop.stopId == selected.stopId,
                                accent = accent,
                                contentColor = MochiTheme.colorScheme.onSurface,
                                mutedColor = MochiTheme.colorScheme.onSurfaceVariant,
                                railway = stop.stopId in railwayStops,
                                colorRailway = colorPass,
                                width = stationWidth,
                                onClick = { onStopClick(stop.stopId) },
                            )
                        }
                    }
                    SelectedMarkerArrow(selectedSeq = selected.seq, stationWidth = stationWidth)
                    VehicleOverlay(
                        vehicles = vehicles,
                        nearestVehicleId = nearestVehicleId,
                        stopsCount = direction.stops.size,
                        stationWidth = stationWidth,
                        tint = colorPass,
                    )
                    LocationPinOverlay(
                        vehicles = vehicles,
                        selectedSeq = selected.seq,
                        stopsCount = direction.stops.size,
                        stationWidth = stationWidth,
                        tint = colorPass,
                    )
                }
            }
        }
        // 车辆身份/拥挤度/路况:有数据才渲染(空数据零布局,不扰动原线路图)。
        vehicles.firstOrNull { it.vehicleId == nearestVehicleId }?.let { nearest ->
            VehicleDetailChips(
                vehicle = nearest,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}

/** 连线绘制层:尺寸换算与 Stroke 在 drawWithCache 初始化时算一次。 */
private fun Modifier.stopsLineLayer(
    stops: List<StopOnRoute>,
    selectedSeq: Int,
    trafficSegments: Map<Int, List<RoadSegment>>,
    colorPass: Color,
    colorUnreach: Color,
    colorStation: Color,
    accent: Color,
    stationWidth: Dp,
): Modifier = drawWithCache {
    val stationPx = stationWidth.toPx()
    val lineY = BusLineMetrics.lineY.toPx()
    val strokeWidth = BusLineMetrics.strokeWidth.toPx()
    val stationRadius = BusLineMetrics.stationRadius.toPx()
    val markerRadius = BusLineMetrics.markerRadius.toPx()
    val stationStroke = Stroke(strokeWidth)
    onDrawBehind {
        drawBusLine(
            stops = stops,
            selectedSeq = selectedSeq,
            trafficSegments = trafficSegments,
            colorPass = colorPass,
            colorUnreach = colorUnreach,
            colorStation = colorStation,
            accent = accent,
            stationPx = stationPx,
            lineY = lineY,
            strokeWidth = strokeWidth,
            stationRadius = stationRadius,
            markerRadius = markerRadius,
            stationStroke = stationStroke,
        )
    }
}

/** 连线(已过/未到/路况)+ 站圈 + 选中标记:尺寸换算与 Stroke 由 drawWithCache 预计算。 */
private fun DrawScope.drawBusLine(
    stops: List<StopOnRoute>,
    selectedSeq: Int,
    trafficSegments: Map<Int, List<RoadSegment>>,
    colorPass: Color,
    colorUnreach: Color,
    colorStation: Color,
    accent: Color,
    stationPx: Float,
    lineY: Float,
    strokeWidth: Float,
    stationRadius: Float,
    markerRadius: Float,
    stationStroke: Stroke,
) {
    val contentPx = size.width

    // 整条线用已过色,再覆盖选中站之后的未到段(原版两段 drawLine)
    drawLine(
        color = colorPass,
        start = Offset(stationPx / 2f, lineY),
        end = Offset(contentPx - stationPx / 2f, lineY),
        strokeWidth = strokeWidth,
    )
    if (selectedSeq < stops.lastIndex) {
        drawLine(
            color = colorUnreach,
            start = Offset(selectedCenterPx(selectedSeq, stationPx), lineY),
            end = Offset(contentPx - stationPx / 2f, lineY),
            strokeWidth = strokeWidth,
        )
    }
    // 路况三色段覆盖(无数据时保持上面的双色线,即 fallback 样式)
    stops.forEach { stop ->
        trafficSegments[stop.seq]?.forEach { segment ->
            val color = when (segment.state) {
                RoadState.NORMAL -> RoadNormal
                RoadState.BUSY -> RoadBusy
                RoadState.BLOCK -> RoadBlock
            }
            val from = selectedCenterPx(stop.seq, stationPx)
            val startX = (from + segment.start * stationPx).coerceAtLeast(stationPx / 2f)
            val endX = (from + (segment.start + segment.ratio) * stationPx)
                .coerceAtMost(contentPx - stationPx / 2f)
            if (endX > startX) {
                drawLine(color, Offset(startX, lineY), Offset(endX, lineY), strokeWidth)
            }
        }
    }
    // 站圈:统一已过色描边 + 底色填充(原版样式)
    stops.forEach { stop ->
        val center = Offset(selectedCenterPx(stop.seq, stationPx), lineY)
        drawCircle(colorStation, stationRadius, center)
        drawCircle(colorPass, stationRadius, center, style = stationStroke)
    }
    // 选中站:橙色实心标记(白色导航箭头由 overlay Icon 绘制)
    drawCircle(accent, markerRadius, Offset(selectedCenterPx(selectedSeq, stationPx), lineY))
}

/** 单站列:公交图标占位 + 站圈槽位 + 序号 + 竖排站名 + 可选地铁图标。 */
@Composable
private fun StationColumn(
    stop: StopOnRoute,
    number: Int,
    selected: Boolean,
    accent: Color,
    contentColor: Color,
    mutedColor: Color,
    railway: Boolean,
    colorRailway: Color,
    width: Dp,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .semantics { contentDescription = stop.name },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(BusLineMetrics.busRowTopPadding + BusLineMetrics.busRowHeight + BusLineMetrics.busRowGap))
        Spacer(Modifier.height(BusLineMetrics.markerSlotHeight))
        Spacer(Modifier.height(BusLineMetrics.numberGap))
        BasicText(
            text = number.toString(),
            style = TextStyle(fontSize = BusLineMetrics.numberFontSize, color = mutedColor),
            maxLines = 1,
        )
        VerticalName(
            name = stop.name,
            selected = selected,
            color = if (selected) accent else contentColor,
        )
        // 站台码(GTFS platform_code):有值才出现;窄列单行小字,不改变站名竖排布局
        stop.platformCode?.takeIf { it.isNotBlank() }?.let { code ->
            BasicText(
                text = code,
                style = TextStyle(fontSize = BusLineMetrics.platformFontSize, color = mutedColor),
                maxLines = 1,
                modifier = Modifier.testTag("route/timeline/platform"),
            )
        }
        if (railway) {
            MochiIonicon(
                name = "train",
                contentDescription = null,
                tint = colorRailway,
                size = BusLineMetrics.metroIconSize,
            )
        }
    }
}

/**
 * 站名:CJK 逐字竖排(原版《车来了》样式);纯拉丁/西文名沿时间轴旋转 90° 单行排,
 * 不再把每个词压进 36dp 站宽里缩到 9sp。混排(含 CJK)仍走逐字/逐词竖排。
 */
@Composable
private fun VerticalName(name: String, selected: Boolean, color: Color) {
    val font = if (selected) BusLineMetrics.nameFontSelected else BusLineMetrics.nameFont
    if (isCjkText(name)) {
        val chunks = remember(name) { verticalChunks(name) }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(BusLineMetrics.nameLineGap),
        ) {
            chunks.forEach { chunk ->
                BasicText(
                    text = chunk,
                    // 收紧行高,还原原版竖排文字近乎连续的节奏
                    style = TextStyle(fontSize = font, lineHeight = font * 1.1f, color = color),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = BusLineMetrics.nameFontMin,
                        maxFontSize = font,
                        stepSize = BusLineMetrics.autoSizeStep,
                    ),
                )
            }
        }
    } else {
        RotatedLatinName(name = name, font = font, color = color)
    }
}

/** 西文站名整体旋转 90°(自下而上),宽度只占一个行高,长词也保持正常字号。 */
@Composable
private fun RotatedLatinName(name: String, font: TextUnit, color: Color) {
    BasicText(
        text = name,
        style = TextStyle(fontSize = font, lineHeight = font * 1.1f, color = color),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(
            minFontSize = BusLineMetrics.nameFontMin,
            maxFontSize = font,
            stepSize = BusLineMetrics.autoSizeStep,
        ),
        modifier = Modifier
            .rotatedVerticalText(BusLineMetrics.latinNameMaxLength)
            .padding(vertical = 2.dp),
    )
}

/**
 * 把横向文本节点旋转 90° 变成竖排:[layout] 交换上报的宽高,再用 [placeWithLayer]
 * 以左上角为原点顺时针旋转、向右平移一个行高,让文字自上而下落在窄列内
 * (CJK 站名也是自上而下,西文起点与序号对齐)。
 * 测量时给文本一个最大长度 [maxLength],超长站名由 [TextAutoSize] 缩字号兜底。
 */
private fun Modifier.rotatedVerticalText(maxLength: Dp): Modifier = this
    .layout { measurable, _ ->
        val maxLengthPx = maxLength.roundToPx()
        val placeable = measurable.measure(
            Constraints(
                minWidth = 0,
                maxWidth = maxLengthPx,
                minHeight = 0,
                maxHeight = Constraints.Infinity,
            ),
        )
        layout(placeable.height, placeable.width) {
            placeable.placeWithLayer(0, 0) {
                rotationZ = 90f
                transformOrigin = TransformOrigin(0f, 0f)
                // 旋转后内容落在 x ∈ [-height, 0],右移一个行高铺满上报宽度
                translationX = placeable.height.toFloat()
            }
        }
    }

/** 选中站标记内的白色导航箭头(原版 ic_current_bus_station)。 */
@Composable
private fun SelectedMarkerArrow(selectedSeq: Int, stationWidth: Dp) {
    MochiIonicon(
        name = "navigate",
        contentDescription = null,
        tint = Color.White,
        size = BusLineMetrics.markerArrowSize,
        modifier = Modifier
            .offset {
                val stationPx = stationWidth.toPx()
                val lineY = BusLineMetrics.lineY.toPx()
                val arrowPx = BusLineMetrics.markerArrowSize.toPx()
                IntOffset(
                    (selectedCenterPx(selectedSeq, stationPx) - arrowPx / 2f).roundToInt(),
                    (lineY - arrowPx / 2f).roundToInt(),
                )
            },
    )
}

/** 公交车图标层:最近的车大图,其余小图,底对齐公交行。 */
@Composable
private fun VehicleOverlay(
    vehicles: List<BusOnRoute>,
    nearestVehicleId: VehicleId?,
    stopsCount: Int,
    stationWidth: Dp,
    tint: Color,
) {
    vehicles.filter { it.status != VehicleStatus.OFFLINE }.forEach { bus ->
        val big = bus.vehicleId == nearestVehicleId
        val busSize = if (big) BusLineMetrics.busIcon else BusLineMetrics.busIconSmall
        MochiIonicon(
            name = "bus",
            style = MochiIconStyle.Filled,
            contentDescription = null,
            tint = tint,
            size = busSize,
            modifier = Modifier
                .offset {
                    val stationPx = stationWidth.toPx()
                    val contentPx = stationPx * stopsCount
                    val iconPx = busSize.toPx()
                    val bottomPx = (BusLineMetrics.busRowTopPadding + BusLineMetrics.busRowHeight).toPx()
                    val centerX = busCenterPx(bus, stationPx, contentPx, iconPx)
                    IntOffset((centerX - iconPx / 2f).roundToInt(), (bottomPx - iconPx).roundToInt())
                },
        )
    }
}

/**
 * 选中站上方的定位图钉(原版 ic_current_bus_station_location):
 * 有车正驶向/停靠选中站、且不与公交图标矩形重叠时才显示(原版 hit() 规则)。
 */
@Composable
private fun LocationPinOverlay(
    vehicles: List<BusOnRoute>,
    selectedSeq: Int,
    stopsCount: Int,
    stationWidth: Dp,
    tint: Color,
) {
    val bus = vehicles
        .firstOrNull { it.atStopSeq == selectedSeq && it.status != VehicleStatus.OFFLINE }
        ?: return
    val overlaps = with(LocalDensity.current) {
        val stationPx = stationWidth.toPx()
        val contentPx = stationPx * stopsCount
        val busCenter = busCenterPx(bus, stationPx, contentPx, BusLineMetrics.busIcon.toPx())
        val pinCenter = selectedCenterPx(selectedSeq, stationPx)
        abs(busCenter - pinCenter) < (BusLineMetrics.busIcon + BusLineMetrics.pinSize).toPx() / 2f
    }
    if (overlaps) return
    MochiIonicon(
        name = "location",
        style = MochiIconStyle.Filled,
        contentDescription = null,
        tint = tint,
        size = BusLineMetrics.pinSize,
        modifier = Modifier
            .offset {
                val stationPx = stationWidth.toPx()
                val markerTopPx = BusLineMetrics.lineY.toPx() - BusLineMetrics.markerRadius.toPx()
                val pinPx = BusLineMetrics.pinSize.toPx()
                IntOffset(
                    (selectedCenterPx(selectedSeq, stationPx) - pinPx / 2f).roundToInt(),
                    (markerTopPx - pinPx - 2.dp.toPx()).roundToInt(),
                )
            },
    )
}

/** 站中心 X 坐标(px)。 */
private fun selectedCenterPx(seq: Int, stationPx: Float): Float = (seq + 0.5f) * stationPx

/**
 * 车辆中心 X 坐标(px):AT_STOP 停在目标站正上方;MOVING 位于目标站前一站段中部
 * (对齐原版 demo busPosition 30~80 的站间视觉位置),并收拢在内容范围内。
 */
private fun busCenterPx(bus: BusOnRoute, stationPx: Float, contentPx: Float, iconPx: Float): Float {
    val center = when (bus.status) {
        VehicleStatus.AT_STOP -> (bus.atStopSeq + 0.5f) * stationPx
        else -> (bus.atStopSeq - 0.5f) * stationPx
    }
    return center.coerceIn(iconPx / 2f, (contentPx - iconPx / 2f).coerceAtLeast(iconPx / 2f))
}

/** 站名是否包含 CJK 字符;非 CJK(拉丁/西里尔等)站名走旋转单行排。 */
private fun isCjkText(name: String): Boolean = name.any(::isVerticalSingleChar)

/**
 * 竖排分块:CJK(含 CJK 标点/全角符号)逐字成块,拉丁字母/数字等连续串成词,
 * 空格断行。中文站名与原版逐字竖排一致;波兰文/英文站名按词竖排保证可读。
 */
internal fun verticalChunks(name: String): List<String> {
    val chunks = mutableListOf<String>()
    val word = StringBuilder()
    fun flushWord() {
        if (word.isNotEmpty()) {
            chunks += word.toString()
            word.clear()
        }
    }
    name.forEach { char ->
        when {
            char.isWhitespace() -> flushWord()
            isVerticalSingleChar(char) -> {
                flushWord()
                chunks += char.toString()
            }

            else -> word.append(char)
        }
    }
    flushWord()
    return chunks.ifEmpty { listOf(name) }
}

private fun isVerticalSingleChar(char: Char): Boolean {
    when (Character.UnicodeScript.of(char.code)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        -> return true

        else -> Unit
    }
    return char.code in 0x3000..0x303F || char.code in 0xFF00..0xFFEF
}

/** 横向线路图:5 站 + 2 车 + 路况段 + 地铁站,选中第 3 站(连线分色/竖排站名/车辆图标全分支可见)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StopTimelinePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background)) {
            StopTimeline(
                direction = previewDirection(),
                realtimeViews = previewRealtimeViews(),
                selectedStopId = StopId("s3"),
                onStopClick = {},
                trafficSegments = mapOf(
                    1 to listOf(RoadSegment(start = 0.3f, ratio = 0.2f, state = RoadState.BUSY)),
                    3 to listOf(RoadSegment(start = 0f, ratio = 0.5f, state = RoadState.BLOCK)),
                ),
                railwayStops = setOf(StopId("s4")),
            )
        }
    }
}

private fun previewDirection(): RouteDirection = RouteDirection(
    id = DirectionId("0"),
    name = "去程",
    stops = listOf(
        StopOnRoute(StopId("s1"), "客运站", 0),
        StopOnRoute(StopId("s2"), "人民广场", 1),
        StopOnRoute(StopId("s3"), "行政中心", 2, platformCode = "A"),
        StopOnRoute(StopId("s4"), "中心医院", 3),
        StopOnRoute(StopId("s5"), "科技园区", 4),
    ),
)

private fun previewRealtimeViews(): List<StopRealtimeView> {
    val vehicles = listOf(
        BusOnRoute(vehicleId = VehicleId("v1"), label = "1-001", atStopSeq = 1, status = VehicleStatus.AT_STOP),
        BusOnRoute(vehicleId = VehicleId("v2"), label = "1-002", atStopSeq = 3, status = VehicleStatus.MOVING),
    )
    return (0..4).map { seq -> StopRealtimeView(seq, vehicles.filter { it.atStopSeq >= seq }) }
}
