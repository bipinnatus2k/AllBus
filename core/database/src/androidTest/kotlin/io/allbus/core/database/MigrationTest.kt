package io.allbus.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** v2→v3 / v3→v4 / v4→v5 迁移:可空列加入、旧行保留、收藏主键重写(他机执行)。 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AllBusDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrate2To3_addsReferenceColumnsAndPreservesRows() {
        helper.createDatabase(TEST_DB, 2).apply {
            execSQL(
                "INSERT INTO favorites (key, type, refId, name, ts) VALUES ('route:1', 'route', '1', '1路', 100)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, AllBusDatabase.MIGRATION_2_3)
        db.query("SELECT key, refStopId, refDirectionId FROM favorites").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("route:1", cursor.getString(0))
            assertNull(cursor.getString(1))
            assertNull(cursor.getString(2))
        }
        db.close()
    }

    @Test
    fun migrate3To4_addsBrowseReferenceColumnsAndPreservesRows() {
        helper.createDatabase(TEST_DB, 3).apply {
            execSQL(
                "INSERT INTO browse_history (kind, refId, name, ts) VALUES ('route', '1', '1路', 100)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 4, true, AllBusDatabase.MIGRATION_3_4)
        db.query("SELECT kind, refId, refStopId, refDirectionId FROM browse_history").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("route", cursor.getString(0))
            assertEquals("1", cursor.getString(1))
            assertNull(cursor.getString(2))
            assertNull(cursor.getString(3))
        }
        db.close()
    }

    @Test
    fun migrate4To5_addsSiteColumnsAndRewritesFavoriteKeys() {
        helper.createDatabase(TEST_DB, 4).apply {
            execSQL(
                "INSERT INTO favorites (key, type, refId, name, ts) VALUES ('route:1', 'route', '1', '1路', 100)",
            )
            execSQL(
                "INSERT INTO favorites (key, type, refId, name, ts) VALUES ('stop:s1', 'stop', 's1', '中心站', 200)",
            )
            execSQL("INSERT INTO browse_history (kind, refId, name, ts) VALUES ('route', '1', '1路', 100)")
            execSQL(
                "INSERT INTO alert_rules (stopId, routeId, leadMinutes, enabled) VALUES ('s1', '1', 3, 1)",
            )
            execSQL(
                "INSERT INTO widget_pin (appWidgetId, stopId, routeId, directionId) VALUES (7, 's1', '1', NULL)",
            )
            execSQL(
                "INSERT INTO arrival_cache (stopKey, json, fetchedAt) VALUES ('s1:', '{}', 100)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 5, true, AllBusDatabase.MIGRATION_4_5)

        // 收藏主键重写为单格式 `<type>::<refId>`(旧行空站点段),行数与内容不变
        db.query("SELECT key, backendId, cityId FROM favorites ORDER BY ts").use { cursor ->
            assertEquals(2, cursor.count)
            cursor.moveToFirst()
            assertEquals("route::1", cursor.getString(0))
            assertNull("旧行无出处", cursor.getString(1))
            assertNull(cursor.getString(2))
            cursor.moveToNext()
            assertEquals("stop::s1", cursor.getString(0))
        }

        // 其余四表加了可空列且旧行保留
        listOf("search_history", "browse_history", "alert_rules", "widget_pin").forEach { table ->
            db.query("SELECT backendId, cityId FROM $table").use { cursor ->
                if (cursor.moveToFirst()) {
                    assertNull("$table.backendId", cursor.getString(0))
                    assertNull("$table.cityId", cursor.getString(1))
                }
            }
        }
        db.query("SELECT kind, refId FROM browse_history").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("route", cursor.getString(0))
        }
        db.query("SELECT stopId, leadMinutes FROM alert_rules").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("s1", cursor.getString(0))
            assertEquals(3, cursor.getInt(1))
        }
        db.query("SELECT stopId FROM widget_pin").use { cursor ->
            assertEquals(1, cursor.count)
        }

        // arrival_cache 是纯缓存:站点段进入 stopKey 后旧键无法映射,迁移清空(下次刷新重建)
        db.query("SELECT COUNT(*) FROM arrival_cache").use { cursor ->
            cursor.moveToFirst()
            assertEquals("裸缓存应被清空", 0, cursor.getInt(0))
        }
        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
