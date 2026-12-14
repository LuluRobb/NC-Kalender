package de.lulurobb.nckalender.platform

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import de.lulurobb.nckalender.platform.db.AndroidDatabase
import de.lulurobb.nckalender.platform.account.AccountSlotNames
import de.lulurobb.nckalender.platform.db.ClosableSqlDriver
import de.lulurobb.nckalender.platform.sync.PrefsSyncVersionStore
import de.lulurobb.nckalender.platform.wipe.AndroidLocalDataWiper
import de.lulurobb.nckalender.store.createDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The SQLDelight Android driver on real SQLite (5.1): foreign keys on, WAL, schema, the closed driver and the wipe of
 * the database files (KO-06). Uses its own database name and folders, never `nckalender.db` of an installed app.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "nck_test.db"
    private val drivers = mutableListOf<SqlDriver>()

    @After
    fun cleanUp() {
        drivers.forEach { it.close() }
        context.deleteDatabase(name)
        for (key in listOf(61, 62)) {
            context.deleteDatabase(AccountSlotNames.of(key).databaseName)
            context.deleteSharedPreferences(AccountSlotNames.of(key).syncStateFileName)
            File(context.noBackupFilesDir, AccountSlotNames.of(key).objectsDirectoryName).deleteRecursively()
            File(context.noBackupFilesDir, AccountSlotNames.of(key).backfillMarkerName).delete()
        }
    }

    private fun driver(): SqlDriver = AndroidDatabase.openDriver(context, name).also { drivers += it }

    private fun SqlDriver.text(sql: String): String? =
        executeQuery(null, sql, { c -> QueryResult.Value(if (c.next().value) c.getString(0) else null) }, 0).value

    @Test
    fun foreignKeysAreOnAndJournalModeIsWal() {
        val driver = driver()

        assertEquals("1", driver.text("PRAGMA foreign_keys"))
        assertEquals("wal", driver.text("PRAGMA journal_mode")?.lowercase())
    }

    @Test
    fun theSchemaIsCreatedAndCreateDatabaseAcceptsTheDriver() {
        val driver = driver()
        val database = createDatabase(driver)

        assertEquals(0, database.calendarQueries.selectAllCalendars().executeAsList().size)
        val version = driver.text("SELECT sqlite_version()") ?: ""
        val parts = version.split('.').map { it.toInt() }
        assertTrue("SQLite $version is older than 3.32", parts[0] > 3 || parts[1] >= 32)
    }

    @Test
    fun aClosedDriverFailsLoudlyAndTheWiperRemovesAllDatabaseFilesIncludingWal() {
        val closable = ClosableSqlDriver { AndroidDatabase.openDriver(context, name) }
        drivers += closable
        val database = createDatabase(closable)
        assertEquals(0, database.calendarQueries.selectAllCalendars().executeAsList().size)
        val path = context.getDatabasePath(name)
        assertTrue(path.exists())
        assertTrue("WAL file exists while the database is open", File(path.path + "-wal").exists())

        closable.close()
        try {
            database.calendarQueries.selectAllCalendars().executeAsList()
            fail("a closed database must not be usable")
        } catch (expected: IllegalStateException) {
            assertEquals("database closed, process restart pending", expected.message)
        }

        val objects = File(context.noBackupFilesDir, "nck_test_objects").apply { mkdirs() }
        val cache = File(context.cacheDir, "nck_test_cache").apply { mkdirs() }
        File(objects, "x.ics").writeText("x")
        File(cache, "update.apk").writeText("apk")
        // Test folders and name only: the real database and caches stay.
        AndroidLocalDataWiper(context, databaseName = name, objectsDirectory = objects, cacheDirectory = cache).wipeFiles()

        assertFalse(path.exists())
        assertFalse(File(path.path + "-wal").exists())
        assertFalse(File(path.path + "-shm").exists())
        assertFalse(objects.exists())
        assertEquals(emptyList<String>(), cache.list()!!.toList())
        cache.delete()
    }

    @Test
    fun theWiperIsIdempotent() {
        val objects = File(context.noBackupFilesDir, "nck_test_objects2")
        val cache = File(context.cacheDir, "nck_test_cache2").apply { mkdirs() }
        val wiper = AndroidLocalDataWiper(context, databaseName = name, objectsDirectory = objects, cacheDirectory = cache)

        wiper.wipeFiles()
        wiper.wipeFiles()

        assertNull(context.databaseList().firstOrNull { it == name })
        cache.delete()
    }

    @Test
    fun aSlotDatabaseOpensUnderItsOwnNameAndTheSlotWiperDeletesOnlyThatSlot() {
        val first = AccountSlotNames.of(61)
        val second = AccountSlotNames.of(62)
        val closableFirst = ClosableSqlDriver { AndroidDatabase.openDriver(context, first.databaseName) }
        val closableSecond = ClosableSqlDriver { AndroidDatabase.openDriver(context, second.databaseName) }
        drivers += closableFirst
        drivers += closableSecond
        createDatabase(closableFirst).calendarQueries.selectAllCalendars().executeAsList()
        createDatabase(closableSecond).calendarQueries.selectAllCalendars().executeAsList()
        val objects = File(context.noBackupFilesDir, first.objectsDirectoryName).apply { mkdirs() }
        File(objects, "x.ics").writeText("x")
        val otherObjects = File(context.noBackupFilesDir, second.objectsDirectoryName).apply { mkdirs() }
        val marker = File(context.noBackupFilesDir, first.backfillMarkerName).apply { writeText("done") }
        val syncState = PrefsSyncVersionStore(context, first.syncStateFileName)
        syncState.remember("1.0")
        assertTrue(File(context.applicationInfo.dataDir, "shared_prefs/${first.syncStateFileName}.xml").exists())
        val cache = File(context.cacheDir, "nck_test_cache_slot").apply { mkdirs() }

        closableFirst.close()
        AndroidLocalDataWiper.forSlot(context, first, wipeSharedCaches = false).wipeFiles()

        assertFalse(context.getDatabasePath(first.databaseName).exists())
        assertFalse(File(context.getDatabasePath(first.databaseName).path + "-wal").exists())
        assertFalse(objects.exists())
        assertFalse(marker.exists())
        assertFalse(File(context.applicationInfo.dataDir, "shared_prefs/${first.syncStateFileName}.xml").exists())
        // The other slot and the shared caches are untouched.
        assertTrue(context.getDatabasePath(second.databaseName).exists())
        assertTrue(otherObjects.exists())
        assertTrue(cache.exists())

        closableSecond.close()
        AndroidLocalDataWiper.forSlot(context, second, wipeSharedCaches = false).wipeFiles()
        cache.delete()
        assertFalse(context.getDatabasePath(second.databaseName).exists())
    }
}
