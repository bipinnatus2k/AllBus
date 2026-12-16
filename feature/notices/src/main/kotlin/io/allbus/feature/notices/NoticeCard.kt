package io.allbus.feature.notices

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.allbus.core.designsystem.semantic.NoticeSeverityBadge
import io.allbus.core.designsystem.semantic.noticeCauseLabel
import io.allbus.core.designsystem.semantic.noticeEffectLabel
import io.allbus.core.designsystem.semantic.noticeScopeSummary
import io.allbus.core.designsystem.theme.AllBusTheme
import io.allbus.core.model.DirectionId
import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import io.allbus.core.model.NoticeSeverity
import io.allbus.core.model.RouteId
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiTheme

private val noticeDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val noticeEffectiveFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd HH:mm")
private val noticeTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 单条公告卡(设计稿「公告」卡片):
 * 顶部「未读角标 + 类型标签 + 右侧日期/生效时刻」,标题 + 摘要(body 截断 2 行);
 * 已读卡片去掉未读角标、标题/正文颜色降一档。
 * 既有严重度/原因/影响/作用域/图片/链接/TTS/时段字段仍按缺省隐藏规则保留(code-only 功能不删除)。
 */
@Composable
fun NoticeCard(
    notice: Notice,
    modifier: Modifier = Modifier,
    isRead: Boolean = false,
    type: NoticeType? = null,
    now: Instant = Instant.now(),
    onOpenUrl: ((String) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = onOpenUrl ?: { url -> runCatching { uriHandler.openUri(url) } }
    val flags = remember(notice) { notice.displayFlags() }
    val computedType = remember(notice, now) { noticeType(notice, now) }
    val resolvedType = type ?: computedType
    val scopeText = noticeScopeSummary(notice.scopes)
    val activeText = if (flags.hasActivePeriods) noticeActivePeriodText(notice.activePeriods) else null
    val headerDate = noticeHeaderDate(notice, resolvedType, now)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("notice/card/${notice.id}")
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        MochiGlassSurface(
            material = MochiTheme.materials.bar,
            backdrop = LocalMochiBackdrop.current,
            cornerRadius = 28.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("notice/${notice.id}"),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NoticeCardHeader(notice = notice, type = resolvedType, isRead = isRead, dateText = headerDate)
                Text(
                    (if (notice.pinned) "📌 " else "") + notice.title,
                    style = MochiTheme.textStyles.titleMedium,
                    color = if (isRead) MochiTheme.colorScheme.onSurfaceVariant else MochiTheme.colorScheme.onSurface,
                )
                if (notice.body.isNotBlank()) {
                    Text(
                        notice.body,
                        style = MochiTheme.textStyles.bodyMedium,
                        color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isRead) 0.72f else 1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NoticeClassBadges(notice, flags)
                if (flags.hasScope && scopeText != null) {
                    Text(
                        text = scopeText,
                        style = MochiTheme.textStyles.labelMedium,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("notice/scope/${notice.id}"),
                    )
                }
                NoticeMediaRows(notice, flags, openUrl)
                NoticeTtsSection(notice, flags)
                if (activeText != null) {
                    Text(
                        text = activeText,
                        style = MochiTheme.textStyles.labelSmall,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("notice/period/${notice.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeCardHeader(
    notice: Notice,
    type: NoticeType,
    isRead: Boolean,
    dateText: String?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!isRead) {
            NoticeTagChip(
                text = stringResource(R.string.notice_unread_badge),
                container = MochiTheme.colorScheme.primary,
                content = MochiTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("notice/unread/${notice.id}"),
            )
        }
        NoticeTypeChip(
            type = type,
            modifier = Modifier.testTag("notice/type/${notice.id}"),
        )
        Spacer(Modifier.weight(1f))
        if (dateText != null) {
            Text(
                text = dateText,
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("notice/date/${notice.id}"),
            )
        }
    }
}

/** 公告类型标签（列表卡与详情页共用同一套文案与配色）。 */
@Composable
internal fun NoticeTypeChip(
    type: NoticeType,
    modifier: Modifier = Modifier,
) {
    NoticeTagChip(
        text = stringResource(type.labelRes()),
        container = type.labelContainer(),
        content = type.labelContent(),
        modifier = modifier,
    )
}

internal fun NoticeType.labelRes(): Int = when (this) {
    NoticeType.OPERATIONAL -> R.string.notice_type_operational
    NoticeType.UPCOMING -> R.string.notice_type_upcoming
    NoticeType.PRODUCT_UPDATE -> R.string.notice_type_product_update
    NoticeType.SYSTEM_NOTICE -> R.string.notice_type_system_notice
}

@Composable
private fun NoticeType.labelContainer(): Color = when (this) {
    NoticeType.OPERATIONAL -> MochiTheme.colorScheme.primary.copy(alpha = 0.14f)
    NoticeType.UPCOMING -> MochiTheme.colorScheme.tertiary.copy(alpha = 0.16f)
    NoticeType.PRODUCT_UPDATE -> MochiTheme.colorScheme.primary.copy(alpha = 0.14f)
    NoticeType.SYSTEM_NOTICE -> MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)
}

@Composable
private fun NoticeType.labelContent(): Color = when (this) {
    NoticeType.OPERATIONAL -> MochiTheme.colorScheme.primary
    NoticeType.UPCOMING -> MochiTheme.colorScheme.onTertiaryContainer
    NoticeType.PRODUCT_UPDATE -> MochiTheme.colorScheme.primary
    NoticeType.SYSTEM_NOTICE -> MochiTheme.colorScheme.onSurfaceVariant
}

/**
 * 卡片右上日期:待生效显示「生效 MM/dd HH:mm」(最近未来开始时刻);
 * 其余类型显示 publishedAt `yyyy-MM-dd`;缺失 publishedAt 不占位。
 */
@Composable
private fun noticeHeaderDate(notice: Notice, type: NoticeType, now: Instant): String? {
    val zone = ZoneId.systemDefault()
    if (type == NoticeType.UPCOMING) {
        val futureStart = notice.activePeriods
            .mapNotNull { period -> period.start }
            .filter { start -> start.isAfter(now) }
            .minOrNull()
        if (futureStart != null) {
            return stringResource(
                R.string.notices_effective_at,
                futureStart.atZone(zone).format(noticeEffectiveFormatter),
            )
        }
    }
    val published = notice.publishedAt ?: return null
    return published.atZone(zone).format(noticeDateFormatter)
}

/** severity/cause/effect 徽标行;三者全缺省时整行不渲染。 */
@Composable
private fun NoticeClassBadges(notice: Notice, flags: NoticeDisplayFlags) {
    if (!flags.hasSeverity && !flags.hasCause && !flags.hasEffect) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NoticeSeverityBadge(notice.severity)
        if (flags.hasCause) {
            noticeCauseLabel(notice.cause)?.let { NoticeTagChip(it) }
        }
        if (flags.hasEffect) {
            noticeEffectLabel(notice.effect)?.let { effectLabel ->
                NoticeTagChip(
                    text = effectLabel,
                    container = MochiTheme.colorScheme.primary.copy(alpha = 0.12f),
                    content = MochiTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** 图片/链接:无图片加载依赖,图片降级为替代文本或 URL 的可点击行。 */
@Composable
private fun NoticeMediaRows(
    notice: Notice,
    flags: NoticeDisplayFlags,
    openUrl: (String) -> Unit,
) {
    if (!flags.hasImage && !flags.hasLink) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (flags.hasImage) {
            val imageUrl = notice.imageUrl
            if (imageUrl != null) {
                NoticeEmbeddedRow(
                    icon = "image",
                    text = notice.imageAlt ?: imageUrl,
                    contentDescription = stringResource(R.string.notice_cd_image),
                    onClick = { openUrl(imageUrl) },
                    modifier = Modifier.testTag("notice/image/${notice.id}"),
                )
            }
        }
        if (flags.hasLink) {
            val url = notice.url
            if (url != null) {
                NoticeEmbeddedRow(
                    icon = "link",
                    text = url,
                    contentDescription = stringResource(R.string.notice_cd_link),
                    tint = MochiTheme.colorScheme.primary,
                    onClick = { openUrl(url) },
                    modifier = Modifier.testTag("notice/link/${notice.id}"),
                )
            }
        }
    }
}

/** TTS 文案:标题作标签,正文默认 3 行,长文可展开/收起。 */
@Composable
private fun NoticeTtsSection(notice: Notice, flags: NoticeDisplayFlags) {
    if (!flags.hasTts) return
    var ttsExpanded by rememberSaveable(notice.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier.testTag("notice/tts/${notice.id}"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val ttsTitle = notice.ttsTitle?.takeIf { it.isNotBlank() }
        Text(
            text = stringResource(R.string.notice_tts_label) + (ttsTitle?.let { " · $it" } ?: ""),
            style = MochiTheme.textStyles.labelMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        val ttsBody = notice.ttsBody?.takeIf { it.isNotBlank() }
        if (ttsBody != null) {
            Text(
                text = ttsBody,
                style = MochiTheme.textStyles.bodySmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = if (ttsExpanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (ttsBody.length > 40) {
                MochiChip(
                    label = stringResource(
                        if (ttsExpanded) R.string.notice_tts_collapse else R.string.notice_tts_expand,
                    ),
                    selected = false,
                    onClick = { ttsExpanded = !ttsExpanded },
                    modifier = Modifier.testTag("notice/tts-toggle/${notice.id}"),
                )
            }
        }
    }
}

@Composable
private fun NoticeEmbeddedRow(
    icon: String,
    text: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MochiTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MochiIonicon(
            name = icon,
            contentDescription = contentDescription,
            tint = tint,
            size = 16.dp,
        )
        Text(
            text = text,
            style = MochiTheme.textStyles.bodySmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NoticeTagChip(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f),
    content: Color = MochiTheme.colorScheme.onSurfaceVariant,
) {
    MochiListStatusChip(text = text, modifier = modifier, containerColor = container, contentColor = content)
}

/** 生效时段:多段用「；」分隔;缺 start/end 时用「持续生效」占位。 */
@Composable
private fun noticeActivePeriodText(periods: List<TimeRange>): String {
    val zone = ZoneId.systemDefault()
    val parts = ArrayList<String>(periods.size)
    for (period in periods) {
        val start = period.start?.atZone(zone)?.format(noticeTimeFormatter)
        val end = period.end?.atZone(zone)?.format(noticeTimeFormatter)
        parts += when {
            start != null && end != null -> stringResource(R.string.notice_active_range, start, end)
            start != null -> stringResource(R.string.notice_active_from, start)
            end != null -> stringResource(R.string.notice_active_until, end)
            else -> stringResource(R.string.notice_active_ongoing)
        }
    }
    return parts.joinToString(stringResource(R.string.notice_active_joined))
}

// region Preview

/** 富公告卡(严重度/原因/影响/作用域/图片/链接/TTS/多时段)。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticeCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background).padding(vertical = 8.dp)) {
            NoticeCard(notice = previewRichNotice(), now = PreviewNow, onOpenUrl = {})
        }
    }
}

/** 旧全局公告:无 scope/分类/富内容,应与改造前视觉一致。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun GlobalNoticeCardPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.background(MochiTheme.colorScheme.background).padding(vertical = 8.dp)) {
            NoticeCard(
                notice = Notice(
                    id = "old",
                    title = "扫码乘车全面上线",
                    body = "全市公交线路已支持扫码乘车。",
                    publishedAt = Instant.parse("2026-11-01T02:00:00Z"),
                ),
                now = PreviewNow,
                onOpenUrl = {},
            )
        }
    }
}

private fun previewRichNotice(): Notice = Notice(
    id = "n-1",
    title = "1路 中山路施工绕行",
    body = "自 11 月 20 日起，1路临时改经人民大道，恢复时间另行公告。",
    publishedAt = Instant.parse("2026-11-10T01:00:00Z"),
    pinned = true,
    severity = NoticeSeverity.SEVERE,
    cause = NoticeCause.CONSTRUCTION,
    effect = NoticeEffect.DETOUR,
    url = "https://example.org/notice/1",
    imageUrl = "https://example.org/map.png",
    imageAlt = "绕行示意图",
    ttsTitle = "1路绕行通知",
    ttsBody = "因中山路道路施工，1路自 11 月 20 日起临时改经人民大道，请乘客留意站牌变化。",
    scopes = listOf(
        NoticeScope(
            routeIds = setOf(RouteId("1")),
            stopIds = setOf(StopId("人民广场")),
            directionIds = setOf(DirectionId("0")),
        ),
    ),
    activePeriods = listOf(
        TimeRange(
            start = Instant.parse("2026-11-20T00:00:00Z"),
            end = Instant.parse("2026-12-31T16:00:00Z"),
        ),
    ),
)

// endregion
