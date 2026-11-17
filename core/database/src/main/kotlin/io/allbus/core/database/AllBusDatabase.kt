package io.allbus.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SearchHistoryEntity::class,
        FavoriteEntity::class,
        WidgetPinEntity::class,
        AlertRuleEntity::class,
        ArrivalCacheEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AllBusDatabase : RoomDatabase() {
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun widgetPinDao(): WidgetPinDao
    abstract fun alertRuleDao(): AlertRuleDao
    abstract fun arrivalCacheDao(): ArrivalCacheDao

    companion object {
        fun create(context: Context): AllBusDatabase =
            // 不启用 destructive fallback:未来 schema 变更必须显式提供 Migration;
            // 缺失时启动即失败,而不是静默清空用户历史/收藏/提醒。
            Room.databaseBuilder(context, AllBusDatabase::class.java, "allbus.db")
                .build()
    }
}
