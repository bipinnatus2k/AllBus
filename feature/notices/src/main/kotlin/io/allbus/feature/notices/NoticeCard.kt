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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import java.util.Locale
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val noticeDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val noticeEffectiveFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd HH:mm")
private val noticeHeaderDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd")
private val noticeTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

// 公告卡语义色（设计稿 166:1235）：运营公告暖底蓝字、待生效浅蓝底橙字、已读白底灰字。
private val NoticeOperationalCardLight = Color(0xFFF3EEE9)
private val NoticeOperationalCardDark = Color(0xFF2E2620)
private val NoticeUpcomingCardLight = Color(0xFFE5ECF7)
private val NoticeUpcomingCardDark = Color(0xFF1B2940)
private val NoticeOperationalLabelLight = Color(0xFF0A5FD0)
private val NoticeOperationalLabelDark = Color(0xFF6BB4FF)
private val NoticeUpcomingLabelLight = Color(0xFF9A5000)
private val NoticeUpcomingLabelDark = Color(0xFFFFB74D)

/**
 * 单条公告卡(设计稿 166:1235):
 * 顶部「未读 + 类型」纯彩色文字标签 + 右侧日期/时段;标题 + 摘要(body 截断 2 行)。
 * 未读卡按类型着色(运营公告暖底、待生效浅蓝底),已读白底、标题/正文降一档;
 * 既有严重度/原因/影响/作用域/图片/链接/TTS/时段字段仍按缺省隐藏规则保留。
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
    val flags = notice.displayFlags()
    val resolvedType = type ?: noticeType(notice, now)
    val scopeText = noticeScopeSummary(notice.scopes)
    val activeText = if (flags.hasActivePeriods) noticeActivePeriodText(notice.activePeriods) else null
    val headerDate = noticeHeaderDate(notice, resolvedType, now)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MochiTheme.shapes.large)
            .background(noticeCardContainer(resolvedType, isRead))
            .testTag("notice/card/${notice.id}")
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp).testTag("notice/${notice.id}"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoticeCardHeader(notice = notice, type = resolvedType, isRead = isRead, dateText = headerDate)
            Text(
                (if (notice.pinned) "📌 " else "") + notice.title,
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                color = if (isRead) MochiTheme.colorScheme.onSurfaceVariant else MochiTheme.colorScheme.onSurface,
            )
            if (notice.body.isNotBlank()) {
                Text(
                    notice.body,
                    style = MochiTheme.textStyles.bodySmall,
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

/** 卡片底色：未读按类型着色（运营公告暖底、待生效浅蓝底），已读及产品/系统通知走分组卡底色。 */
@Composable
private fun noticeCardContainer(type: NoticeType, isRead: Boolean): Color {
    if (isRead) return MochiDefaults.groupedContainer()
    val dark = MochiTheme.colorScheme.isDark
    return when (type) {
        NoticeType.OPERATIONAL -> if (dark) NoticeOperationalCardDark else NoticeOperationalCardLight
        NoticeType.UPCOMING -> if (dark) NoticeUpcomingCardDark else NoticeUpcomingCardLight
        NoticeType.PRODUCT_UPDATE, NoticeType.SYSTEM_NOTICE -> MochiDefaults.groupedContainer()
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
            NoticePlainLabel(
                text = stringResource(R.string.notice_unread_badge),
                color = noticeLabelColor(type, unread = true),
                modifier = Modifier.testTag("notice/unread/${notice.id}"),
            )
        }
        NoticeTypeLabel(
            type = type,
            modifier = Modifier.testTag("notice/type/${notice.id}"),
        )
        Spacer(Modifier.weight(1f))
        if (dateText != null) {
            Text(
                text = dateText,
                style = MochiTheme.textStyles.labelSmall,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("notice/date/${notice.id}"),
            )
        }
    }
}

/** 公告标签纯彩色文字(无胶囊底)。 */
@Composable
private fun NoticePlainLabel(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = color,
        maxLines = 1,
        modifier = modifier,
    )
}

/** 公告类型纯文字标签（列表卡与详情页共用；列表按类型语义色，详情可用 color 覆写）。 */
@Composable
internal fun NoticeTypeLabel(
    type: NoticeType,
    modifier: Modifier = Modifier,
    color: Color? = null,
    style: TextStyle = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
) {
    Text(
        text = stringResource(type.labelRes()),
        style = style,
        color = color ?: noticeLabelColor(type),
        maxLines = 1,
        modifier = modifier,
    )
}

internal fun NoticeType.labelRes(): Int = when (this) {
    NoticeType.OPERATIONAL -> R.string.notice_type_operational
    NoticeType.UPCOMING -> R.string.notice_type_upcoming
    NoticeType.PRODUCT_UPDATE -> R.string.notice_type_product_update
    NoticeType.SYSTEM_NOTICE -> R.string.notice_type_system_notice
}

/**
 * 公告标签语义色（浅/深双档）：运营公告蓝、待生效橙、产品更新/系统通知灰；
 * 未读字样随卡片类型：待生效橙，其余走运营蓝。
 */
@Composable
private fun noticeLabelColor(type: NoticeType, unread: Boolean = false): Color {
    val dark = MochiTheme.colorScheme.isDark
    val blue = if (dark) NoticeOperationalLabelDark else NoticeOperationalLabelLight
    val orange = if (dark) NoticeUpcomingLabelDark else NoticeUpcomingLabelLight
    return when {
        unread && type == NoticeType.UPCOMING -> orange
        unread -> blue
        type == NoticeType.OPERATIONAL -> blue
        type == NoticeType.UPCOMING -> orange
        else -> MochiTheme.colorScheme.onSurfaceVariant
    }
}

/**
 * 卡片右上日期（纯函数，可单测）：
 * 待生效取最近未来开始时刻「生效 MM/dd HH:mm」；运营公告有时段则显示日期区间
 * （跨日 MM/dd–MM/dd，多段用 joined 连接），否则回退发布日期 yyyy-MM-dd。
 */
internal fun noticeHeaderDateText(
    notice: Notice,
    type: NoticeType,
    now: Instant,
    zone: ZoneId,
    effectiveFormat: String,
    periodLabels: NoticePeriodLabels,
): String? {
    if (type == NoticeType.UPCOMING) {
        val futureStart = notice.activePeriods
            .mapNotNull { period -> period.start }
            .filter { start -> start.isAfter(now) }
            .minOrNull()
        if (futureStart != null) {
            return effectiveFormat.format(Locale.ROOT, futureStart.atZone(zone).format(noticeEffectiveFormatter))
        }
    }
    if (type == NoticeType.OPERATIONAL && notice.activePeriods.isNotEmpty()) {
        formatNoticeHeaderPeriods(notice.activePeriods, zone, periodLabels)?.let { return it }
    }
    val published = notice.publishedAt ?: return null
    return published.atZone(zone).format(noticeDateFormatter)
}

/** 运营公告卡右上时段日期区间（纯函数）：同日 MM/dd、跨日 MM/dd–MM/dd，单边/无边界走模板，多段 joined。 */
internal fun formatNoticeHeaderPeriods(
    periods: List<TimeRange>,
    zone: ZoneId,
    labels: NoticePeriodLabels,
): String? {
    val parts = periods.mapNotNull { period ->
        val start = period.start?.atZone(zone)?.toLocalDate()
        val end = period.end?.atZone(zone)?.toLocalDate()
        when {
            start != null && end != null && start == end -> start.format(noticeHeaderDateFormatter)
            start != null && end != null ->
                "${start.format(noticeHeaderDateFormatter)}${labels.rangeSeparator}${end.format(noticeHeaderDateFormatter)}"
            start != null -> labels.fromFormat.format(Locale.ROOT, start.format(noticeHeaderDateFormatter))
            end != null -> labels.untilFormat.format(Locale.ROOT, end.format(noticeHeaderDateFormatter))
            else -> null
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(labels.joined)
}

@Composable
private fun noticeHeaderDate(notice: Notice, type: NoticeType, now: Instant): String? =
    noticeHeaderDateText(
        notice = notice,
        type = type,
        now = now,
        zone = ZoneId.systemDefault(),
        effectiveFormat = stringResource(R.string.notices_effective_at),
        periodLabels = NoticePeriodLabels(
            rangeSeparator = stringResource(R.string.notice_detail_period_range_separator),
            fromFormat = stringResource(R.string.notice_active_from),
            untilFormat = stringResource(R.string.notice_active_until),
            ongoing = stringResource(R.string.notice_active_ongoing),
            joined = stringResource(R.string.notice_active_joined),
        ),
    )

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
