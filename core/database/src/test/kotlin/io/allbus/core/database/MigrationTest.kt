package io.allbus.core.database

import android.content.Context
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 数据库迁移测试,**本机 JVM 可跑**(不需要模拟器)。
 *
 * 做法:Robolectric 提供 Context 与真实 SQLite。按导出的 schema JSON(`src/test/resources` 下的
 * `schemas/` 目录,见 `build.gradle.kts` 的 test resources)把库建到旧版本并写入旧数据,
 * 然后交给 [AllBusDatabase.create] 打开当前版本——Room 在升级时会执行已登记的迁移,
 * 并用生成的 schema 校验结果(`Migration didn't properly handle` 即失败)。
 * 因此本测试同时覆盖「迁移保留数据」与「迁移后的库结构与实体定义一致」。
 *
 * 版本变化时只需保证 `AllBusDatabase.create` 登记了完整迁移链;测试不用逐版本改目标版本。
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    private lateinit var context: Context
    private var database: AllBusDatabase? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun migrate1ToCurrent_movesSearchRouteAndStopRowsIntoBrowseHistory() {
        createDatabaseAt(version = 1) { db ->
            db.execSQL("INSERT INTO search_history (kind, refId, name, ts) VALUES ('route', '1', '1路', 100)")
            db.execSQL("INSERT INTO search_history (kind, refId, name, ts) VALUES ('stop', 's1', '中心站', 200)")
            db.execSQL("INSERT INTO search_history (kind, refId, name, ts) VALUES ('query', '1路', '1路', 300)")
        }

        val db = openCurrent()
        db.query("SELECT kind, refId, name FROM browse_history ORDER BY ts").use { cursor ->
            assertEquals(2, cursor.count)
            cursor.moveToFirst()
            assertEquals("route", cursor.getString(0))
            assertEquals("1", cursor.getString(1))
            cursor.moveToNext()
            assertEquals("stop", cursor.getString(0))
            assertEquals("s1", cursor.getString(1))
        }
        db.query("SELECT kind, refId FROM search_history").use { cursor ->
            assertEquals("search_history 只保留搜索关键词", 1, cursor.count)
            cursor.moveToFirst()
            assertEquals("query", cursor.getString(0))
        }
    }

    @Test
    fun migrate2ToCurrent_addsReferenceColumnsAndPreservesFavorites() {
        createDatabaseAt(version = 2) { db ->
            db.execSQL("INSERT INTO favorites (key, type, refId, name, ts) VALUES ('route:1', 'route', '1', '1路', 100)")
        }

        val db = openCurrent()
        db.query("SELECT key, refStopId, refDirectionId, backendId, cityId FROM favorites").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            // v4→v5 把主键统一为 `<type>:<siteToken>:<refId>`,旧行站点段为空
            assertEquals("route::1", cursor.getString(0))
            assertNull(cursor.getString(1))
            assertNull(cursor.getString(2))
            assertNull("旧行无出处", cursor.getString(3))
            assertNull(cursor.getString(4))
        }
    }

    @Test
    fun migrate3ToCurrent_addsBrowseReferenceColumnsAndPreservesRows() {
        createDatabaseAt(version = 3) { db ->
            db.execSQL("INSERT INTO browse_history (kind, refId, name, ts) VALUES ('route', '1', '1路', 100)")
        }

        val db = openCurrent()
        db.query(
            "SELECT kind, refId, refStopId, refDirectionId, backendId, cityId FROM browse_history",
        ).use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("route", cursor.getString(0))
            assertEquals("1", cursor.getString(1))
            assertNull(cursor.getString(2))
            assertNull(cursor.getString(3))
            assertNull(cursor.getString(4))
            assertNull(cursor.getString(5))
        }
    }

    @Test
    fun migrate4ToCurrent_rewritesFavoriteKeysAndKeepsOtherTables() {
        createDatabaseAt(version = 4) { db ->
            db.execSQL("INSERT INTO favorites (key, type, refId, name, ts) VALUES ('route:1', 'route', '1', '1路', 100)")
            db.execSQL(
                "INSERT INTO favorites (key, type, refId, name, ts) VALUES ('stop:s1', 'stop', 's1', '中心站', 200)",
            )
            db.execSQL("INSERT INTO browse_history (kind, refId, name, ts) VALUES ('route', '1', '1路', 100)")
            db.execSQL("INSERT INTO search_history (kind, refId, name, ts) VALUES ('query', '中心站', '中心站', 50)")
            db.execSQL("INSERT INTO alert_rules (stopId, routeId, leadMinutes, enabled) VALUES ('s1', '1', 3, 1)")
            db.execSQL(
                "INSERT INTO widget_pin (appWidgetId, stopId, routeId, directionId) VALUES (7, 's1', '1', NULL)",
            )
            db.execSQL("INSERT INTO arrival_cache (stopKey, json, fetchedAt) VALUES ('s1:', '{}', 100)")
        }

        val db = openCurrent()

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
        // 其余四表加了可空列且旧行保留。先断言行数:空表会让逐行检查空转。
        val expectedRows = mapOf("search_history" to 1, "browse_history" to 1, "alert_rules" to 1, "widget_pin" to 1)
        expectedRows.forEach { (table, rows) ->
            db.query("SELECT backendId, cityId FROM $table").use { cursor ->
                assertEquals("$table 行数", rows, cursor.count)
                cursor.moveToFirst()
                assertNull("$table.backendId", cursor.getString(0))
                assertNull("$table.cityId", cursor.getString(1))
            }
        }
        // 用户可见列同样不能在迁移中丢值
        db.query("SELECT name, ts FROM search_history").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("中心站", cursor.getString(0))
            assertEquals(50, cursor.getLong(1))
        }
        db.query("SELECT name, ts FROM browse_history").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("1路", cursor.getString(0))
            assertEquals(100, cursor.getLong(1))
        }
        db.query("SELECT name FROM favorites ORDER BY ts").use { cursor ->
            assertEquals(2, cursor.count)
            cursor.moveToFirst()
            assertEquals("1路", cursor.getString(0))
            cursor.moveToNext()
            assertEquals("中心站", cursor.getString(0))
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
    }

    @Test
    fun migrate5ToCurrent_addsAlightAndCommuteTablesAndKeepsExistingRows() {
        createDatabaseAt(version = 5) { db ->
            db.execSQL(
                "INSERT INTO favorites (key, type, refId, name, ts) VALUES ('route:demo/:1', 'route', '1', '1路', 100)",
            )
            db.execSQL("INSERT INTO alert_rules (stopId, routeId, leadMinutes, enabled) VALUES ('s1', '1', 3, 1)")
        }

        val db = openCurrent()

        // 旧表原样保留(5→6 只建新表,不改旧表)
        db.query("SELECT key, name FROM favorites").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("route:demo/:1", cursor.getString(0))
            assertEquals("1路", cursor.getString(1))
        }
        db.query("SELECT stopId, leadMinutes, enabled FROM alert_rules").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("s1", cursor.getString(0))
            assertEquals(3, cursor.getInt(1))
            assertEquals(1, cursor.getInt(2))
        }
        // 两张新表已建好且为空
        listOf("alight_alerts", "commute_tasks").forEach { table ->
            db.query("SELECT COUNT(*) FROM $table").use { cursor ->
                cursor.moveToFirst()
                assertEquals("$table 迁移后应为空表", 0, cursor.getInt(0))
            }
        }
    }

    /** 打开当前版本的库:触发迁移与 Room 的 schema 校验。 */
    private fun openCurrent(): AllBusDatabase {
        val db = AllBusDatabase.create(context)
        db.openHelper.writableDatabase
        database = db
        return db
    }

    /** 原生 SQL 查询(Room 的 SupportSQLiteDatabase 只接受 [SimpleSQLiteQuery])。 */
    private fun AllBusDatabase.query(sql: String) = openHelper.writableDatabase.query(SimpleSQLiteQuery(sql))

    /** 按导出 schema 的建表语句把库建到 [version](与真机上旧版本库的结构一致),再写入旧数据。 */
    private fun createDatabaseAt(version: Int, seed: (SupportSQLiteDatabase) -> Unit) {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(DB_NAME)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        schemaDdl(version).forEach(db::execSQL)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        error("旧版本测试库不应触发升级: $oldVersion → $newVersion")
                    }
                },
            )
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        seed(helper.writableDatabase)
        helper.close()
    }

    /** 读取 `schemas/<db>/<version>.json` 的建表与索引 DDL(schema 文件由 KSP 随编译导出)。 */
    private fun schemaDdl(version: Int): List<String> {
        val resource = "$DB_CLASS_DIR/$version.json"
        val json = requireNotNull(javaClass.classLoader?.getResourceAsStream(resource)) {
            "找不到 schema 测试资源: $resource(检查 test resources 是否包含 schemas/)"
        }.bufferedReader().use { it.readText() }
        val entities = JSONObject(json).getJSONObject("database").getJSONArray("entities")
        return buildList {
            repeat(entities.length()) { entityIndex ->
                val entity = entities.getJSONObject(entityIndex)
                val table = entity.getString("tableName")
                add(entity.getString("createSql").replace(TABLE_PLACEHOLDER, table))
                val indices = entity.optJSONArray("indices") ?: return@repeat
                repeat(indices.length()) { index ->
                    add(indices.getJSONObject(index).getString("createSql").replace(TABLE_PLACEHOLDER, table))
                }
            }
        }
    }

    private companion object {
        // 必须与 AllBusDatabase.create 的库名一致,才能让 Room 走真实升级路径(含已登记迁移)
        const val DB_NAME = "allbus.db"
        const val DB_CLASS_DIR = "io.allbus.core.database.AllBusDatabase"
        const val TABLE_PLACEHOLDER = "\${TABLE_NAME}"
    }
}
