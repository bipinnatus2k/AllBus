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

/** v2→v3 / v3→v4 迁移:参照站点/方向列以可空形式加入,旧行保留且为 NULL(他机执行)。 */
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

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
