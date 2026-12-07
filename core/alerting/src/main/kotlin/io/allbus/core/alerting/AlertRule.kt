package io.allbus.core.alerting

import io.allbus.core.data.SiteId
import io.allbus.core.database.AlertRuleEntity

/**
 * 提醒规则的领域类型(工单 12:设置页/行标记/调度对账只见它,不见数据库实体)。
 *
 * [site] 是规则身份的一部分:同后端不同城市的同 id 站是两条规则。
 * null = 旧规则(站点语义之前写入)或创建时无激活后端——观测时按主站点解析。
 */
data class AlertRule(
    val id: Long = 0,
    val site: SiteId? = null,
    val stopId: String,
    val routeId: String? = null,
    val leadMinutes: Int,
    val enabled: Boolean = true,
    /** 防重复通知:最近一次已提醒的车辆 id(armed 状态,持久化)。 */
    val lastNotifiedVehicleId: String? = null,
)

internal fun AlertRuleEntity.toRule() = AlertRule(
    id = id,
    site = SiteId.of(backendId, cityId),
    stopId = stopId,
    routeId = routeId,
    leadMinutes = leadMinutes,
    enabled = enabled,
    lastNotifiedVehicleId = lastNotifiedVehicleId,
)

internal fun AlertRule.toEntity() = AlertRuleEntity(
    id = id,
    stopId = stopId,
    routeId = routeId,
    leadMinutes = leadMinutes,
    enabled = enabled,
    lastNotifiedVehicleId = lastNotifiedVehicleId,
    backendId = site?.backendId?.raw,
    cityId = site?.cityId,
)
