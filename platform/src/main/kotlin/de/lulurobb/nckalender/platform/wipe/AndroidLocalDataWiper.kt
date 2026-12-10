package de.lulurobb.nckalender.platform.wipe

import android.content.Context
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.store.DATABASE_NAME
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * [LocalDataWiper] (KO-06, 7.11 step 5): deletes the database files (`nckalender.db` with `-wal`, `-shm` and
 * `-journal`), the `objects/` folder, and the caches of the app (`cacheDir`, which holds the downloaded update in
 * `updates/`), and the map cache (`filesDir/mbgl-offline.db` with `-journal`, `-wal`, `-shm`, TE-03), which holds the tiles and
 * styles the map library fetched. It does NOT touch the credentials, the pending login or the device settings: the teardown clears the
 * secrets itself as its last step, and the settings stay (7.11 step 6).
 *
 * It runs after the database was closed and never opens it again. Idempotent: files that do not exist are fine. Every
 * deletion is verified; every step is tried even if an earlier one failed, and the first failure is thrown at the end
 * (the others attached as suppressed) so the teardown keeps its marker and runs again at the next start.
 */
class AndroidLocalDataWiper internal constructor(
    private val steps: List<() -> Unit>,
) : LocalDataWiper {

    /**
     * The wiper of the app. The parameters only differ from the defaults in device tests, which must not delete the real
     * database.
     */
    constructor(
        context: Context,
        databaseName: String = DATABASE_NAME,
        objectsDirectory: File = File(context.noBackupFilesDir, OBJECTS_DIRECTORY),
        cacheDirectory: File = context.cacheDir,
        filesDirectory: File = context.filesDir,
    ) : this(
        steps = listOf(
            { deleteFiles(databaseFiles(context.getDatabasePath(databaseName))) },
            { deleteTree(objectsDirectory) },
            { clearDirectory(cacheDirectory) },
            { deleteFiles(databaseFiles(File(filesDirectory, MAP_CACHE_FILE))) },
        ),
    )

    override fun wipeFiles() {
        var failure: Throwable? = null
        for (step in steps) {
            try {
                step()
            } catch (e: Exception) {
                if (failure == null) failure = e else failure.addSuppressed(e)
            }
        }
        failure?.let { throw it }
    }

    internal companion object {
        /** Folder of large objects in `noBackupFilesDir` (5.2). */
        const val OBJECTS_DIRECTORY = "objects"

        /** The ambient cache of the map library in `filesDir` (TE-03); its side files are named like those of a database. */
        const val MAP_CACHE_FILE = "mbgl-offline.db"

        /** The database file and its side files (write-ahead log, shared memory, rollback journal). */
        fun databaseFiles(database: File): List<File> =
            listOf(database) + listOf("-wal", "-shm", "-journal").map { File(database.path + it) }

        /** Deletes each file and verifies that it is gone; all are tried, the first failure is thrown. */
        fun deleteFiles(files: List<File>) {
            var failure: IOException? = null
            for (file in files) {
                try {
                    Files.deleteIfExists(file.toPath())
                    if (file.exists()) throw IOException("File ${file.name} was not deleted")
                } catch (e: IOException) {
                    if (failure == null) failure = e else failure.addSuppressed(e)
                }
            }
            failure?.let { throw it }
        }

        /** Deletes [directory] with everything in it and verifies it; fine if it does not exist. */
        fun deleteTree(directory: File) {
            if (directory.exists() && !directory.deleteRecursively() && directory.exists()) {
                throw IOException("Folder ${directory.name} was not deleted")
            }
        }

        /** Deletes everything inside [directory] but keeps the folder itself (the system owns the cache folder). */
        fun clearDirectory(directory: File) {
            val children = directory.listFiles() ?: return
            var failure: IOException? = null
            for (child in children) {
                try {
                    deleteTree(child)
                    if (child.exists()) throw IOException("${child.name} was not deleted")
                } catch (e: IOException) {
                    if (failure == null) failure = e else failure.addSuppressed(e)
                }
            }
            failure?.let { throw it }
        }
    }
}
