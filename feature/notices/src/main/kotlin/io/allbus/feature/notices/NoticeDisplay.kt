package io.allbus.feature.notices

import io.allbus.core.model.Notice
import io.allbus.core.model.NoticeCause
import io.allbus.core.model.NoticeEffect
import io.allbus.core.model.NoticeSeverity

/** 公告屏严重度筛选(本地过滤,保留 Paging3 游标分页语义)。 */
enum class NoticeSeverityFilter {
    ALL,
    SEVERE,
    WARNING,
    INFO,
    ;

    fun matches(notice: Notice): Boolean = when (this) {
        ALL -> true
        SEVERE -> notice.severity == NoticeSeverity.SEVERE
        WARNING -> notice.severity == NoticeSeverity.WARNING
        INFO -> notice.severity == NoticeSeverity.INFO
    }
}

/**
 * 公告卡片各区块的显隐:缺省字段必须不渲染任何空区块,
 * 旧全局公告(全 UNKNOWN/无 scope/无富内容)保持原样式。
 */
data class NoticeDisplayFlags(
    val hasSeverity: Boolean,
    val hasCause: Boolean,
    val hasEffect: Boolean,
    val hasScope: Boolean,
    val hasImage: Boolean,
    val hasLink: Boolean,
    val hasTts: Boolean,
    val hasActivePeriods: Boolean,
)

fun Notice.displayFlags(): NoticeDisplayFlags = NoticeDisplayFlags(
    hasSeverity = severity != NoticeSeverity.UNKNOWN,
    hasCause = cause != NoticeCause.UNKNOWN,
    hasEffect = effect != NoticeEffect.UNKNOWN,
    hasScope = scopes.any { !it.isEmpty },
    hasImage = !imageUrl.isNullOrBlank(),
    hasLink = !url.isNullOrBlank(),
    hasTts = !ttsTitle.isNullOrBlank() || !ttsBody.isNullOrBlank(),
    hasActivePeriods = activePeriods.isNotEmpty(),
)
