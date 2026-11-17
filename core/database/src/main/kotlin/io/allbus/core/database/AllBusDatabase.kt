package io.allbus.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SearchHistoryEntity::class,
        BrowseHistoryEntity::class,
        FavoriteEntity::class,
        WidgetPinEntity::class,
        AlertRuleEntity::class,
        ArrivalCacheEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AllBusDatabase : RoomDatabase() {
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun browseHistoryDao(): BrowseHistoryDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun widgetPinDao(): WidgetPinDao
    abstract fun alertRuleDao(): AlertRuleDao
    abstract fun arrivalCacheDao(): ArrivalCacheDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `browse_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `refId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `ts` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_browse_history_ts` ON `browse_history` (`ts`)")
                // 迁移浏览过的站点/路线到 browse_history
                db.execSQL(
                    """
                    INSERT INTO `browse_history` (`kind`, `refId`, `name`, `ts`)
                    SELECT `kind`, COALESCE(`refId`, ''), `name`, `ts` FROM `search_history`
                    WHERE `kind` IN ('route', 'stop')
                    """.trimIndent(),
                )
                // search_history 仅保留搜索关键词
                db.execSQL("DELETE FROM `search_history` WHERE `kind` IN ('route', 'stop')")
            }
        }

        fun create(context: Context): AllBusDatabase =
            // 不启用 destructive fallback:未来 schema 变更必须显式提供 Migration;
            // 缺失时启动即失败,而不是静默清空用户历史/收藏/提醒。
            Room.databaseBuilder(context, AllBusDatabase::class.java, "allbus.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
