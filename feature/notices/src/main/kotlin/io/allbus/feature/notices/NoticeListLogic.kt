package io.allbus.feature.notices

import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeScope
import java.time.Instant

/**
 * 公告类型标签（方案 §3.4 N1 / §3.3 S5 口径）。
 *
 * 位置说明：放在 `feature:notices`（而非 `core:model`）——它是纯展示层派生分类，
 * 由现有 `Notice` 字段本地判定，不新增 wire 字段（N2）；工单 10 的详情页同模块直接复用。
 *
 * 与 S5 三开关的口径映射（仅记录，本工单不做推送）：
 * - [OPERATIONAL] / [UPCOMING] →「运营变动」（线路调整/改道跳站/时刻表调整等运营类消息）
 * - [PRODUCT_UPDATE] / [SYSTEM_NOTICE] →「服务通知」（产品更新、隐私/协议更新）
 */
enum class NoticeType {
    /** 运营公告：有作用域或运营类字段（cause/effect/activePeriods）的公告。 */
    OPERATIONAL,

    /** 待生效：存在未来开始时段的公告（详情/卡面需展示生效时刻）。 */
    UPCOMING,

    /** 产品更新：全局公告中不带系统/协议类特征的发布类消息。 */
    PRODUCT_UPDATE,

    /** 系统通知：全局公告中的隐私/协议/系统类消息。 */
    SYSTEM_NOTICE,
}

/** 全局公告中归为「系统通知」的关键词（不区分大小写）；其余全局公告归「产品更新」。 */
private val SystemNoticeKeywords = listOf(
    "隐私",
    "协议",
    "政策",
    "条款",
    "权限",
    "安全",
    "账号",
    "系统",
    "privacy",
    "policy",
    "terms",
    "security",
    "account",
)

/**
 * 由现有字段判定公告类型（纯函数、确定、可测）：
 * 1. `activePeriods` 存在未来开始的时段 → 待生效；
 * 2. 有作用域（非空 `NoticeScope` 命中线路/站点等实体）或 `cause`/`effect`/`activePeriods` 非空 → 运营公告；
 * 3. 其余全局公告：标题/正文含系统类关键词（隐私/协议/政策等）→ 系统通知，否则 → 产品更新。
 */
fun noticeType(notice: Notice, now: Instant): NoticeType {
    if (notice.activePeriods.any { period -> period.start?.isAfter(now) == true }) {
        return NoticeType.UPCOMING
    }
    val hasOperationalFields =
        notice.scopes.any { scope -> !scope.isEmpty } ||
            notice.cause != NoticeCause.UNKNOWN ||
            notice.effect != NoticeEffect.UNKNOWN ||
            notice.activePeriods.isNotEmpty()
    if (hasOperationalFields) return NoticeType.OPERATIONAL

    val text = "${notice.title} ${notice.body}".lowercase()
    val looksLikeSystemNotice = SystemNoticeKeywords.any { keyword -> text.contains(keyword) }
    return if (looksLikeSystemNotice) NoticeType.SYSTEM_NOTICE else NoticeType.PRODUCT_UPDATE
}

/**
 * 筛选栏分段（设计稿「全部 / 线路 / 站点」）：按 `NoticeScope` 现有字段本地过滤，不新增协议字段。
 *
 * - [ROUTE]：任一 scope 命中线路实体（routeIds / routeTypes / directionIds / tripIds 任一非空）；
 * - [STOP]：任一 scope 命中站点实体（stopIds 非空）；
 * - 同时含线路与站点作用的公告在两个分段都命中；全局公告（无 scope）只在 [ALL] 出现。
 */
enum class NoticeScopeFilter {
    ALL,
    ROUTE,
    STOP,
    ;

    fun matches(notice: Notice): Boolean = when (this) {
        ALL -> true
        ROUTE -> notice.scopes.any { scope -> scope.hasRouteEntity() }
        STOP -> notice.scopes.any { scope -> scope.stopIds.isNotEmpty() }
    }
}

internal fun NoticeScope.hasRouteEntity(): Boolean =
    routeIds.isNotEmpty() || routeTypes.isNotEmpty() || directionIds.isNotEmpty() || tripIds.isNotEmpty()

/** 组内排序：默认最新在前（publishedAt 倒序），菜单可切最早在前（正序）。 */
enum class NoticeSortOrder {
    NEWEST_FIRST,
    OLDEST_FIRST,
}

/** 列表分组：未读置顶、已读在下；只有两组同时非空时才有组头，全读后合并单流。 */
enum class NoticeGroupKind {
    UNREAD,
    READ,
}

/** 列表行：分组头或公告卡（附带已读状态与类型标签，UI 直接渲染）。 */
sealed interface NoticeListRow {
    data class GroupHeader(val group: NoticeGroupKind, val count: Int) : NoticeListRow

    data class NoticeItem(
        val notice: Notice,
        val type: NoticeType,
        val isRead: Boolean,
    ) : NoticeListRow
}

/**
 * 公告列表纯逻辑（N3-A）：输入已加载公告 + 已读 id + 筛选 + 排序 → 分组/排序后的行列表。
 *
 * - 先按 [filter] 过滤，再按是否已读分组：未读组置顶、已读组在下；
 * - 组内按 `publishedAt` 升/降序（缺省 publishedAt 视为 `Instant.EPOCH`，id 升序兜底保证稳定）；
 * - 仅当未读组与已读组同时非空时插入组头；只有一组（含全部已读）时合并为单流、不显示空组头。
 */
fun buildNoticeRows(
    notices: List<Notice>,
    readIds: Set<String>,
    filter: NoticeScopeFilter = NoticeScopeFilter.ALL,
    sortOrder: NoticeSortOrder = NoticeSortOrder.NEWEST_FIRST,
    now: Instant = Instant.now(),
): List<NoticeListRow> {
    val filtered = notices.filter(filter::matches)
    val unread = sortNotices(filtered.filter { notice -> notice.id !in readIds }, sortOrder)
    val read = sortNotices(filtered.filter { notice -> notice.id in readIds }, sortOrder)
    val showHeaders = unread.isNotEmpty() && read.isNotEmpty()
    val rows = ArrayList<NoticeListRow>(filtered.size + 2)
    if (unread.isNotEmpty()) {
        if (showHeaders) rows += NoticeListRow.GroupHeader(NoticeGroupKind.UNREAD, unread.size)
        unread.forEach { notice ->
            rows += NoticeListRow.NoticeItem(notice = notice, type = noticeType(notice, now), isRead = false)
        }
    }
    if (read.isNotEmpty()) {
        if (showHeaders) rows += NoticeListRow.GroupHeader(NoticeGroupKind.READ, read.size)
        read.forEach { notice ->
            rows += NoticeListRow.NoticeItem(notice = notice, type = noticeType(notice, now), isRead = true)
        }
    }
    return rows
}

/** 未读数：当前筛选结果中尚未读的公告条数。 */
fun countUnread(
    notices: List<Notice>,
    readIds: Set<String>,
    filter: NoticeScopeFilter = NoticeScopeFilter.ALL,
): Int = notices.count { notice -> filter.matches(notice) && notice.id !in readIds }

private fun sortNotices(notices: List<Notice>, sortOrder: NoticeSortOrder): List<Notice> {
    val comparator = when (sortOrder) {
        NoticeSortOrder.NEWEST_FIRST -> compareByDescending<Notice> { it.publishedAt ?: Instant.EPOCH }
        NoticeSortOrder.OLDEST_FIRST -> compareBy<Notice> { it.publishedAt ?: Instant.EPOCH }
    }.thenBy { it.id }
    return notices.sortedWith(comparator)
}
