package io.allbus.core.data

import io.allbus.core.model.Capability
import io.allbus.core.model.Notice
import io.allbus.core.model.TransitOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 场景化公告首屏取数:NOTICE_SCOPES 门控 + 失败静默(线路/站点详情 VM 共用,避免逐字复制)。
 * 未声明能力或请求失败 → 空列表(横幅整块隐藏,不阻塞详情/到站主列表)。
 * 取 50 条覆盖首屏;UI 再用 NoticeScope.matches 按线路/站点/方向过滤。
 */
fun CoroutineScope.launchScopedNotices(
    transit: TransitClient,
    site: SiteId?,
    onResult: (List<Notice>) -> Unit,
): Job = launch {
    // 自定义后端未声明 NOTICE_SCOPES → 不展示场景化区块(老 NOTICES 仍走公告屏)
    if (!transit.supports(Capability.NOTICE_SCOPES, site)) return@launch
    val outcome = site?.let { transit.notices(it, cursor = 0, pageSize = 50) }
        ?: transit.notices(cursor = 0, pageSize = 50)
    if (outcome is TransitOutcome.Ok) onResult(outcome.value.items)
}
