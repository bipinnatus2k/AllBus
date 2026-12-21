package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.Eta
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val RouteCardCorner = 20.dp
private val RouteBadgeCorner = 8.dp

/** 线号徽章(设计稿「Compact Badge」):主色 14% 底、主色粗体线号，最小宽 58、高 24。 */
@Composable
fun RouteBadge(
    routeName: String,
    modifier: Modifier = Modifier,
) {
    val shape = remember { MochiRoundedRectangle(RouteBadgeCorner) }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 58.dp, minHeight = 24.dp)
            .background(MochiTheme.colorScheme.primary.copy(alpha = 0.14f), shape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = routeName,
            style = MochiTheme.textStyles.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = MochiTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * v3「Route Card · Compact v2」:圆角 20 卡片，内边距 16、元素间距 6；
 * 自上而下为「徽章 + 开往方向」、[content](到站行 / 实时槽)、区间文本与可选 [footer]。
 * 首页关注线路卡与站点详情「下一班」共用这一骨架。
 */
@Composable
fun RouteCard(
    routeName: String,
    headsign: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    range: String? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = remember { MochiRoundedRectangle(RouteCardCorner) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MochiDefaults.groupedContainer())
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RouteBadge(routeName)
            headsign?.takeIf { it.isNotBlank() }?.let { direction ->
                Text(
                    text = stringResource(R.string.arrival_headsign_to, direction),
                    style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        content()
        range?.takeIf { it.isNotBlank() }?.let { text ->
            Text(
                text = text,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        footer?.invoke()
    }
}

/**
 * 紧凑卡片的到站行:26sp 粗体主色 ETA + 13sp 站距(两值齐备才拼、缺一显一)。
 * [stopsAway] 为空或 0 时不显示站距;无到站数据时由调用方传入 null 走「暂无实时」。
 */
@Composable
fun RouteArrivalRow(
    eta: Eta?,
    stopsAway: Int?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (eta == null) {
            Text(
                text = stringResource(R.string.route_card_no_realtime),
                style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            return@Row
        }
        val text = arrivalBadgeText(eta, stopsAway)
        Text(
            text = text,
            style = MochiTheme.textStyles.headlineSmall.copy(
                fontSize = 26.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = if (eta == Eta.AtStop || eta is Eta.In) {
                MochiTheme.colorScheme.primary
            } else {
                MochiTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("home/card/eta"),
        )
        stopsAway?.takeIf { it > 0 }?.let { stops ->
            Text(
                text = pluralStringResource(R.plurals.route_card_stops_away, stops, stops),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.testTag("home/card/stops"),
            )
        }
    }
}

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Column(
            modifier = Modifier.background(MochiDefaults.groupedBackground()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RouteCard(
                routeName = "B737",
                headsign = "世界之窗",
                range = "科技园总站 → 世界之窗",
                onClick = {},
            ) {
                RouteArrivalRow(eta = Eta.In(3), stopsAway = 2)
            }
            RouteCard(routeName = "E19", headsign = "高新园北", range = null, onClick = {}) {
                RouteArrivalRow(eta = Eta.AtStop, stopsAway = 0)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun RouteBadgePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiDefaults.groupedBackground()).padding(16.dp)) {
            RouteBadge("B737")
        }
    }
}

// endregion
