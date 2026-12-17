package io.allbus.feature.notices

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.imageLoader
import io.allbus.core.component.layout.AppScaffold
import io.allbus.core.designsystem.semantic.ErrorState
import io.allbus.core.designsystem.semantic.errorText
import io.allbus.core.designsystem.semantic.noticeCauseLabel
import io.allbus.core.designsystem.semantic.noticeEffectLabel
import io.allbus.core.designsystem.theme.AllBusTheme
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
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/** 信息卡一行：字段 key（testTag 用）+ 本地化标签 + 值。 */
private data class NoticeInfoRowUi(
    val key: String,
    val label: String,
    val value: String,
)

/**
 * 公告详情屏（设计稿「公告详情」+ 方案 §3.4 N2 全量含影响行）：
 * 顶栏返回 + 标题「公告详情」；封面图（有图时，Coil 2.7.0）、正文标题、
 * 元信息行（类型/日期/已读/待生效时刻）、信息卡（原因/影响含受影响站点/时段/生效）、
 * 正文卡（正文 + 查看原文）、语音播报按钮。缺字段区块整块隐藏。
 */
@Composable
fun NoticeDetailScreen(
    viewModel: NoticeDetailViewModel,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = remember(uriHandler) {
        { url -> runCatching { uriHandler.openUri(url) } }
    }
    val notice = (state as? NoticeDetailUiState.Content)?.notice
    val speech = remember(notice) { notice?.let(::noticeSpeech) }
    val tts = rememberNoticeTts(speech)
    NoticeDetailScaffold(
        state = state,
        modifier = modifier,
        onNavigateUp = onNavigateUp,
        onRetry = viewModel::retry,
        onOpenUrl = openUrl,
        ttsStatus = tts.status,
        onToggleTts = tts.toggle,
    )
}

/** 屏壳（顶栏「公告详情」+ 返回）与状态分派；预览与测试可直接驱动。[coverImageLoader] 仅测试替身用。 */
@Composable
internal fun NoticeDetailScaffold(
    state: NoticeDetailUiState,
    modifier: Modifier = Modifier,
    onNavigateUp: () -> Unit = {},
    onRetry: () -> Unit = {},
    onOpenUrl: ((String) -> Unit)? = null,
    ttsStatus: NoticeTtsStatus = NoticeTtsStatus.Initializing,
    onToggleTts: () -> Unit = {},
    now: Instant = Instant.now(),
    coverImageLoader: ImageLoader? = null,
) {
    AppScaffold(
        modifier = modifier.fillMaxSize(),
        title = stringResource(R.string.notice_detail_title),
        navigationIcon = {
            MochiBarIconButton(onClick = onNavigateUp) {
                MochiIonicon(
                    name = "arrow-back",
                    contentDescription = stringResource(R.string.notice_detail_back),
                )
            }
        },
    ) {
        NoticeDetailBody(
            state = state,
            onRetry = onRetry,
            onOpenUrl = onOpenUrl,
            ttsStatus = ttsStatus,
            onToggleTts = onToggleTts,
            now = now,
            coverImageLoader = coverImageLoader,
        )
    }
}

@Composable
internal fun NoticeDetailBody(
    state: NoticeDetailUiState,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    onOpenUrl: ((String) -> Unit)? = null,
    ttsStatus: NoticeTtsStatus = NoticeTtsStatus.Initializing,
    onToggleTts: () -> Unit = {},
    now: Instant = Instant.now(),
    coverImageLoader: ImageLoader? = null,
) {
    when (state) {
        NoticeDetailUiState.Loading -> Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            MochiActivityIndicator(modifier = Modifier.testTag("notice/detail/loading"))
        }

        is NoticeDetailUiState.Error -> ErrorState(
            message = errorText(state.error),
            onRetry = onRetry,
            modifier = modifier.fillMaxWidth().padding(16.dp),
        )

        NoticeDetailUiState.NotFound -> MochiEmptyState(
            title = stringResource(R.string.notice_detail_not_found),
            icon = { MochiIonicon(name = "document-text", modifier = Modifier.size(48.dp)) },
            modifier = modifier.testTag("notice/detail/not-found"),
        )

        is NoticeDetailUiState.Content -> NoticeDetailContent(
            notice = state.notice,
            isRead = state.isRead,
            modifier = modifier,
            stopNames = state.stopNames,
            onOpenUrl = onOpenUrl,
            ttsStatus = ttsStatus,
            onToggleTts = onToggleTts,
            now = now,
            coverImageLoader = coverImageLoader,
        )
    }
}

/** 公告详情正文（无状态，预览/测试直接驱动）；[coverImageLoader] 仅供测试替身，生产为 null 走单例。 */
@Composable
internal fun NoticeDetailContent(
    notice: Notice,
    isRead: Boolean,
    modifier: Modifier = Modifier,
    stopNames: Map<StopId, String> = emptyMap(),
    onOpenUrl: ((String) -> Unit)? = null,
    ttsStatus: NoticeTtsStatus = NoticeTtsStatus.Ready,
    onToggleTts: () -> Unit = {},
    now: Instant = Instant.now(),
    coverImageLoader: ImageLoader? = null,
) {
    val zone = remember { ZoneId.systemDefault() }
    val meta = remember(notice, isRead, now, zone) { noticeMetaInfo(notice, isRead, now, zone) }
    val affectedIds = remember(notice) { affectedStopIds(notice) }
    val causeLabel = noticeCauseLabel(notice.cause)
    val effectLabel = noticeEffectLabel(notice.effect)
    val effective = remember(notice, now) { noticeEffective(notice.activePeriods, now) }
    val effectiveValue = noticeEffectiveValue(
        effective = effective,
        zone = zone,
        immediateLabel = stringResource(R.string.notice_detail_immediate),
    )
    val effectValue = formatNoticeEffect(
        effectLabel = effectLabel,
        stopIds = affectedIds,
        stopNames = stopNames,
        stopSeparator = stringResource(R.string.notice_detail_stop_separator),
        valueSeparator = stringResource(R.string.notice_detail_value_separator),
    )
    val periodValue = if (notice.activePeriods.isNotEmpty()) {
        formatActivePeriods(
            periods = notice.activePeriods,
            zone = zone,
            labels = NoticePeriodLabels(
                rangeSeparator = stringResource(R.string.notice_detail_period_range_separator),
                fromFormat = stringResource(R.string.notice_active_from),
                untilFormat = stringResource(R.string.notice_active_until),
                ongoing = stringResource(R.string.notice_active_ongoing),
                joined = stringResource(R.string.notice_active_joined),
            ),
        )
    } else {
        null
    }
    val causeFieldLabel = stringResource(R.string.notice_detail_label_cause)
    val effectFieldLabel = stringResource(R.string.notice_detail_label_effect)
    val periodFieldLabel = stringResource(R.string.notice_detail_label_period)
    val effectiveFieldLabel = stringResource(R.string.notice_detail_label_effective)
    val infoRows = buildList {
        causeLabel?.let { add(NoticeInfoRowUi("cause", causeFieldLabel, it)) }
        effectValue?.let { add(NoticeInfoRowUi("effect", effectFieldLabel, it)) }
        periodValue?.let { add(NoticeInfoRowUi("period", periodFieldLabel, it)) }
        add(NoticeInfoRowUi("effective", effectiveFieldLabel, effectiveValue))
    }
    val metaDetails = formatNoticeMetaDetails(
        meta = meta,
        unreadLabel = stringResource(R.string.notice_unread_badge),
        readLabel = stringResource(R.string.notice_read_badge),
        effectiveFormat = stringResource(R.string.notices_effective_at),
        zone = zone,
    )
    val speech = remember(notice) { noticeSpeech(notice) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NoticeCoverImage(
            imageUrl = notice.imageUrl,
            imageAlt = notice.imageAlt,
            imageLoader = coverImageLoader,
        )
        Text(
            text = notice.title,
            style = MochiTheme.textStyles.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("notice/detail/title"),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth().testTag("notice/detail/meta"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoticeTypeChip(type = meta.type, modifier = Modifier.testTag("notice/detail/type"))
            Text(
                text = metaDetails,
                style = MochiTheme.textStyles.labelMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("notice/detail/meta-details"),
            )
        }
        NoticeInfoCard(rows = infoRows)
        NoticeBodyCard(body = notice.body, url = notice.url, onOpenUrl = onOpenUrl)
        NoticeTtsSection(speech = speech, status = ttsStatus, onToggle = onToggleTts)
    }
}

/**
 * 封面图区块：仅 [imageUrl] 非空白时渲染（与 [Notice.displayFlags] 的 `hasImage` 同口径）。
 * 设计稿 166:1291 的 Detail Content 并无独立封面节点，只能按工单文字落位：
 * 顶栏下方、标题上方、全宽 16:9、圆角与页面卡片一致（现有信息/正文卡为 28dp）。
 * 加载中停留在主题表面色占位（不闪烁、不跳动）；失败（Error）时整块隐藏（不显示破图、
 * 不拉整页错误态），其余区块照常向下排。`contentDescription` 优先站点 `imageAlt`，
 * 为空用兜底文案。用 `rememberAsyncImagePainter` + `Image` 是因为异步 painter 会在
 * Preview（inspection mode）自动停在 Loading，预览不发网络；Robolectric 单测则注入替身
 * [ImageLoader]（见测试）确定性地走成功/失败两态。生产侧用单例 `LocalContext.imageLoader`。
 */
@Composable
internal fun NoticeCoverImage(
    imageUrl: String?,
    imageAlt: String?,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
) {
    val url = imageUrl?.takeIf { it.isNotBlank() } ?: return
    val description = imageAlt?.takeIf { it.isNotBlank() } ?: stringResource(R.string.notice_detail_cover_alt)
    val loader = imageLoader ?: LocalContext.current.imageLoader
    val painter = rememberAsyncImagePainter(
        model = url,
        imageLoader = loader,
        contentScale = ContentScale.Crop,
    )
    if (painter.state is AsyncImagePainter.State.Error) return
    val coverShape = MochiRoundedRectangle(28.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(coverShape)
            .background(MochiTheme.colorScheme.surfaceContainer)
            .semantics { contentDescription = description }
            .testTag("notice/detail-cover"),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun NoticeInfoCard(
    rows: List<NoticeInfoRowUi>,
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) return
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 28.dp,
        modifier = modifier.fillMaxWidth().testTag("notice/detail/info"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            rows.forEach { row -> NoticeInfoRow(row) }
        }
    }
}

@Composable
private fun NoticeInfoRow(
    row: NoticeInfoRowUi,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().testTag("notice/detail/info/${row.key}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = row.label,
            style = MochiTheme.textStyles.subhead,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 48.dp),
        )
        Text(
            text = row.value,
            style = MochiTheme.textStyles.body,
            color = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun NoticeBodyCard(
    body: String,
    url: String?,
    modifier: Modifier = Modifier,
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val hasBody = body.isNotBlank()
    val link = url?.takeIf { it.isNotBlank() }
    if (!hasBody && link == null) return
    val uriHandler = LocalUriHandler.current
    MochiGlassSurface(
        material = MochiTheme.materials.bar,
        backdrop = LocalMochiBackdrop.current,
        cornerRadius = 28.dp,
        modifier = modifier.fillMaxWidth().testTag("notice/detail/body-card"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasBody) {
                Text(
                    text = body,
                    style = MochiTheme.textStyles.body,
                    color = MochiTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("notice/detail/body"),
                )
            }
            if (link != null) {
                MochiButton(
                    onClick = {
                        if (onOpenUrl != null) onOpenUrl(link) else runCatching { uriHandler.openUri(link) }
                    },
                    style = MochiButtonStyle.Text,
                    modifier = Modifier.testTag("notice/detail/open-original"),
                ) {
                    MochiIonicon(
                        name = "open",
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(stringResource(R.string.notice_detail_open_original))
                }
            }
        }
    }
}

@Composable
private fun NoticeTtsSection(
    speech: NoticeSpeech?,
    status: NoticeTtsStatus,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit = {},
) {
    if (speech == null) return
    val speaking = status == NoticeTtsStatus.Speaking
    val unavailable = status == NoticeTtsStatus.Unavailable
    Column(
        modifier = modifier.fillMaxWidth().testTag("notice/detail/tts-section"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MochiButton(
            onClick = onToggle,
            enabled = status == NoticeTtsStatus.Ready || speaking,
            style = MochiButtonStyle.Tonal,
            modifier = Modifier.testTag("notice/detail/tts"),
        ) {
            MochiIonicon(
                name = if (speaking) "stop-circle" else "volume-high",
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(stringResource(if (speaking) R.string.notice_detail_tts_stop else R.string.notice_tts_label))
        }
        if (unavailable) {
            Text(
                text = stringResource(R.string.notice_detail_tts_unavailable),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("notice/detail/tts-unavailable"),
            )
        }
    }
}

// region Preview

/** 完整公告：类型/日期/未读/原因/影响（effect + 受影响站点名）/时段/生效/正文/查看原文/语音播报。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticeDetailCompletePreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticeDetailScaffold(
                state = NoticeDetailUiState.Content(
                    notice = previewCompleteNotice(),
                    isRead = false,
                    stopNames = previewStopNames(),
                ),
                onOpenUrl = {},
                ttsStatus = NoticeTtsStatus.Ready,
                now = PreviewNow,
            )
        }
    }
}

/** 缺字段公告：无原因/影响/时段/链接，只显示标题/元信息/生效行/正文/播报。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticeDetailMinimalPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticeDetailScaffold(
                state = NoticeDetailUiState.Content(
                    notice = previewMinimalNotice(),
                    isRead = true,
                ),
                onOpenUrl = {},
                ttsStatus = NoticeTtsStatus.Ready,
                now = PreviewNow,
            )
        }
    }
}

/** 待生效公告：类型标签「待生效」，元信息标出生效时刻，时段无结束显示「起」。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticeDetailUpcomingPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticeDetailScaffold(
                state = NoticeDetailUiState.Content(
                    notice = previewUpcomingNotice(),
                    isRead = false,
                ),
                onOpenUrl = {},
                ttsStatus = NoticeTtsStatus.Ready,
                now = PreviewNow,
            )
        }
    }
}

/** 空态：公告不存在或已过期。 */
@Preview(showBackground = true)
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoticeDetailNotFoundPreview() {
    AllBusTheme(isDynamicColor = false) {
        Box(Modifier.fillMaxSize().background(MochiTheme.colorScheme.background)) {
            NoticeDetailScaffold(
                state = NoticeDetailUiState.NotFound,
                onOpenUrl = {},
                ttsStatus = NoticeTtsStatus.Ready,
                now = PreviewNow,
            )
        }
    }
}

private fun previewStopNames(): Map<StopId, String> = mapOf(
    StopId("s1") to "科技园②站",
    StopId("s2") to "深大地铁站",
    StopId("s3") to "世界之窗站",
)

private fun previewCompleteNotice(): Notice = Notice(
    id = "n-detail-complete",
    title = "周末部分站点临时停靠调整",
    body = "受道路施工影响，3 个站点临时调整停靠位置，请乘客留意站牌指引。",
    publishedAt = Instant.parse("2026-12-05T02:00:00Z"),
    severity = NoticeSeverity.WARNING,
    cause = NoticeCause.CONSTRUCTION,
    effect = NoticeEffect.STOP_MOVED,
    url = "https://example.org/notice/1",
    imageUrl = "https://example.org/notice/1.png",
    imageAlt = "站点调整示意图",
    ttsTitle = "周末站点停靠调整",
    ttsBody = "受道路施工影响，3 个站点临时调整停靠位置。",
    scopes = listOf(
        NoticeScope(stopIds = setOf(StopId("s1"), StopId("s2"))),
        NoticeScope(routeIds = setOf(RouteId("B737")), stopIds = setOf(StopId("s2"), StopId("s3"))),
    ),
    activePeriods = listOf(
        TimeRange(
            start = Instant.parse("2026-12-05T01:00:00Z"),
            end = Instant.parse("2026-12-06T03:00:00Z"),
        ),
    ),
)

private fun previewMinimalNotice(): Notice = Notice(
    id = "n-detail-minimal",
    title = "系统维护说明",
    body = "系统将于本周日凌晨进行例行维护，期间部分功能可能短暂不可用。",
    publishedAt = Instant.parse("2026-12-03T02:00:00Z"),
)

private fun previewUpcomingNotice(): Notice = Notice(
    id = "n-detail-upcoming",
    title = "B737 线路时刻调整",
    body = "新时刻表将于 12 月 20 日起执行，生效前仍按现行时刻运行。",
    publishedAt = Instant.parse("2026-12-04T02:00:00Z"),
    activePeriods = listOf(TimeRange(start = Instant.parse("2026-12-20T01:00:00Z"), end = null)),
)

// endregion
