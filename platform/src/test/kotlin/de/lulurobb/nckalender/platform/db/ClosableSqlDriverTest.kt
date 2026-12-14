package de.lulurobb.nckalender.platform.db

import app.cash.sqldelight.Query
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.store.createDatabase
import de.lulurobb.nckalender.store.db.NcDatabase
import org.junit.jupiter.api.Test
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClosableSqlDriverTest {

    private var opened = 0

    private fun newDriver(): SqlDriver =
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") }).also { opened++ }

    private fun tableCount(driver: SqlDriver): Long =
        driver.executeQuery(
            identifier = null,
            sql = "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'probe'",
            mapper = { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) else null) },
            parameters = 0,
        ).value ?: -1L

    private class CountingListener : Query.Listener {
        var calls = 0
        override fun queryResultsChanged() {
            calls++
        }
    }

    @Test
    fun `the underlying driver is opened on first use, not before, and only once`() {
        val driver = ClosableSqlDriver(::newDriver)
        assertEquals(0, opened)

        driver.execute(null, "CREATE TABLE probe (x INTEGER)", 0)
        driver.execute(null, "INSERT INTO probe VALUES (1)", 0)

        assertEquals(1, opened)
        assertEquals(1L, tableCount(driver))
    }

    @Test
    fun `KO-06 after close every execute, query and transaction throws and nothing is opened again`() {
        val driver = ClosableSqlDriver(::newDriver)
        driver.execute(null, "CREATE TABLE probe (x INTEGER)", 0)

        driver.close()

        assertTrue(driver.isClosed)
        val execute = assertFailsWith<IllegalStateException> { driver.execute(null, "INSERT INTO probe VALUES (1)", 0) }
        assertEquals("database closed, process restart pending", execute.message)
        assertFailsWith<IllegalStateException> { tableCount(driver) }
        assertFailsWith<IllegalStateException> { driver.newTransaction() }
        assertFailsWith<IllegalStateException> { driver.currentTransaction() }
        assertEquals(1, opened)
    }

    @Test
    fun `closing twice or closing a driver that was never opened is harmless and keeps it closed`() {
        val driver = ClosableSqlDriver(::newDriver)
        driver.close()
        driver.close()

        assertEquals(0, opened)
        assertFailsWith<IllegalStateException> { driver.execute(null, "SELECT 1", 0) }
        assertEquals(0, opened)
    }

    @Test
    fun `a typed database that was in use fails after close instead of reading stale data`() {
        val driver = ClosableSqlDriver { newDriver().also { NcDatabase.Schema.create(it) } }
        val database = createDatabase(driver)
        assertEquals(0, database.calendarQueries.selectAllCalendars().executeAsList().size)

        driver.close()

        assertFailsWith<IllegalStateException> { database.calendarQueries.selectAllCalendars().executeAsList() }
    }

    @Test
    fun `listeners are no-ops after close`() {
        val driver = ClosableSqlDriver(::newDriver)
        val listener = CountingListener()
        driver.addListener("calendar", listener = listener)
        driver.notifyListeners("calendar")
        assertEquals(1, listener.calls)

        driver.close()
        driver.addListener("account", listener = listener)
        driver.notifyListeners("calendar", "account")
        driver.removeListener("calendar", listener = listener)

        assertEquals(1, listener.calls)
    }

    @Test
    fun `an open that refuses is not remembered and is asked again`() {
        var allowed = false
        val driver = ClosableSqlDriver {
            requireSlotAvailable(if (allowed) null else SlotRefusal.TEARDOWN_PENDING)
            newDriver()
        }

        assertFailsWith<IllegalStateException> { driver.execute(null, "SELECT 1", 0) }
        assertFalse(driver.isClosed)
        assertEquals(0, opened)

        allowed = true
        driver.execute(null, "SELECT 1", 0)
        assertEquals(1, opened)
    }

    @Test
    fun `KO-06 the database must not be opened while a teardown is pending`() {
        val thrown = assertFailsWith<IllegalStateException> { requireSlotAvailable(SlotRefusal.TEARDOWN_PENDING) }

        assertTrue(thrown.message!!.contains("teardown pending"))
        requireSlotAvailable(null)
    }

    @Test
    fun `KO-01 the database is also refused while the registry is missing and while the slot is being left`() {
        val missing = assertFailsWith<IllegalStateException> { requireSlotAvailable(SlotRefusal.REGISTRY_MISSING) }
        val leaving = assertFailsWith<IllegalStateException> { requireSlotAvailable(SlotRefusal.LEAVING) }

        assertTrue(missing.message!!.contains("registry missing"))
        assertTrue(leaving.message!!.contains("being left"))
    }
}
