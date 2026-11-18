package io.allbus.core.designsystem.semantic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R
import io.allbus.core.model.Eta
import io.allbus.core.model.Occupancy
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 到站角标的语义规格(纯函数产出,Composable 渲染时资源化文案)。 */
sealed interface ArrivalBadgeSpec {
    data class Minutes(val minutes: Int) : ArrivalBadgeSpec
    data object AtStop : ArrivalBadgeSpec
    data class Scheduled(val time: LocalTime) : ArrivalBadgeSpec
    data class Text(val raw: String) : ArrivalBadgeSpec
    data class StopsAway(val stops: Int) : ArrivalBadgeSpec
    data object Dash : ArrivalBadgeSpec
}

/** eta(+可选站数差) → 角标规格。纯函数,JVM 测试覆盖全分支。 */
fun arrivalBadgeSpec(eta: Eta, stopsAway: Int?): ArrivalBadgeSpec = when (eta) {
    is Eta.In -> if (eta.minutes > 0) ArrivalBadgeSpec.Minutes(eta.minutes) else ArrivalBadgeSpec.AtStop
    Eta.AtStop -> ArrivalBadgeSpec.AtStop
    is Eta.Scheduled -> ArrivalBadgeSpec.Scheduled(LocalTime.ofInstant(eta.time, ZoneId.systemDefault()))
    is Eta.Text -> if (eta.raw.isNotBlank()) ArrivalBadgeSpec.Text(eta.raw) else ArrivalBadgeSpec.Dash
    Eta.Unknown ->
        if (stopsAway != null && stopsAway > 0) {
            ArrivalBadgeSpec.StopsAway(stopsAway)
        } else if (stopsAway == 0) {
            ArrivalBadgeSpec.AtStop
        } else {
            ArrivalBadgeSpec.Dash
        }
}

fun Occupancy.res(): Int = when (this) {
    Occupancy.EMPTY -> R.string.occupancy_empty
    Occupancy.FEW -> R.string.occupancy_few
    Occupancy.MANY -> R.string.occupancy_many
    Occupancy.FULL -> R.string.occupancy_full
}

private val scheduledFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 到站角标:按 [arrivalBadgeSpec] 语义渲染。
 * In → 倒计时(琥珀容器);AtStop → 「即将进站」高亮;Scheduled → 时刻;
 * Text → 厂商文案原样;Unknown → 「N 站外」/「—」。
 */
@Composable
fun ArrivalBadge(
    eta: Eta,
    modifier: Modifier = Modifier,
    stopsAway: Int? = null,
) {
    val spec = arrivalBadgeSpec(eta, stopsAway)
    val scheme = MaterialTheme.colorScheme
    val highlight: Boolean = spec is ArrivalBadgeSpec.Minutes || spec is ArrivalBadgeSpec.AtStop
    val bg: Color = if (highlight) scheme.secondaryContainer else scheme.surfaceVariant
    val fg: Color = if (highlight) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val text = when (spec) {
        is ArrivalBadgeSpec.Minutes -> stringResource(R.string.arrival_badge_minutes, spec.minutes)
        ArrivalBadgeSpec.AtStop -> stringResource(R.string.arrival_badge_at_stop)
        is ArrivalBadgeSpec.Scheduled -> spec.time.format(scheduledFormatter)
        is ArrivalBadgeSpec.Text -> spec.raw
        is ArrivalBadgeSpec.StopsAway -> pluralStringResource(R.plurals.arrival_badge_stops_away, spec.stops, spec.stops)
        ArrivalBadgeSpec.Dash -> stringResource(R.string.arrival_badge_no_info)
    }
    val cd = stringResource(R.string.cd_arrival_badge)
    Text(
        text = text,
        modifier = modifier
            .background(bg, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("arrival/badge")
            .semantics { contentDescription = "$cd $text" },
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = fg,
    )
}
