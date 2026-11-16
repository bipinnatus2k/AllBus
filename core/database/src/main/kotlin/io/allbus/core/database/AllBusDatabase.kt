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
            Room.databaseBuilder(context, AllBusDatabase::class.java, "allbus.db")
                .fallbackToDestructiveMigration(dropAllTables = false)
                .build()
    }
}
