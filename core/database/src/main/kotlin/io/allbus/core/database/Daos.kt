package io.allbus.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY ts DESC LIMIT :limit")
    fun recent(limit: Int = 20): Flow<List<SearchHistoryEntity>>

    @Insert
    suspend fun insert(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE kind = :kind AND ((:refId IS NULL AND refId IS NULL) OR refId = :refId)")
    suspend fun deleteByRef(kind: String, refId: String?)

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

    @Query("DELETE FROM browse_history WHERE kind = :kind AND refId = :refId")
    suspend fun deleteByRef(kind: String, refId: String)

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
