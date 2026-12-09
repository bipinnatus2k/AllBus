package io.allbus.core.designsystem.semantic

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.R
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import java.time.Instant
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiTheme

// ── 文案映射(公告屏与场景横幅共用) ──────────────────────────────────────────

@Composable
fun noticeSeverityLabel(severity: NoticeSeverity): String? = when (severity) {
    NoticeSeverity.INFO -> stringResource(R.string.notice_severity_info)
    NoticeSeverity.WARNING -> stringResource(R.string.notice_severity_warning)
    NoticeSeverity.SEVERE -> stringResource(R.string.notice_severity_severe)
    NoticeSeverity.UNKNOWN -> null
}

@Composable
fun noticeCauseLabel(cause: NoticeCause): String? = when (cause) {
    NoticeCause.OTHER -> stringResource(R.string.notice_cause_other)
    NoticeCause.TECHNICAL_PROBLEM -> stringResource(R.string.notice_cause_technical_problem)
    NoticeCause.STRIKE -> stringResource(R.string.notice_cause_strike)
    NoticeCause.DEMONSTRATION -> stringResource(R.string.notice_cause_demonstration)
    NoticeCause.ACCIDENT -> stringResource(R.string.notice_cause_accident)
    NoticeCause.HOLIDAY -> stringResource(R.string.notice_cause_holiday)
    NoticeCause.WEATHER -> stringResource(R.string.notice_cause_weather)
    NoticeCause.MAINTENANCE -> stringResource(R.string.notice_cause_maintenance)
    NoticeCause.CONSTRUCTION -> stringResource(R.string.notice_cause_construction)
    NoticeCause.POLICE_ACTIVITY -> stringResource(R.string.notice_cause_police_activity)
    NoticeCause.MEDICAL_EMERGENCY -> stringResource(R.string.notice_cause_medical_emergency)
    NoticeCause.UNKNOWN -> null
}

@Composable
fun noticeEffectLabel(effect: NoticeEffect): String? = when (effect) {
    NoticeEffect.NO_SERVICE -> stringResource(R.string.notice_effect_no_service)
    NoticeEffect.REDUCED_SERVICE -> stringResource(R.string.notice_effect_reduced_service)
    NoticeEffect.SIGNIFICANT_DELAYS -> stringResource(R.string.notice_effect_significant_delays)
    NoticeEffect.DETOUR -> stringResource(R.string.notice_effect_detour)
    NoticeEffect.ADDITIONAL_SERVICE -> stringResource(R.string.notice_effect_additional_service)
    NoticeEffect.MODIFIED_SERVICE -> stringResource(R.string.notice_effect_modified_service)
    NoticeEffect.OTHER -> stringResource(R.string.notice_effect_other)
    NoticeEffect.STOP_MOVED -> stringResource(R.string.notice_effect_stop_moved)
    NoticeEffect.NO_EFFECT -> stringResource(R.string.notice_effect_no_effect)
    NoticeEffect.ACCESSIBILITY_ISSUE -> stringResource(R.string.notice_effect_accessibility_issue)
    NoticeEffect.UNKNOWN -> null
}

/**
 * 作用域摘要:实体间 OR 用「或」分隔、维度内多值用资源分隔符
 * (例:线路 1 · 站点 人民广场;[route 1] 或 [stop 2] → 两实体并列)。
 */
@Composable
fun noticeScopeSummary(scopes: List<NoticeScope>): String? {
    val entityTexts = scopes.map { scopeEntitySummary(it) }.filterNotNull()
    if (entityTexts.isEmpty()) return null
    return entityTexts.joinToString(stringResource(R.string.notice_scope_or))
}

/** 单实体摘要;空 scope(不限定)→ null。 */
@Composable
private fun scopeEntitySummary(scope: NoticeScope): String? {
    if (scope.isEmpty) return null
    val sep = stringResource(R.string.notice_scope_values_sep)
    val parts = ArrayList<String>(6)
    if (scope.routeIds.isNotEmpty()) {
        parts += stringResource(
            R.string.notice_scope_route,
            scope.routeIds.joinToString(sep) { it.raw },
        )
    }
    if (scope.stopIds.isNotEmpty()) {
        parts += stringResource(
            R.string.notice_scope_stop,
            scope.stopIds.joinToString(sep) { it.raw },
        )
    }
    if (scope.directionIds.isNotEmpty()) {
        parts += stringResource(
            R.string.notice_scope_direction,
            scope.directionIds.joinToString(sep) { it.raw },
        )
    }
    if (scope.routeTypes.isNotEmpty()) {
        parts += stringResource(
            R.string.notice_scope_route_type,
            scope.routeTypes.joinToString(sep),
        )
    }
    if (scope.agencyIds.isNotEmpty()) {
        parts += stringResource(R.string.notice_scope_agency, scope.agencyIds.joinToString(sep))
    }
    if (scope.tripIds.isNotEmpty()) {
        parts += stringResource(R.string.notice_scope_trip, scope.tripIds.joinToString(sep))
    }
    return parts.joinToString(stringResource(R.string.notice_scope_dims_sep)).takeIf { it.isNotEmpty() }
}

@Composable
private fun severityIconName(severity: NoticeSeverity): String = when (severity) {
    NoticeSeverity.SEVERE -> "warning"
    NoticeSeverity.WARNING -> "alert-circle"
    NoticeSeverity.INFO, NoticeSeverity.UNKNOWN -> "information-circle"
}

/** 严重度徽标(UNKNOWN 不渲染,旧全局公告保持原样)。 */
@Composable
fun NoticeSeverityBadge(
    severity: NoticeSeverity,
    modifier: Modifier = Modifier,
) {
    val label = noticeSeverityLabel(severity) ?: return
    val color = when (severity) {
        NoticeSeverity.SEVERE -> MochiTheme.colorScheme.error
        NoticeSeverity.WARNING -> MochiTheme.colorScheme.onTertiaryContainer
        NoticeSeverity.INFO -> MochiTheme.colorScheme.primary
        NoticeSeverity.UNKNOWN -> MochiTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier.testTag("notice/severity"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MochiIonicon(
            name = severityIconName(severity),
            contentDescription = null,
            tint = color,
            size = 16.dp,
        )
        Text(
            text = label,
            style = MochiTheme.textStyles.labelMedium,
            color = color,
        )
    }
}

/**
 * 场景化运营提醒横幅(线路详情/站点详情):只渲染命中作用域的公告,空列表整块隐藏。
 * 卡片点击可打开公告 URL;无 URL 时保持只读。
 */
@Composable
fun ScopedNoticeBanner(
    notices: List<Notice>,
    modifier: Modifier = Modifier,
) {
    if (notices.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("notice/banner"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MochiIonicon(
                name = "megaphone",
                contentDescription = null,
                tint = MochiTheme.colorScheme.primary,
                size = 16.dp,
            )
            Text(
                text = stringResource(R.string.notice_banner_title),
                style = MochiTheme.textStyles.titleSmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
        }
        notices.forEach { notice ->
            ScopedNoticeCard(
                notice = notice,
                onOpenUrl = notice.url?.let { url -> { runCatching { uriHandler.openUri(url) } } },
            )
        }
    }
}

@Composable
private fun ScopedNoticeCard(
    notice: Notice,
    onOpenUrl: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scopeText = noticeScopeSummary(notice.scopes)
    var cardModifier = modifier
        .fillMaxWidth()
        .testTag("notice/banner/${notice.id}")
    if (onOpenUrl != null) {
        cardModifier = cardModifier.clickable(onClick = onOpenUrl)
    }
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 20.dp,
        modifier = cardModifier,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NoticeSeverityBadge(notice.severity)
                if (scopeText != null) {
                    Text(
                        text = scopeText,
                        style = MochiTheme.textStyles.labelSmall,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(notice.title, style = MochiTheme.textStyles.titleSmall)
            if (notice.body.isNotBlank()) {
                Text(
                    text = notice.body,
                    style = MochiTheme.textStyles.bodySmall,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                )
            }
            val effect = noticeEffectLabel(notice.effect)
            val cause = noticeCauseLabel(notice.cause)
            if (cause != null || effect != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    cause?.let { NoticeTagChip(it) }
                    effect?.let { effectLabel ->
                        NoticeTagChip(
                            text = effectLabel,
                            container = MochiTheme.colorScheme.primary.copy(alpha = 0.12f),
                            content = MochiTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeTagChip(
    text: String,
    container: androidx.compose.ui.graphics.Color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f),
    content: androidx.compose.ui.graphics.Color = MochiTheme.colorScheme.onSurfaceVariant,
) {
    MochiListStatusChip(text = text, containerColor = container, contentColor = content)
}

// region Preview

@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ScopedNoticeBannerPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background).padding(16.dp)) {
            ScopedNoticeBanner(
                notices = listOf(
                    previewScopedNotice("n-1", "1路 中山路施工绕行", "自 11 月 20 日起临时改经人民大道。", NoticeSeverity.SEVERE),
                    previewScopedNotice("n-2", "人民广场站 临时迁移", "站台向东迁移 50 米。", NoticeSeverity.WARNING),
                ),
            )
        }
    }
}

private fun previewScopedNotice(
    id: String,
    title: String,
    body: String,
    severity: NoticeSeverity,
): Notice = Notice(
    id = id,
    title = title,
    body = body,
    publishedAt = Instant.parse("2026-11-10T01:00:00Z"),
    severity = severity,
    cause = NoticeCause.CONSTRUCTION,
    effect = NoticeEffect.DETOUR,
    scopes = listOf(
        NoticeScope(
            routeIds = setOf(RouteId("1")),
            stopIds = setOf(StopId("人民广场")),
            directionIds = setOf(DirectionId("0")),
        ),
    ),
)

// endregion
