package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.StopId
import io.allbus.core.model.StopLocationType
import io.allbus.core.model.StopSummary
import io.allbus.core.model.WheelchairAccessibility
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

/**
 * 站点元信息徽标规格(GTFS stop_code/platform_code/wheelchair_boarding)。
 * 纯函数产出:无值 → 空列表,UI 不渲染任何占位(「没有数据就什么都不显示」)。
 */
sealed interface StopBadgeSpec {
    data class Platform(val code: String) : StopBadgeSpec

    data class StopCode(val code: String) : StopBadgeSpec

    data class Wheelchair(val accessible: Boolean) : StopBadgeSpec
}

fun stopBadgeSpecs(summary: StopSummary): List<StopBadgeSpec> =
    stopBadgeSpecs(summary.platformCode, summary.stopCode, summary.wheelchairBoarding)

/** 空白文本归一为「无徽标」;UNKNOWN 无障碍不冒充可用/不可用。 */
fun stopBadgeSpecs(
    platformCode: String?,
    stopCode: String?,
    wheelchair: WheelchairAccessibility = WheelchairAccessibility.UNKNOWN,
): List<StopBadgeSpec> = buildList {
    platformCode?.takeIf { it.isNotBlank() }?.let { add(StopBadgeSpec.Platform(it)) }
    stopCode?.takeIf { it.isNotBlank() }?.let { add(StopBadgeSpec.StopCode(it)) }
    when (wheelchair) {
        WheelchairAccessibility.ACCESSIBLE -> add(StopBadgeSpec.Wheelchair(accessible = true))
        WheelchairAccessibility.NOT_ACCESSIBLE -> add(StopBadgeSpec.Wheelchair(accessible = false))
        WheelchairAccessibility.UNKNOWN -> Unit
    }
}

/** 站点徽标行:站台码 / 站牌号 / 无障碍;空列表不占位。 */
@Composable
fun StopBadges(summary: StopSummary, modifier: Modifier = Modifier) {
    StopBadges(specs = stopBadgeSpecs(summary), modifier = modifier)
}

@Composable
fun StopBadges(specs: List<StopBadgeSpec>, modifier: Modifier = Modifier) {
    if (specs.isEmpty()) return
    Row(
        modifier = modifier.testTag("stop/badges"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        specs.forEach { spec -> StopBadge(spec) }
    }
}

@Composable
private fun StopBadge(spec: StopBadgeSpec) {
    val scheme = MochiTheme.colorScheme
    val (text, container, content, tag) = when (spec) {
        is StopBadgeSpec.Platform -> Quad(
            stringResource(R.string.stop_badge_platform, spec.code),
            scheme.secondaryContainer,
            scheme.onSecondaryContainer,
            "stop/badge/platform",
        )

        is StopBadgeSpec.StopCode -> Quad(
            stringResource(R.string.stop_badge_code, spec.code),
            scheme.surfaceVariant,
            scheme.onSurfaceVariant,
            "stop/badge/code",
        )

        is StopBadgeSpec.Wheelchair -> if (spec.accessible) {
            Quad(
                stringResource(R.string.stop_badge_accessible),
                scheme.tertiaryContainer,
                scheme.onTertiaryContainer,
                "stop/badge/wheelchair-accessible",
            )
        } else {
            Quad(
                stringResource(R.string.stop_badge_not_accessible),
                scheme.errorContainer,
                scheme.onErrorContainer,
                "stop/badge/wheelchair-not-accessible",
            )
        }
    }
    Box(
        modifier = Modifier
            .background(container, MochiCapsule)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag(tag),
    ) {
        Text(text, style = MochiTheme.textStyles.labelSmall, color = content, maxLines = 1)
    }
}

private data class Quad(
    val text: String,
    val container: androidx.compose.ui.graphics.Color,
    val content: androidx.compose.ui.graphics.Color,
    val tag: String,
)

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StopBadgesPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background).padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StopBadges(
                    summary = StopSummary(
                        id = StopId("preview"),
                        name = "人民广场",
                        locationType = StopLocationType.STOP,
                        platformCode = "A",
                        stopCode = "1001",
                        wheelchairBoarding = WheelchairAccessibility.ACCESSIBLE,
                    ),
                )
                StopBadges(
                    summary = StopSummary(
                        id = StopId("preview-2"),
                        name = "市政府",
                        platformCode = "B",
                        wheelchairBoarding = WheelchairAccessibility.NOT_ACCESSIBLE,
                    ),
                )
            }
        }
    }
}

// endregion
