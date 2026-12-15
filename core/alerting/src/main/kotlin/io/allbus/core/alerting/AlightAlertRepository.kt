package io.allbus.core.alerting

import io.allbus.core.database.AlightAlertDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 下车提醒的唯一归属(工单 13):创建、跟踪状态写回、删除、流。
 * 接口只说领域语言——调用方不接触 `AlightAlertDao`/`AlightAlertEntity`。
 *
 * 与 `AlertRuleRepository` 不同,这里没有「按身份去重」:每条下车提醒就是一程,
 * 同一辆车可以先后有多条(用户重新选一次下车站就是新的一程)。
 */
class AlightAlertRepository(private val dao: AlightAlertDao) {

    /** 进行中的提醒(前台 Service 只跟踪这一组)。 */
    fun active(): Flow<List<AlightAlert>> = dao.active().map { list -> list.map { it.toAlert() } }

    fun all(): Flow<List<AlightAlert>> = dao.all().map { list -> list.map { it.toAlert() } }

    suspend fun byId(id: Long): AlightAlert? = dao.byId(id)?.toAlert()

    /**
     * 新建或更新一程;返回最终 id(新建时 id 由自增分配,更新时返回原 id)。
     * 新建时创建时刻缺省(0)就按当前钟补上——它是「车辆从未出现」时消失计时的起点。
     */
    suspend fun save(alert: AlightAlert): Long {
        val stored = if (alert.id == 0L && alert.createdAtMs <= 0L) {
            alert.copy(createdAtMs = System.currentTimeMillis())
        } else {
            alert
        }
        if (stored.id != 0L) {
            dao.upsert(stored.toEntity())
            return stored.id
        }
        return dao.upsert(stored.toEntity())
    }

    /** 本轮实时里看到了这辆车:刷新「最近看到」的时刻。 */
    suspend fun markSeen(id: Long, atMs: Long) {
        dao.byId(id)?.let { dao.upsert(it.copy(lastSeenAt = atMs)) }
    }

    /** 已发出提醒:停止跟踪,但保留这一行供界面展示。 */
    suspend fun markTriggered(id: Long) {
        dao.byId(id)?.let { dao.upsert(it.copy(status = AlightAlertStatus.TRIGGERED.name)) }
    }

    /** 结束跟踪(车辆过站 / 消失过久 / 用户停止)。 */
    suspend fun finish(id: Long) {
        dao.byId(id)?.let { dao.upsert(it.copy(status = AlightAlertStatus.FINISHED.name)) }
    }

    suspend fun delete(id: Long) {
        dao.byId(id)?.let { dao.delete(it) }
    }
}
