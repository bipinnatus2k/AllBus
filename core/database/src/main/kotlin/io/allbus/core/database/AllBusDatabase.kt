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
    version = 5,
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

        /** v3:收藏线路携带参照站点/方向(主页实时到站尾部);旧行两列为 NULL,优雅降级。 */
        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `favorites` ADD COLUMN `refStopId` TEXT")
                db.execSQL("ALTER TABLE `favorites` ADD COLUMN `refDirectionId` TEXT")
            }
        }

        /** v4:浏览历史线路行携带退出详情时的参照站点/方向;旧行两列为 NULL,优雅降级。 */
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `browse_history` ADD COLUMN `refStopId` TEXT")
                db.execSQL("ALTER TABLE `browse_history` ADD COLUMN `refDirectionId` TEXT")
            }
        }

        /**
         * v5:数据来源站点(docs/multi-backend.md §10.1)。五表各加两列(可 NULL = 旧行);
         * 收藏主键重写为**单格式** `<type>::<refId>`(旧格式 `<type>:<refId>` → 新格式空站点段),
         * 避免"新旧双格式查找"这类隐蔽分支。
         *
         * 为什么必须重写而不是兼容双格式:主键相等性是收藏判定的唯一依据,
         * 双格式会让"同一个收藏"在不同路径下算出不同 key,表现为收藏状态漂移。
         *
         * arrival_cache 是纯缓存(无用户数据),站点段进入 stopKey 后旧键无法映射到具体站点,
         * 直接清空由下次刷新重建——比伪造归属诚实。
         */
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("search_history", "browse_history", "favorites", "widget_pin", "alert_rules").forEach { table ->
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `backendId` TEXT")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `cityId` TEXT")
                }
                // 收藏主键统一为 `<type>:<siteToken>:<refId>`;旧行 siteToken 为空段
                db.execSQL("UPDATE `favorites` SET `key` = `type` || '::' || `refId`")
                db.execSQL("DELETE FROM `arrival_cache`")
            }
        }

        fun create(context: Context): AllBusDatabase =
            // 不启用 destructive fallback:未来 schema 变更必须显式提供 Migration;
            // 缺失时启动即失败,而不是静默清空用户历史/收藏/提醒。
            Room.databaseBuilder(context, AllBusDatabase::class.java, "allbus.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
