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
        } finally {
            driver.close()
            directory.deleteRecursively()
        }
    }
}
