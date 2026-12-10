package io.allbus.feature.notices

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.NoticeSeverityBadge
import io.allbus.core.designsystem.semantic.errorText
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
import io.allbus.core.model.TransitError
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.theme.MochiTheme

private val noticeTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 公告屏:Paging3 列表 + 严重度筛选;公告卡 M3 Card → MochiGlassSurface 玻璃卡
 * (docs/liquid-glass-migration.md §四#12、§3.3)。
 * 新增分类/作用域/富内容区块只在字段存在时渲染:旧全局公告的标题/正文/置顶样式不变。
 */
@Composable
fun NoticesScreen(
    viewModel: NoticesViewModel,
    modifier: Modifier = Modifier,
) {
    val items = viewModel.notices.collectAsLazyPagingItems()
    val filter by viewModel.severityFilter.collectAsStateWithLifecycle()
    val severityAvailable by viewModel.showSeverityFilter.collectAsStateWithLifecycle()
    val refreshState = items.loadState.refresh
    val refreshError = (refreshState as? LoadState.Error)?.error
    val transitError = (refreshError as? NoticeLoadException)?.error
    val unsupported = transitError is TransitError.Unsupported
    AppScaffold(modifier = modifier, title = stringResource(R.string.notices_title)) {
        Column(Modifier.fillMaxSize()) {
            // 降级:数据源未提供严重度分类(全 UNKNOWN)或根本不支持公告时,筛选 chips 整排隐藏
            if (severityAvailable && !unsupported) {
                NoticeFilterBar(
                    selected = filter,
                    onSelect = viewModel::setSeverityFilter,
                )
            }
            when {
                unsupported -> Text(
                    stringResource(R.string.notices_unsupported),
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp).testTag("notice/unsupported"),
                )

                refreshError != null -> Text(
                    errorText(transitError ?: TransitError.Network()),
                    color = MochiTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )

                refreshState is LoadState.Loading -> Text(
                    stringResource(R.string.notices_loading),
                    modifier = Modifier.padding(16.dp),
                )

                else -> Unit
            }
            if (items.itemCount == 0 && refreshState is LoadState.NotLoading && !unsupported) {
                Text(
                    stringResource(R.string.notices_empty),
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp).testTag("notice/empty"),
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    count = items.itemCount,
                    key = items.itemKey { it.id },
                    contentType = items.itemContentType { "notice" },
                ) { index ->
                    val notice = items[index] ?: return@items
                    NoticeCard(notice = notice)
                }
            }
        }
    }
}

/** 严重度筛选:全部/严重/警告/提示;切换即本地过滤(游标分页契约不变)。 */
@Composable
private fun NoticeFilterBar(
    selected: NoticeSeverityFilter,
    onSelect: (NoticeSeverityFilter) -> Unit,
) {
    MochiChipGroup(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notice/filters"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
    ) {
        NoticeSeverityFilter.entries.forEach { filter ->
            MochiChip(
                label = stringResource(filter.labelRes()),
                selected = filter == selected,
                onClick = { onSelect(filter) },
                modifier = Modifier.testTag("notice/filter/${filter.name.lowercase()}"),
            )
        }
    }
}

private fun NoticeSeverityFilter.labelRes(): Int = when (this) {
    NoticeSeverityFilter.ALL -> R.string.notices_filter_all
    NoticeSeverityFilter.SEVERE -> R.string.notices_filter_severe
    NoticeSeverityFilter.WARNING -> R.string.notices_filter_warning
    NoticeSeverityFilter.INFO -> R.string.notices_filter_info
}

/**
 * 单条公告卡:置顶前缀/标题/正文沿用旧样式;severity/cause/effect/作用域/图片/链接/TTS/时段
 * 仅在字段存在时追加。无图片加载依赖(工程无 Coil alias),图片区降级为 URL/替代文本的可点击行。
 */
@Composable
fun NoticeCard(
    notice: Notice,
    modifier: Modifier = Modifier,
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = onOpenUrl ?: { url -> runCatching { uriHandler.openUri(url) } }
    val flags = remember(notice) { notice.displayFlags() }
    val scopeText = noticeScopeSummary(notice.scopes)
    val activeText = if (flags.hasActivePeriods) noticeActivePeriodText(notice.activePeriods) else null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("notice/card/${notice.id}"),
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
                NoticeClassBadges(notice, flags)
                Text(
                    (if (notice.pinned) "📌 " else "") + notice.title,
                    style = MochiTheme.textStyles.titleMedium,
                )
                if (notice.body.isNotBlank()) {
                    Text(
                        notice.body,
                        style = MochiTheme.textStyles.bodyMedium,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
    container: Color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f),
    content: Color = MochiTheme.colorScheme.onSurfaceVariant,
) {
    MochiListStatusChip(text = text, containerColor = container, contentColor = content)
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
            NoticeCard(notice = previewRichNotice(), onOpenUrl = {})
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
