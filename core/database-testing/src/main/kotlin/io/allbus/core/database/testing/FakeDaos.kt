package io.allbus.core.database.testing

import io.allbus.core.database.AlertRuleDao
import io.allbus.core.database.AlertRuleEntity
import io.allbus.core.database.BrowseHistoryDao
import io.allbus.core.database.BrowseHistoryEntity
import io.allbus.core.database.FavoriteDao
import io.allbus.core.database.FavoriteEntity
import io.allbus.core.database.SearchHistoryDao
import io.allbus.core.database.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** 内存版搜索历史 DAO(Flow 立即发射当前快照,ts 降序;insert 自动分配自增 id)。 */
class FakeSearchHistoryDao : SearchHistoryDao {
    val items = mutableListOf<SearchHistoryEntity>()
    private val state = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<SearchHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override suspend fun insert(entry: SearchHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String?, backendId: String?, cityId: String?) {
        items.removeAll {
            it.kind == kind && it.refId == refId &&
                it.backendId == backendId && it.cityId == cityId
        }
        state.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}

/** 内存版浏览历史 DAO(recentRoutes 与 SQL 一致,仅 kind == "route")。 */
class FakeBrowseHistoryDao : BrowseHistoryDao {
    val items = mutableListOf<BrowseHistoryEntity>()
    private val state = MutableStateFlow<List<BrowseHistoryEntity>>(emptyList())
    private var nextId = 1L

    override fun recent(limit: Int): Flow<List<BrowseHistoryEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override fun recentRoutes(limit: Int): Flow<List<BrowseHistoryEntity>> =
        state.map { list -> list.filter { it.kind == "route" }.sortedByDescending { it.ts }.take(limit) }

    override suspend fun page(limit: Int, offset: Int): List<BrowseHistoryEntity> =
        state.value.sortedByDescending { it.ts }.drop(offset).take(limit)

    override suspend fun insert(entry: BrowseHistoryEntity) {
        items += entry.copy(id = nextId++)
        state.value = items.toList()
    }

    override suspend fun deleteByRef(kind: String, refId: String, backendId: String?, cityId: String?) {
        items.removeAll {
            it.kind == kind && it.refId == refId &&
                it.backendId == backendId && it.cityId == cityId
        }
        state.value = items.toList()
    }

    override suspend fun deleteById(id: Long) {
        items.removeAll { it.id == id }
        state.value = items.toList()
    }

    override suspend fun clear() {
        items.clear()
        state.value = emptyList()
    }
}

/** 内存版收藏 DAO(按 key upsert/delete,all()/recent() ts 降序)。 */
class FakeFavoriteDao : FavoriteDao {
    val items = mutableMapOf<String, FavoriteEntity>()
    private val state = MutableStateFlow<List<FavoriteEntity>>(emptyList())

    override fun all(): Flow<List<FavoriteEntity>> = state.map { list -> list.sortedByDescending { it.ts } }

    override fun recent(limit: Int): Flow<List<FavoriteEntity>> =
        state.map { list -> list.sortedByDescending { it.ts }.take(limit) }

    override suspend fun exists(key: String): Boolean = key in items

    override fun existsFlow(key: String): Flow<Boolean> = state.map { list -> list.any { it.key == key } }

    override suspend fun upsert(entry: FavoriteEntity) {
        items[entry.key] = entry
        state.value = items.values.toList()
    }

    override suspend fun delete(entry: FavoriteEntity) {
        items.remove(entry.key)
        state.value = items.values.toList()
    }

    override suspend fun deleteByKeys(keys: List<String>) {
        keys.forEach { items.remove(it) }
        state.value = items.values.toList()
    }
}

/** 内存版提醒规则 DAO(Flow 立即发射当前快照;upsert 对 id == 0 分配自增 id)。 */
class FakeAlertRuleDao : AlertRuleDao {
    val rules = mutableListOf<AlertRuleEntity>()
    private val state = MutableStateFlow<List<AlertRuleEntity>>(emptyList())
    private var nextId = 1L

    override fun enabledRules(): Flow<List<AlertRuleEntity>> =
        state.map { list -> list.filter { it.enabled } }

    override fun all(): Flow<List<AlertRuleEntity>> = state.map { it.toList() }

    override suspend fun byId(id: Long): AlertRuleEntity? = rules.firstOrNull { it.id == id }

    override suspend fun upsert(rule: AlertRuleEntity): Long {
        if (rule.id == 0L) {
            val id = nextId++
            rules += rule.copy(id = id)
            state.value = rules.toList()
            return id
        }
        rules.removeAll { it.id == rule.id }
        rules += rule
        state.value = rules.toList()
        return rule.id
    }

    override suspend fun delete(rule: AlertRuleEntity) {
        rules.removeAll { it.id == rule.id }
        state.value = rules.toList()
    }
}
