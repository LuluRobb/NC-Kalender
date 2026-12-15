package de.lulurobb.nckalender.platform.wipe

import android.content.Context
import android.content.ContextWrapper
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AndroidLocalDataWiperTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `KO-06 every step runs once`() {
        val calls = mutableListOf<String>()
        AndroidLocalDataWiper(listOf({ calls += "a" }, { calls += "b" }, { calls += "c" })).wipeFiles()

        assertEquals(listOf("a", "b", "c"), calls)
    }

    @Test
    fun `a failing step does not stop the others and the first failure is thrown`() {
        val calls = mutableListOf<String>()
        val first = IllegalStateException("first")
        val second = IllegalArgumentException("second")
        val wiper = AndroidLocalDataWiper(listOf({ calls += "a"; throw first }, { calls += "b" }, { calls += "c"; throw second }))

        val thrown = assertFailsWith<IllegalStateException> { wiper.wipeFiles() }

        assertSame(first, thrown)
        assertEquals(listOf(second), thrown.suppressed.toList())
        assertEquals(listOf("a", "b", "c"), calls)
    }

    @Test
    fun `the database files include the write-ahead log, the shared memory file and the journal`() {
        val files = AndroidLocalDataWiper.databaseFiles(File(dir, "nckalender.db")).map { it.name }

        assertEquals(listOf("nckalender.db", "nckalender.db-wal", "nckalender.db-shm", "nckalender.db-journal"), files)
    }

    @Test
    fun `TE-03 the map cache of the map library is deleted with its side files and a missing one is fine`() {
        val cache = AndroidLocalDataWiper.databaseFiles(File(dir, AndroidLocalDataWiper.MAP_CACHE_FILE))
        assertEquals(
            listOf("mbgl-offline.db", "mbgl-offline.db-wal", "mbgl-offline.db-shm", "mbgl-offline.db-journal"),
            cache.map { it.name },
        )
        cache.take(2).forEach { it.writeText("x") }

        AndroidLocalDataWiper.deleteFiles(cache)
        AndroidLocalDataWiper.deleteFiles(cache)

        assertTrue(cache.none { it.exists() })
    }

    @Test
    fun `TE-03 the wiper of the app deletes the map cache in the files folder with all its side files`() {
        val databases = File(dir, "databases").apply { mkdirs() }
        val files = File(dir, "files").apply { mkdirs() }
        val cacheDir = File(dir, "cache").apply { mkdirs() }
        val objects = File(dir, "objects").apply { mkdirs() }
        val context = object : ContextWrapper(null) {
            override fun getDatabasePath(name: String): File = File(databases, name)
        }
        val mapFiles = listOf("", "-journal", "-wal", "-shm").map { File(files, "mbgl-offline.db$it").apply { writeText("x") } }
        val databaseFiles = listOf("nckalender.db", "nckalender.db-wal").map { File(databases, it).apply { writeText("x") } }
        val keep = File(files, "other.txt").apply { writeText("x") }
        File(cacheDir, "updates").mkdirs()
        File(cacheDir, "updates/app.apk").writeText("x")
        File(objects, "x.ics").writeText("x")

        AndroidLocalDataWiper(context as Context, objectsDirectory = objects, cacheDirectory = cacheDir, filesDirectory = files).wipeFiles()

        assertTrue(mapFiles.none { it.exists() }, "map cache files remain")
        assertTrue(databaseFiles.none { it.exists() })
        assertFalse(objects.exists())
        assertEquals(emptyList(), cacheDir.listFiles()?.toList())
        // Other files in the folder stay.
        assertTrue(keep.exists())
    }

    @Test
    fun `all database files are deleted and a missing one is fine`() {
        val db = File(dir, "nckalender.db")
        val files = AndroidLocalDataWiper.databaseFiles(db)
        files.take(3).forEach { it.writeText("x") }

        AndroidLocalDataWiper.deleteFiles(files)
        AndroidLocalDataWiper.deleteFiles(files)

        assertTrue(files.none { it.exists() })
    }

    @Test
    fun `a file that cannot be deleted is reported after the others were deleted`() {
        val stuck = File(dir, "stuck").apply { mkdirs() }
        File(stuck, "child").writeText("x") // a non-empty folder cannot be deleted as a file
        val other = File(dir, "other.db").apply { writeText("x") }

        assertFailsWith<IOException> { AndroidLocalDataWiper.deleteFiles(listOf(stuck, other)) }

        assertFalse(other.exists())
    }

    @Test
    fun `a folder is deleted with everything in it and a missing folder is fine`() {
        val objects = File(dir, "objects")
        File(objects, "a/b").mkdirs()
        File(objects, "a/b/x.ics").writeText("x")
        File(objects, "y.ics").writeText("y")

        AndroidLocalDataWiper.deleteTree(objects)
        AndroidLocalDataWiper.deleteTree(objects)

        assertFalse(objects.exists())
        assertTrue(dir.exists())
    }

    @Test
    fun `the cache folder is emptied but stays`() {
        val cache = File(dir, "cache")
        File(cache, "updates").mkdirs()
        File(cache, "updates/update.apk").writeText("apk")
        File(cache, "other.tmp").writeText("x")

        AndroidLocalDataWiper.clearDirectory(cache)
        AndroidLocalDataWiper.clearDirectory(cache)
        AndroidLocalDataWiper.clearDirectory(File(dir, "missing"))

        assertTrue(cache.isDirectory)
        assertEquals(emptyList(), cache.list()!!.toList())
    }

    private fun slotContext(databases: File, noBackup: File, deletedPreferences: MutableList<String>, deleteResult: Boolean = true): Context =
        object : ContextWrapper(null) {
            override fun getDatabasePath(name: String): File = File(databases, name)

            override fun getNoBackupFilesDir(): File = noBackup

            override fun deleteSharedPreferences(name: String): Boolean {
                deletedPreferences += name
                return deleteResult
            }
        }

    @Test
    fun `KO-01 the wiper of a slot deletes its database, objects, sync state and marker and the shared caches`() {
        val databases = File(dir, "databases").apply { mkdirs() }
        val noBackup = File(dir, "nobackup").apply { mkdirs() }
        val files = File(dir, "files").apply { mkdirs() }
        val cacheDir = File(dir, "cache").apply { mkdirs() }
        val deleted = mutableListOf<String>()
        val context = slotContext(databases, noBackup, deleted)
        val names = de.lulurobb.nckalender.platform.account.AccountSlotNames.of(2)
        val own = listOf(names.databaseName, names.databaseName + "-wal").map { File(databases, it).apply { writeText("x") } }
        val marker = File(noBackup, names.backfillMarkerName).apply { writeText("done") }
        val objects = File(noBackup, names.objectsDirectoryName).apply { mkdirs() }
        File(objects, "x.ics").writeText("x")
        val otherSlot = listOf(File(databases, "nckalender_a1.db"), File(noBackup, "a1_event_color_backfill.done"), File(noBackup, "a1_objects")).onEach { if (it.name.endsWith("objects")) it.mkdirs() else it.writeText("x") }
        File(cacheDir, "updates.apk").writeText("x")
        val map = File(files, "mbgl-offline.db").apply { writeText("x") }

        AndroidLocalDataWiper(
            context, names.databaseName, objects, cacheDir, files,
            syncStatePreferences = names.syncStateFileName,
            markerFile = marker,
        ).wipeFiles()

        assertTrue(own.none { it.exists() })
        assertFalse(marker.exists())
        assertFalse(objects.exists())
        assertEquals(listOf(names.syncStateFileName), deleted)
        assertFalse(map.exists())
        assertEquals(emptyList(), cacheDir.list()!!.toList())
        assertTrue(otherSlot.all { it.exists() }, "the data of another slot was touched")
    }

    @Test
    fun `a wiper for a slot that is not in use leaves the shared caches alone`() {
        val databases = File(dir, "databases").apply { mkdirs() }
        val noBackup = File(dir, "nobackup").apply { mkdirs() }
        val files = File(dir, "files").apply { mkdirs() }
        val cacheDir = File(dir, "cache").apply { mkdirs() }
        val context = slotContext(databases, noBackup, mutableListOf())
        val names = de.lulurobb.nckalender.platform.account.AccountSlotNames.of(3)
        File(databases, names.databaseName).writeText("x")
        val cache = File(cacheDir, "updates.apk").apply { writeText("x") }
        val map = File(files, "mbgl-offline.db").apply { writeText("x") }

        AndroidLocalDataWiper(
            context, names.databaseName, File(noBackup, names.objectsDirectoryName), cacheDir, files,
            syncStatePreferences = names.syncStateFileName,
            markerFile = File(noBackup, names.backfillMarkerName),
            wipeSharedCaches = false,
        ).wipeFiles()

        assertFalse(File(databases, names.databaseName).exists())
        assertTrue(cache.exists())
        assertTrue(map.exists())
    }

    @Test
    fun `a sync state file that could not be deleted is reported and the other steps still ran`() {
        val databases = File(dir, "databases").apply { mkdirs() }
        val noBackup = File(dir, "nobackup").apply { mkdirs() }
        val context = slotContext(databases, noBackup, mutableListOf(), deleteResult = false)
        val names = de.lulurobb.nckalender.platform.account.AccountSlotNames.of(4)
        val db = File(databases, names.databaseName).apply { writeText("x") }

        assertFailsWith<IOException> {
            AndroidLocalDataWiper(context, names.databaseName, File(noBackup, "o"), File(dir, "c"), File(dir, "f"), syncStatePreferences = names.syncStateFileName).wipeFiles()
        }

        assertFalse(db.exists())
    }

    @Test
    fun `forSlot builds the wiper of the slot over its names`() {
        val databases = File(dir, "databases").apply { mkdirs() }
        val noBackup = File(dir, "nobackup").apply { mkdirs() }
        val deleted = mutableListOf<String>()
        val base = slotContext(databases, noBackup, deleted)
        val context = object : ContextWrapper(base) {
            override fun getDatabasePath(name: String): File = File(databases, name)

            override fun getNoBackupFilesDir(): File = noBackup

            override fun getCacheDir(): File = File(dir, "cache").apply { mkdirs() }

            override fun getFilesDir(): File = File(dir, "files").apply { mkdirs() }

            override fun deleteSharedPreferences(name: String): Boolean = base.deleteSharedPreferences(name)
        }
        val names = de.lulurobb.nckalender.platform.account.AccountSlotNames.of(5)
        val db = File(databases, names.databaseName).apply { writeText("x") }
        val objects = File(noBackup, names.objectsDirectoryName).apply { mkdirs() }
        val marker = File(noBackup, names.backfillMarkerName).apply { writeText("done") }
        val cache = File(context.cacheDir, "keep.tmp").apply { writeText("x") }

        AndroidLocalDataWiper.forSlot(context, names, wipeSharedCaches = false).wipeFiles()

        assertFalse(db.exists())
        assertFalse(objects.exists())
        assertFalse(marker.exists())
        assertEquals(listOf(names.syncStateFileName), deleted)
        assertTrue(cache.exists())
    }

    @Test
    fun `KO-12 forSlot deletes the profile picture files of the slot with their temporary files and leaves other slots alone`() {
        val databases = File(dir, "databases").apply { mkdirs() }
        val noBackup = File(dir, "nobackup").apply { mkdirs() }
        val base = slotContext(databases, noBackup, mutableListOf())
        val context = object : ContextWrapper(base) {
            override fun getDatabasePath(name: String): File = File(databases, name)

            override fun getNoBackupFilesDir(): File = noBackup

            override fun getCacheDir(): File = File(dir, "cache").apply { mkdirs() }

            override fun getFilesDir(): File = File(dir, "files").apply { mkdirs() }

            override fun deleteSharedPreferences(name: String): Boolean = true
        }
        val names = de.lulurobb.nckalender.platform.account.AccountSlotNames.of(2)
        val own = listOf("a2_avatar.png", "a2_avatar.json", "a2_avatar.png.tmp", "a2_avatar.json.tmp").map { File(noBackup, it).apply { writeText("x") } }
        val others = listOf("a1_avatar.png", "a1_avatar.json", "a22_avatar.png", "a12_avatar.json.tmp").map { File(noBackup, it).apply { writeText("x") } }

        AndroidLocalDataWiper.forSlot(context, names, wipeSharedCaches = false).wipeFiles()
        AndroidLocalDataWiper.forSlot(context, names, wipeSharedCaches = false).wipeFiles()

        assertTrue(own.none { it.exists() }, "a profile picture file of the slot is left")
        assertTrue(others.all { it.exists() }, "the files of another slot were touched")
    }

    @Test
    fun `KO-12 a profile picture file that cannot be deleted is reported`() {
        val stuck = File(dir, "a3_avatar.png").apply { mkdirs() }
        File(stuck, "child").writeText("x")

        assertFailsWith<IOException> { AndroidLocalDataWiper.deleteFiles(listOf(stuck)) }
    }
}
