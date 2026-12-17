package io.allbus.core.alerting

import io.allbus.core.database.CommuteTaskDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 定时通勤推送任务的唯一归属(工单 14):保存、启停、记录上次触发、删除、流。
 * 接口只说领域语言——调用方不接触 `CommuteTaskDao`/`CommuteTaskEntity`。
 */
class CommuteTaskRepository(private val dao: CommuteTaskDao) {

    fun all(): Flow<List<CommuteTask>> = dao.all().map { list -> list.map { it.toTask() } }

    /** 启用的任务(调度对账与 Worker 只消费这一组)。 */
    fun enabled(): Flow<List<CommuteTask>> = dao.enabledTasks().map { list -> list.map { it.toTask() } }

    suspend fun byId(id: Long): CommuteTask? = dao.byId(id)?.toTask()

    /** 新建或更新;返回最终 id(新建时 id 由自增分配,更新时返回原 id)。 */
    suspend fun save(task: CommuteTask): Long {
        if (task.id != 0L) {
            dao.upsert(task.toEntity())
            return task.id
        }
        return dao.upsert(task.toEntity())
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        dao.byId(id)?.let { dao.upsert(it.copy(enabled = enabled)) }
    }

    /** 触发后写回时刻(同一天防重复;「仅一次」任务据此停用)。 */
    suspend fun markTriggered(id: Long, atMs: Long) {
        dao.byId(id)?.let { dao.upsert(it.copy(lastTriggeredAt = atMs)) }
    }

    suspend fun delete(id: Long) {
        dao.byId(id)?.let { dao.delete(it) }
    }
}
