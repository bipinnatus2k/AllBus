package io.allbus.feature.notices

import io.allbus.core.model.Notice
import io.allbus.core.model.StopId
import io.allbus.core.model.TimeRange
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 公告详情页纯逻辑（工单 10）：
 * - 受影响站点列表（N2 核心）：`scopes` 的 `stopIds` 并集去重后转站点名，解析失败降级 stopId 原值；
 * - 时段/生效时刻格式化；
 * - 元信息行（类型/日期/已读状态/待生效时刻）；
 * - 语音播报文案（标题 + 正文）。
 *
 * 时区口径与 [NoticeCard] 一致，统一用 `ZoneId.systemDefault()`（日期/时刻按设备本地时区显示）；
 * 纯函数把 `zone` 作为参数，测试传显式时区验证。
 */

private val DetailPublishedDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val DetailShortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd")
private val DetailTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DetailDateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd HH:mm")

internal enum class NoticeReadState {
    READ,
    UNREAD,
}

/** 元信息行的可渲染数据（类型/日期/已读状态/最近未来生效时刻）。 */
internal data class NoticeMetaInfo(
    val type: NoticeType,
    val publishedDate: String?,
    val readState: NoticeReadState,
    val effectiveAt: Instant?,
)

/** 受影响站点 id：所有 `NoticeScope.stopIds` 并集去重，按 raw 升序保证渲染稳定。 */
internal fun affectedStopIds(notice: Notice): List<StopId> =
    notice.scopes
        .asSequence()
        .flatMap { scope -> scope.stopIds.asSequence() }
        .distinctBy { it.raw }
        .sortedBy { it.raw }
        .toList()

/** 站点 id → 展示名；无解析结果或名称为空时降级为 stopId 原值（不崩溃、不省略站点）。 */
internal fun affectedStopNames(stopIds: List<StopId>, names: Map<StopId, String>): List<String> =
    stopIds.map { id ->
        names[id]?.trim()?.takeIf { it.isNotEmpty() } ?: id.raw
    }

/** 受影响站点名按分隔符拼接（中文默认顿号，英文逗号）。 */
internal fun formatAffectedStops(
    stopIds: List<StopId>,
    names: Map<StopId, String>,
    separator: String,
): String = affectedStopNames(stopIds, names).joinToString(separator)

/**
 * 「影响」行值 = effect 文案 + 受影响站点名（两者皆有用 [valueSeparator] 连接）。
 * 两者都缺 → null（整行隐藏，不渲染空壳）。
 */
internal fun formatNoticeEffect(
    effectLabel: String?,
    stopIds: List<StopId>,
    stopNames: Map<StopId, String>,
    stopSeparator: String,
    valueSeparator: String,
): String? {
    val effect = effectLabel?.trim()?.takeIf { it.isNotEmpty() }
    val stops = formatAffectedStops(stopIds, stopNames, stopSeparator).takeIf { it.isNotEmpty() }
    return listOfNotNull(effect, stops)
        .joinToString(valueSeparator)
        .takeIf { it.isNotEmpty() }
}

/** 时段格式化所需的资源片段（纯函数不直接读 Android 资源）。 */
internal data class NoticePeriodLabels(
    val rangeSeparator: String,
    val fromFormat: String,
    val untilFormat: String,
    val ongoing: String,
    val joined: String,
)

/**
 * 时段格式化（纯函数）：
 * - 同日：`MM/dd HH:mm–HH:mm`；
 * - 跨天：`MM/dd–MM/dd HH:mm–HH:mm`（与设计稿「12/05–12/06 09:00–11:00」一致）；
 * - 缺结束：`fromFormat`（「自 MM/dd HH:mm 起」）；缺开始：`untilFormat`（「至 MM/dd HH:mm」）；
 * - 起止都缺：`ongoing`（「持续生效」）；多段用 `joined` 连接。
 */
internal fun formatActivePeriods(
    periods: List<TimeRange>,
    zone: ZoneId,
    labels: NoticePeriodLabels,
): String = periods.joinToString(labels.joined) { period ->
    val start = period.start?.atZone(zone)
    val end = period.end?.atZone(zone)
    when {
        start != null && end != null -> formatPeriodRange(start, end, labels.rangeSeparator)
        start != null -> labels.fromFormat.format(Locale.ROOT, formatPeriodDateTime(start))
        end != null -> labels.untilFormat.format(Locale.ROOT, formatPeriodDateTime(end))
        else -> labels.ongoing
    }
}

private fun formatPeriodRange(start: ZonedDateTime, end: ZonedDateTime, separator: String): String {
    val startDate = start.format(DetailShortDateFormatter)
    val startTime = start.format(DetailTimeFormatter)
    val endTime = end.format(DetailTimeFormatter)
    if (start.toLocalDate() == end.toLocalDate()) {
        return "$startDate $startTime$separator$endTime"
    }
    val endDate = end.format(DetailShortDateFormatter)
    return "$startDate$separator$endDate $startTime$separator$endTime"
}

private fun formatPeriodDateTime(zoned: ZonedDateTime): String =
    "${zoned.format(DetailShortDateFormatter)} ${zoned.format(DetailTimeFormatter)}"

/** 生效语义：有未来开始时段的最近时刻 → [Upcoming]；否则 [Immediate]（设计稿「生效 即时生效」）。 */
internal sealed interface NoticeEffective {
    data class Upcoming(val at: Instant) : NoticeEffective

    data object Immediate : NoticeEffective
}

internal fun noticeEffective(periods: List<TimeRange>, now: Instant): NoticeEffective =
    periods
        .asSequence()
        .mapNotNull { period -> period.start }
        .filter { start -> start.isAfter(now) }
        .minOrNull()
        ?.let(NoticeEffective::Upcoming)
        ?: NoticeEffective.Immediate

/** 生效时刻显示格式 `MM/dd HH:mm`（本地时区）。 */
internal fun formatEffectiveTime(at: Instant, zone: ZoneId): String =
    at.atZone(zone).format(DetailDateTimeFormatter)

/** 生效行值：待生效显示 `MM/dd HH:mm`（与标签「生效」合起来是「生效 12/20 09:00」），否则「即时生效」。 */
internal fun noticeEffectiveValue(
    effective: NoticeEffective,
    zone: ZoneId,
    immediateLabel: String,
): String = when (effective) {
    is NoticeEffective.Upcoming -> formatEffectiveTime(effective.at, zone)
    NoticeEffective.Immediate -> immediateLabel
}

/**
 * 公告类型 + 发布日期 + 已读状态 + 待生效时刻。
 * 类型复用 [noticeType]；待生效时刻只在存在未来开始时时段时非空（与类型判定同源）。
 */
internal fun noticeMetaInfo(
    notice: Notice,
    isRead: Boolean,
    now: Instant,
    zone: ZoneId,
): NoticeMetaInfo {
    val effective = noticeEffective(notice.activePeriods, now)
    return NoticeMetaInfo(
        type = noticeType(notice, now),
        publishedDate = notice.publishedAt?.atZone(zone)?.format(DetailPublishedDateFormatter),
        readState = if (isRead) NoticeReadState.READ else NoticeReadState.UNREAD,
        effectiveAt = (effective as? NoticeEffective.Upcoming)?.at,
    )
}

/**
 * 元信息行除类型标签外的文案（类型由 chip 渲染，顺序与设计稿一致）：
 * `2026-12-05 未读`、待生效时追加 `生效 12/20 09:00`（使用现有 `notices_effective_at` 资源模板）。
 */
internal fun formatNoticeMetaDetails(
    meta: NoticeMetaInfo,
    unreadLabel: String,
    readLabel: String,
    effectiveFormat: String,
    zone: ZoneId,
): String = buildList {
    meta.publishedDate?.let(::add)
    add(if (meta.readState == NoticeReadState.READ) readLabel else unreadLabel)
    meta.effectiveAt?.let { at ->
        add(effectiveFormat.format(Locale.ROOT, formatEffectiveTime(at, zone)))
    }
}.joinToString(" ")

/** 语音播报文案：标题（`ttsTitle ?: title`）先播、正文（`ttsBody ?: body`）后播。 */
internal data class NoticeSpeech(
    val title: String,
    val body: String,
    val utteranceId: String,
) {
    val text: String
        get() = listOf(title, body)
            .filter { it.isNotEmpty() }
            .joinToString("。")
}

/** 语音播报文案；标题与正文都为空 → null（隐藏播报按钮）。 */
internal fun noticeSpeech(notice: Notice): NoticeSpeech? {
    val title = (notice.ttsTitle?.takeIf { it.isNotBlank() } ?: notice.title).trim()
    val body = (notice.ttsBody?.takeIf { it.isNotBlank() } ?: notice.body).trim()
    if (title.isEmpty() && body.isEmpty()) return null
    return NoticeSpeech(
        title = title,
        body = body,
        utteranceId = "notice:${notice.id}",
    )
}
