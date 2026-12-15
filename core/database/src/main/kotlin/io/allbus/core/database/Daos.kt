package io.allbus.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY ts DESC LIMIT :limit")
    fun recent(limit: Int = 20): Flow<List<SearchHistoryEntity>>

    @Insert
    suspend fun insert(entry: SearchHistoryEntity)

    /** 按 (kind, refId, site) 定位(docs/multi-backend.md §10.1):跨站同 id 不得互相覆盖。 */
    @Query(
        """
        DELETE FROM search_history WHERE kind = :kind AND refId = :refId
          AND COALESCE(backendId, '') = COALESCE(:backendId, '')
          AND COALESCE(cityId, '') = COALESCE(:cityId, '')
        """,
    )
    suspend fun deleteByRef(kind: String, refId: String?, backendId: String?, cityId: String?)

    /** 同一 ref 的「删旧 + 插新」单事务:Room 只发一次 invalidation(历史列表不闪两次)。 */
    @Transaction
    suspend fun replaceByRef(entry: SearchHistoryEntity) {
        deleteByRef(entry.kind, entry.refId, entry.backendId, entry.cityId)
        insert(entry)
    }

    @Query("DELETE FROM search_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM search_history")
    suspend fun clear()
}

@Dao
interface BrowseHistoryDao {
    @Query("SELECT * FROM browse_history ORDER BY ts DESC LIMIT :limit")
    fun recent(limit: Int = 20): Flow<List<BrowseHistoryEntity>>

    @Query("SELECT * FROM browse_history WHERE kind = 'route' ORDER BY ts DESC LIMIT :limit")
    fun recentRoutes(limit: Int = 20): Flow<List<BrowseHistoryEntity>>

    /** 详情页分页(主页历史面板「更多」):线路+站点混排,ts 降序取一页。 */
    @Query("SELECT * FROM browse_history ORDER BY ts DESC LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<BrowseHistoryEntity>

    @Insert
    suspend fun insert(entry: BrowseHistoryEntity)

    /** 按 (kind, refId, site) 定位:跨站同 id 是不同条目,不能互相覆盖。 */
    @Query(
        """
        DELETE FROM browse_history WHERE kind = :kind AND refId = :refId
          AND COALESCE(backendId, '') = COALESCE(:backendId, '')
          AND COALESCE(cityId, '') = COALESCE(:cityId, '')
        """,
    )
    suspend fun deleteByRef(kind: String, refId: String, backendId: String?, cityId: String?)

    /** 同一 ref 的「删旧 + 插新」单事务:Room 只发一次 invalidation。 */
    @Transaction
    suspend fun replaceByRef(entry: BrowseHistoryEntity) {
        deleteByRef(entry.kind, entry.refId, entry.backendId, entry.cityId)
        insert(entry)
    }

    @Query("DELETE FROM browse_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM browse_history")
    suspend fun clear()
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY ts DESC")
    fun all(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites ORDER BY ts DESC LIMIT :limit")
    fun recent(limit: Int = 20): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE key = :key)")
    suspend fun exists(key: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE key = :key)")
    fun existsFlow(key: String): Flow<Boolean>

    @Upsert
    suspend fun upsert(entry: FavoriteEntity)

    @Delete
    suspend fun delete(entry: FavoriteEntity)

    /** 批量删除(关注详情页批量编辑);主键由仓库按 favoriteKey 生成。 */
    @Query("DELETE FROM favorites WHERE key IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)
}

@Dao
interface WidgetPinDao {
    @Query("SELECT * FROM widget_pin WHERE appWidgetId = :appWidgetId")
    suspend fun byWidgetId(appWidgetId: Int): WidgetPinEntity?

    @Upsert
    suspend fun upsert(pin: WidgetPinEntity)

    @Query("DELETE FROM widget_pin WHERE appWidgetId = :appWidgetId")
    suspend fun delete(appWidgetId: Int)
}

@Dao
interface AlertRuleDao {
    @Query("SELECT * FROM alert_rules WHERE enabled = 1")
    fun enabledRules(): Flow<List<AlertRuleEntity>>

    @Query("SELECT * FROM alert_rules")
    fun all(): Flow<List<AlertRuleEntity>>

    @Query("SELECT * FROM alert_rules WHERE id = :id")
    suspend fun byId(id: Long): AlertRuleEntity?

    @Upsert
    suspend fun upsert(rule: AlertRuleEntity): Long

    @Delete
    suspend fun delete(rule: AlertRuleEntity)
}

@Dao
interface ArrivalCacheDao {
    @Query("SELECT * FROM arrival_cache WHERE stopKey = :key")
    suspend fun byKey(key: String): ArrivalCacheEntity?

    @Upsert
    suspend fun upsert(entry: ArrivalCacheEntity)

    @Query("DELETE FROM arrival_cache WHERE stopKey = :key")
    suspend fun deleteByKey(key: String)
}
