package de.lulurobb.nckalender.core.account

/**
 * Port that removes everything stored on the device files-wise when the account goes (KO-06, 7.11 step 5, 7.2 remote
 * wipe). `:platform` implements it; the teardown calls it after the database was closed.
 *
 * [wipeFiles] must remove: the database files (`nckalender.db` with `-wal`, `-shm` and `-journal`), the `objects/`
 * folder with the large object files, the downloaded update files and the caches of the app (`cacheDir/updates`, other
 * caches). It must NOT clear the credentials or the pending login: the teardown does that itself, as its last steps, so
 * that a teardown interrupted before can be finished with the credentials still present. The device settings
 * stay (7.11 step 6, 14.1 Nr. 12).
 *
 * The call is idempotent (files that do not exist are fine) and it must throw when something could not be deleted, so
 * that the teardown keeps its marker and is run again at the next start. It must not touch the database: it was closed
 * before and nothing may reopen it (see [DatabaseCloser]); in particular it must not make database observers run their
 * queries again.
 */
interface LocalDataWiper {
    /** Deletes the files, see the class description. Does nothing for files that do not exist. */
    fun wipeFiles()
}

/** Wipes nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpLocalDataWiper : LocalDataWiper {
    override fun wipeFiles() = Unit
}
