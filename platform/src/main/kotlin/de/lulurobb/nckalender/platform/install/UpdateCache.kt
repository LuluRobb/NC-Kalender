package de.lulurobb.nckalender.platform.install

import android.content.Context
import java.io.File

/** The folder of the downloaded update (10.3) and its cleanup. */
object UpdateCache {
    /** `cacheDir/updates`, where the update download puts `update.apk`. */
    fun directory(context: Context): File = File(context.cacheDir, "updates")

    /**
     * Deletes leftover update files of an earlier run (a finished, failed or interrupted update). Best effort: returns
     * true when nothing is left, never throws. The start-up sequence calls it once, before an update can start.
     */
    fun cleanUp(context: Context): Boolean = cleanUp(directory(context))

    internal fun cleanUp(directory: File): Boolean = try {
        !directory.exists() || directory.deleteRecursively() || !directory.exists()
    } catch (_: SecurityException) {
        false
    }
}
