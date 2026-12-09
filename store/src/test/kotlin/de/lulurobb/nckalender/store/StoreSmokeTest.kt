package de.lulurobb.nckalender.store

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoreSmokeTest {

    @Test
    fun `module is wired`() {
        assertEquals("store", StoreModule.NAME)
    }

    @Test
    fun `jdbc driver opens an in-memory SQLite database`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            val version = driver.executeQuery(
                identifier = null,
                sql = "SELECT sqlite_version()",
                mapper = { cursor ->
                    cursor.next()
                    QueryResult.Value(cursor.getString(0))
                },
                parameters = 0,
            ).value
            assertTrue(version != null && version.startsWith("3."), "unexpected SQLite version: $version")
        } finally {
            driver.close()
        }
    }
}
