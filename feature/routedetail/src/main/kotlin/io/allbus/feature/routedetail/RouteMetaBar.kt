package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.South
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val metaTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** LocalTime → 「HH:mm」;null 返回 null。 */
internal fun LocalTime?.metaText(): String? = this?.format(metaTimeFormatter)

/**
 * 线路信息条(smartbus-beijing RouteMeta 还原):起终点竖排 + 圆形换向钮 + 首末/票价胶囊 + 发车时刻表入口。
 * 吸顶由外层屏负责;里程/换乘徽章协议无字段,不渲染。
 */
@Composable
fun RouteMetaBar(
    startName: String,
    endName: String,
    firstBus: LocalTime?,
    lastBus: LocalTime?,
    fare: String?,
    onToggleDirection: () -> Unit,
    onOpenSchedule: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = startName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Filled.South,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(vertical = 2.dp)
                            .size(16.dp),
                    )
                    Text(
                        text = endName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(
                        onClick = onToggleDirection,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("direction/switcher"),
                    ) {
                        Icon(imageVector = Icons.Filled.SwapHoriz, contentDescription = stringResource(R.string.route_toggle_direction))
                    }
                    Text(
                        text = stringResource(R.string.route_toggle_direction),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val firstText = firstBus.metaText()
                val lastText = lastBus.metaText()
                if (firstText != null && lastText != null) {
                    MetaPill(text = stringResource(R.string.route_first_last, firstText, lastText))
                }
                if (!fare.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.route_fare, fare),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                OutlinedButton(onClick = onOpenSchedule) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.route_schedule), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun MetaPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// region Preview

/** 线路信息条:起终点竖排 + 换向钮 + 首末班/票价胶囊 + 发车时刻表入口。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RouteMetaBarPreview() {
    AllBusTheme(isDynamicColor = false) {
        RouteMetaBar(
            startName = "客运站",
            endName = "科技园区",
            firstBus = LocalTime.of(6, 0),
            lastBus = LocalTime.of(22, 30),
            fare = "¥2",
            onToggleDirection = {},
            onOpenSchedule = {},
        )
    }
}

// endregion
