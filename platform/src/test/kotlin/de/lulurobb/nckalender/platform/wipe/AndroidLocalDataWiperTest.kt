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
}
