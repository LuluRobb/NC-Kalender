package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/**
 * Changes that are not on the server (KO-06 warning). [total] counts every object that is not in sync: waiting uploads
 * and tombstones, rejected objects (M6) and objects in conflict (SY-08).
 */
data class PendingChanges(val waiting: Int, val rejected: Int, val conflicts: Int) {
    val total: Int get() = waiting + rejected + conflicts
}

/**
 * Result of [LogoutService.logout].
 *
 * @property appPasswordRevoked the server confirmed the revoke of the app password. False is normal when the server
 *   was not reachable; the local data is gone in any case.
 */
data class LogoutResult(val appPasswordRevoked: Boolean)

/**
 * Logout (KO-06, 7.11): warns with the number of changes that were not uploaded, then removes the account and all local
 * data of the app. Device settings stay (7.11 step 6, 14.1 Nr. 12). After [logout] the UI shows the setup again.
 */
class LogoutService(
    private val remote: AccountRemote,
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val credentials: CredentialStore,
    private val teardown: AccountTeardown,
) {
    /** The numbers for the warning dialog (7.11 step 1); the dialog is shown when [PendingChanges.total] is above 0. */
    suspend fun pendingChangesForLogout(): PendingChanges =
        withContext(store.ioDispatcher) {
            val unsynced = store.database.calendarObjectQueries.unsyncedCount().executeAsOne().toInt()
            val rejected = store.database.calendarObjectQueries.rejectedCount().executeAsOne().toInt()
            val conflicts = store.database.conflictQueries.conflictCount().executeAsOne().toInt()
            PendingChanges(waiting = (unsynced - rejected - conflicts).coerceAtLeast(0), rejected = rejected, conflicts = conflicts)
        }

    /**
     * 7.11 steps 2 to 5: stops a running sync and the background work, revokes the app password if the server answers
     * within 5 seconds (the result does not matter), removes alarm and notifications, credentials, running login, closes
     * the database and deletes the files. Runs once the user confirmed; no further question.
     */
    suspend fun logout(): LogoutResult {
        val account = accounts.account()
        val creds = credentials.load()
        teardown.stopBackgroundWork(awaitRun = true)
        val base = account?.serverUrl ?: creds?.server
        val revoked = if (base != null && creds != null) revoke(base, creds) else false
        teardown.eraseLocalData()
        return LogoutResult(revoked)
    }

    private suspend fun revoke(base: String, creds: Credentials): Boolean =
        withTimeoutOrNull(REVOKE_TIMEOUT.toMillis()) {
            try {
                remote.appPassword(base, creds).revoke() is DavResult.Ok
            } catch (e: IllegalArgumentException) {
                false
            }
        } ?: false

    private companion object {
        val REVOKE_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
