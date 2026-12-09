package io.allbus.feature.routedetail

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.ReplacementStop
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.StopOnRoute
import io.allbus.core.model.TripModification
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.theme.MochiTheme

/**
 * 临时改道横幅的展示原料:**无改道 → null(整块不渲染)**;有改道时汇总标题/说明/
 * 替换站名与取消站 id。Compose 侧只做资源文案,便于 JVM 直测显隐。
 */
internal data class DetourBannerSpec(
    val title: String?,
    val description: String?,
    val replacementStopNames: List<String>,
    val replacedStopIds: List<StopId>,
)

internal fun detourBannerSpec(modifications: List<TripModification>): DetourBannerSpec? {
    if (modifications.isEmpty()) return null
    val names = LinkedHashSet<String>()
    val replaced = LinkedHashSet<StopId>()
    for (m in modifications) {
        replaced.addAll(m.replacedStopIds)
        for (r in m.replacementStops) r.stop.name.takeIf { it.isNotBlank() }?.let(names::add)
    }
    return DetourBannerSpec(
        title = modifications.firstNotNullOfOrNull { it.title?.takeIf { text -> text.isNotBlank() } },
        description = modifications.firstNotNullOfOrNull { it.description?.takeIf { text -> text.isNotBlank() } },
        replacementStopNames = names.toList(),
        replacedStopIds = replaced.toList(),
    )
}

/**
 * 线路详情的紧凑改道提示(GTFS-RT TripModifications):标题 + 说明 + 替换站名。
 * 数据为空时 [detourBannerSpec] 返回 null,调用方仍保留显式门控,不产生任何布局节点。
 */
@Composable
internal fun DetourBanner(modifications: List<TripModification>, modifier: Modifier = Modifier) {
    val spec = detourBannerSpec(modifications) ?: return
    val scheme = MochiTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.secondaryContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("route/detour-banner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MochiIonicon(
            name = "warning",
            contentDescription = null,
            tint = scheme.onSecondaryContainer,
            size = 18.dp,
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                text = spec.title ?: stringResource(R.string.route_modification_title),
                style = MochiTheme.textStyles.labelMedium,
                color = scheme.onSecondaryContainer,
            )
            spec.description?.let {
                Text(
                    text = it,
                    style = MochiTheme.textStyles.bodySmall,
                    color = scheme.onSecondaryContainer,
                )
            }
            if (spec.replacementStopNames.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.route_modification_replacement,
                        spec.replacementStopNames
                            .joinToString(stringResource(R.string.route_modification_replacement_sep)),
                    ),
                    style = MochiTheme.textStyles.bodySmall,
                    color = scheme.onSecondaryContainer,
                )
            }
        }
    }
}

// region Preview

/** 临时改道横幅:有数据才出现(浅/深两态)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DetourBannerPreview() {
    AllBusTheme(isDynamicColor = false) {
        DetourBanner(
            modifications = listOf(
                TripModification(
                    id = "m1",
                    routeId = RouteId("r1"),
                    title = "1路临时改道",
                    description = "因道路施工,双向绕行",
                    replacedStopIds = listOf(StopId("s1")),
                    replacementStops = listOf(
                        ReplacementStop(StopOnRoute(StopId("s4"), "南门", 0), travelTimeToStopSeconds = 120),
                        ReplacementStop(StopOnRoute(StopId("s5"), "东广场", 1), travelTimeToStopSeconds = 180),
                    ),
                ),
            ),
            modifier = Modifier.padding(12.dp),
        )
    }
}

// endregion
