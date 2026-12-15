package de.lulurobb.nckalender.platform.wipe

import android.content.Context
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.platform.account.SlotNames
import de.lulurobb.nckalender.store.DATABASE_NAME
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * [LocalDataWiper] (KO-06, 7.11 step 5): deletes the database files (with `-wal`, `-shm` and `-journal`), the objects
 * folder, and the caches of the app (`cacheDir`, which holds the downloaded update in `updates/`), and the map cache
 * (`filesDir/mbgl-offline.db` with `-journal`, `-wal`, `-shm`, TE-03), which holds the tiles and styles the map library
 * fetched. For an account slot (architektur 16.2, [forSlot]) it also deletes the sync state preferences, the marker file
 * of the event colour backfill and the profile picture files (picture and metadata with their `.tmp` files, KO-12) of that slot. The default names are those of the single-account version (KO-11). It does NOT
 * touch the credentials, the pending login or the device settings: the teardown clears the secrets itself as its last step,
 * and the settings stay (7.11 step 6).
 *
 * The caches are shared by all accounts: a wiper for an account that is not the one in use (orphan sweep, logout of an
 * inactive account) is built with `wipeSharedCaches = false` and leaves them alone.
 *
 * It runs after the database was closed and never opens it again. Idempotent: files that do not exist are fine. Every
 * deletion is verified; every step is tried even if an earlier one failed, and the first failure is thrown at the end
 * (the others attached as suppressed) so the teardown keeps its marker and runs again at the next start.
 */
class AndroidLocalDataWiper internal constructor(
    private val steps: List<() -> Unit>,
) : LocalDataWiper {

    /**
     * The wiper of one database. With the defaults it is the wiper of the single-account version (old names, no sync state,
     * no marker); [forSlot] builds the one of an account slot. [syncStatePreferences] is the name of the preferences file of
     * the sync state and [markerFile] the marker of the event colour backfill; both are deleted when given. [slotFiles] are
     * further single files of the slot (the profile picture files), deleted like the marker.
     * [wipeSharedCaches] false leaves the update cache and the map cache alone.
     */
    constructor(
        context: Context,
        databaseName: String = DATABASE_NAME,
        objectsDirectory: File = File(context.noBackupFilesDir, OBJECTS_DIRECTORY),
        cacheDirectory: File = context.cacheDir,
        filesDirectory: File = context.filesDir,
        syncStatePreferences: String? = null,
        markerFile: File? = null,
        slotFiles: List<File> = emptyList(),
        wipeSharedCaches: Boolean = true,
    ) : this(
        steps = buildList {
            add { deleteFiles(databaseFiles(context.getDatabasePath(databaseName))) }
            add { deleteTree(objectsDirectory) }
            if (syncStatePreferences != null) add { deletePreferences(context, syncStatePreferences) }
            if (markerFile != null) add { deleteFiles(listOf(markerFile)) }
            if (slotFiles.isNotEmpty()) add { deleteFiles(slotFiles) }
            if (wipeSharedCaches) {
                add { clearDirectory(cacheDirectory) }
                add { deleteFiles(databaseFiles(File(filesDirectory, MAP_CACHE_FILE))) }
            }
        },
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
        /** The wiper of the account slot [names] (architektur 16.2): its database, objects, sync state, marker and profile picture files, and optionally the shared caches. */
        fun forSlot(context: Context, names: SlotNames, wipeSharedCaches: Boolean = true): AndroidLocalDataWiper =
            AndroidLocalDataWiper(
                context = context,
                databaseName = names.databaseName,
                objectsDirectory = File(context.noBackupFilesDir, names.objectsDirectoryName),
                syncStatePreferences = names.syncStateFileName,
                markerFile = File(context.noBackupFilesDir, names.backfillMarkerName),
                slotFiles = avatarFiles(context.noBackupFilesDir, names),
                wipeSharedCaches = wipeSharedCaches,
            )

        /** The profile picture and metadata files of the slot [names] with the temporary files of an interrupted write (KO-12). */
        fun avatarFiles(directory: File, names: SlotNames): List<File> =
            listOf(names.avatarImageName, names.avatarMetaName).flatMap { listOf(File(directory, it), File(directory, "$it.tmp")) }

        /** Deletes the preferences file [name] (also the copy in memory) and fails when it is still there. */
        fun deletePreferences(context: Context, name: String) {
            if (!context.deleteSharedPreferences(name)) throw IOException("Preferences $name were not deleted")
        }

        /** Folder of large objects in `noBackupFilesDir` (5.2); the name of the single-account version. */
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
