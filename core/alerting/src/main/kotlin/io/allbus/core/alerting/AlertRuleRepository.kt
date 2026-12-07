package io.allbus.core.alerting

import io.allbus.core.data.SiteId
import io.allbus.core.database.AlertRuleDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 提醒规则的唯一归属(工单 12):创建、启停、删除、标记已通知、规则流。
 * 接口只说领域语言——调用方不接触 `AlertRuleDao`/`AlertRuleEntity`。
 *
 * 唯一性裁定:同 [site] + stopId + routeId + leadMinutes 是**同一条规则**。
 * `save` 先查同身份规则,命中即更新(启停/提前量以新值为准),不再插入重复行
 * (此前 `alert_rules` 无唯一约束,每保存一次多一行)。实体层不加唯一索引:
 * 迁移测试需要真机,本裁定在仓库层强制,语义等价且可测。
 */
class AlertRuleRepository(private val dao: AlertRuleDao) {

    fun rules(): Flow<List<AlertRule>> = dao.all().map { list -> list.map { it.toRule() } }

    fun enabledRules(): Flow<List<AlertRule>> =
        dao.enabledRules().map { list -> list.map { it.toRule() } }

    suspend fun byId(id: Long): AlertRule? = dao.byId(id)?.toRule()

    /**
     * 保存规则(按身份去重);返回规则的最终 id。
     * [site] 为创建时的主站点;null = 无激活后端(旧语义,观测时按主站点解析)。
     */
    suspend fun save(
        site: SiteId?,
        stopId: String,
        routeId: String?,
        leadMinutes: Int,
        enabled: Boolean = true,
    ): Long {
        val match = { e: io.allbus.core.database.AlertRuleEntity ->
            e.stopId == stopId &&
                e.routeId == routeId &&
                e.leadMinutes == leadMinutes &&
                e.backendId == site?.backendId?.raw &&
                e.cityId == site?.cityId
        }
        val existing = dao.all().first().firstOrNull(match)
        return if (existing != null) {
            dao.upsert(existing.copy(enabled = enabled))
            existing.id
        } else {
            dao.upsert(
                AlertRule(
                    site = site,
                    stopId = stopId,
                    routeId = routeId,
                    leadMinutes = leadMinutes,
                    enabled = enabled,
                ).toEntity(),
            )
        }
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        dao.byId(id)?.let { dao.upsert(it.copy(enabled = enabled)) }
    }

    suspend fun delete(id: Long) {
        dao.byId(id)?.let { dao.delete(it) }
    }

    /** 触发通知后写入 armed 状态(防进程重启重复提醒);车辆到站(AtStop/过窗)后由消费方以 vehicleId=null 调用 re-arm。 */
    suspend fun markNotified(id: Long, vehicleId: String?) {
        dao.byId(id)?.let { dao.upsert(it.copy(lastNotifiedVehicleId = vehicleId)) }
    }
}
