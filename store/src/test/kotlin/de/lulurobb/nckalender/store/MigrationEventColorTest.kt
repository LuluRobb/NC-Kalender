package de.lulurobb.nckalender.store

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.store.db.NcDatabase
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** S2-1, TE-05: the upgrade from the released schema version 1 adds `occurrence.event_color` and keeps what was there. */
class MigrationEventColorTest {

    private fun columnsOf(driver: JdbcSqliteDriver, table: String): List<String> {
        val names = mutableListOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "PRAGMA table_info($table)",
            mapper = { cursor ->
                while (cursor.next().value) names += cursor.getString(1)!!
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return names
    }

    @Test
    fun `FR-04 the migration from version 1 adds the subscription source column, empty for existing calendars`() {
        val directory = Files.createTempDirectory("nck-migration-sub").toFile()
        val copy = File(directory, "v1.db")
        File("src/main/sqldelight/databases/1.db").copyTo(copy)
        val driver = JdbcSqliteDriver("jdbc:sqlite:${copy.absolutePath}", Properties())
        try {
            assertFalse("subscription_source" in columnsOf(driver, "calendar"))
            driver.execute(
                null,
                "INSERT INTO calendar(id, href, display_name, kind, can_create, can_modify, can_delete, components) VALUES (1, '/c/', 'C', 'OWN', 1, 1, 1, 'VEVENT')",
                0,
            )
            NcDatabase.Schema.migrate(driver, 1, NcDatabase.Schema.version)
            assertTrue("subscription_source" in columnsOf(driver, "calendar"))
            driver.executeQuery(null, "SELECT subscription_source, display_name FROM calendar", { cursor ->
                cursor.next()
                assertEquals(null, cursor.getString(0))
                assertEquals("C", cursor.getString(1))
                QueryResult.Value(Unit)
            }, 0)
        } finally {
            driver.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun `the migration from version 1 adds the event colour column and keeps the data`() {
        val directory = Files.createTempDirectory("nck-migration").toFile()
        val copy = File(directory, "v1.db")
        File("src/main/sqldelight/databases/1.db").copyTo(copy)
        val properties = Properties().apply { setProperty("foreign_keys", "true") }
        val driver = JdbcSqliteDriver("jdbc:sqlite:${copy.absolutePath}", properties)
        try {
            assertFalse("event_color" in columnsOf(driver, "occurrence"), "the released schema has no colour column")
            driver.execute(
                null,
                "INSERT INTO calendar(id, href, display_name, kind, can_create, can_modify, can_delete, components) VALUES (1, '/c/', 'C', 'OWN', 1, 1, 1, 'VEVENT')",
                0,
            )
            driver.execute(null, "INSERT INTO calendar_object(id, calendar_id, href, uid, component, state, updated_at) VALUES (5, 1, '/c/a.ics', 'u', 'VEVENT', 'PENDING', 1)", 0)
            driver.execute(null, "INSERT INTO occurrence(object_id, recurrence_key, calendar_id, start_utc, end_utc, all_day, start_day, end_day, zone_dependent) VALUES (5, '', 1, 1000, 2000, 0, 0, 0, 0)", 0)
            driver.execute(null, "INSERT INTO pending_op(object_id, op, enqueued_at) VALUES (5, 'PUT', 1)", 0)
            driver.execute(null, "INSERT INTO reminder(object_id, recurrence_key, alarm_key, trigger_utc, occurrence_start_utc, occurrence_end_utc, planned_at) VALUES (5, '', 'k', 900, 1000, 2000, 1)", 0)
            NcDatabase.Schema.migrate(driver, 1, NcDatabase.Schema.version)
            assertTrue("event_color" in columnsOf(driver, "occurrence"))
            val rows = mutableListOf<String>()
            driver.executeQuery(
                null, "SELECT display_name FROM calendar",
                { cursor ->
                    while (cursor.next().value) rows += cursor.getString(0)!!
                    QueryResult.Value(Unit)
                },
                0,
            )
            assertEquals(listOf("C"), rows)
            fun count(table: String): Long {
                var n = -1L
                driver.executeQuery(null, "SELECT COUNT(*) FROM $table", { cursor ->
                    cursor.next()
                    n = cursor.getLong(0)!!
                    QueryResult.Value(Unit)
                }, 0)
                return n
            }
            for (table in listOf("calendar_object", "occurrence", "pending_op", "reminder")) assertEquals(1L, count(table), table)
            driver.executeQuery(null, "SELECT event_color FROM occurrence", { cursor ->
                cursor.next()
                assertEquals(null, cursor.getString(0))
                QueryResult.Value(Unit)
            }, 0)
        } finally {
            driver.close()
            directory.deleteRecursively()
        }
    }
}
