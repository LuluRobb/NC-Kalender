package de.lulurobb.nckalender.store

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.store.db.NcDatabase
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** S2-7, ER-08: the upgrade from schema version 1 adds `calendar.notify_changes`, off for every calendar that existed. */
class MigrationNotifyChangesTest {

    private fun values(driver: JdbcSqliteDriver, sql: String): List<String> {
        val out = mutableListOf<String>()
        driver.executeQuery(
            null, sql,
            { cursor ->
                while (cursor.next().value) out += cursor.getString(0).orEmpty()
                QueryResult.Value(Unit)
            },
            0,
        )
        return out
    }

    @Test
    fun `the migration from version 1 adds the notification column with default off and keeps the data`() {
        val directory = Files.createTempDirectory("nck-migration-notify").toFile()
        val copy = File(directory, "v1.db")
        File("src/main/sqldelight/databases/1.db").copyTo(copy)
        val driver = JdbcSqliteDriver("jdbc:sqlite:${copy.absolutePath}", Properties().apply { setProperty("foreign_keys", "true") })
        try {
            assertTrue("notify_changes" !in values(driver, "SELECT name FROM pragma_table_info('calendar')"))
            driver.execute(
                null,
                "INSERT INTO calendar(id, href, display_name, kind, can_create, can_modify, can_delete, components) VALUES (1, '/c/', 'Familie', 'SHARED', 0, 0, 0, 'VEVENT')",
                0,
            )

            NcDatabase.Schema.migrate(driver, 1, NcDatabase.Schema.version)

            assertTrue("notify_changes" in values(driver, "SELECT name FROM pragma_table_info('calendar')"))
            assertEquals(listOf("0"), values(driver, "SELECT notify_changes FROM calendar"))
            assertEquals(listOf("Familie"), values(driver, "SELECT display_name FROM calendar"))
        } finally {
            driver.close()
            directory.deleteRecursively()
        }
    }
}
