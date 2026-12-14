package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 *   was not reachable; the local data is gone in any case, and the setting `revokeFailedNoticePending` is set so the
 *   setup screen tells the user once that the device entry can be removed in the Nextcloud security settings.
 */
data class LogoutResult(val appPasswordRevoked: Boolean)

/**
 * A logout or wipe removed what it could, but a step failed. The marker stays; the rest is finished at the next start. The text
 * carries no content (SE-02). [markerFailed]: the marker itself could not be written and nothing was changed at all (the account
 * is as it was, there is nothing to finish at the next start).
 */
class TeardownIncompleteException(cause: Throwable?, val markerFailed: Boolean = false) : IllegalStateException("The account teardown is incomplete", cause)

/**
 * Logout (KO-06, 7.11): warns with the number of changes that were not uploaded, then removes the account and all local
 * data of the app through [AccountTeardown]. Device settings stay (7.11 step 6, 14.1 Nr. 12).
 *
 * Contract (B1): after [logout] returned, the database is closed and the Android side must restart the app process
 * (the UI shows the setup again after the restart). [logout] throws [TeardownIncompleteException] when a step failed;
 * the database is closed in that case too, the marker stays, the restart finishes the work at the next start, and
 * [logout] may be called again.
 *
 * [logout] is serialised (a double tap runs it once), runs on [ioDispatcher], cannot be cancelled by the caller, stops a
 * running setup flow first, and works even when the account or the credentials cannot be read.
 */
class LogoutService(
    private val remote: AccountRemote,
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val credentials: CredentialStore,
    private val teardown: AccountTeardown,
    private val settings: SettingsService,
    private val setupFlow: SetupFlow? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val revokeTimeout: Duration = Duration.ofSeconds(5),
) {
    private val mutex = Mutex()
    private var finished: LogoutResult? = null

    /**
     * The numbers for the warning dialog (7.11 step 1); the dialog is shown when [PendingChanges.total] is above 0.
     * After a teardown closed the database the answer is zero (no database access).
     */
    suspend fun pendingChangesForLogout(): PendingChanges {
        if (teardown.databaseClosed) return PendingChanges(0, 0, 0)
        return withContext(store.ioDispatcher) {
            val unsynced = store.database.calendarObjectQueries.unsyncedCount().executeAsOne().toInt()
            val rejected = store.database.calendarObjectQueries.rejectedCount().executeAsOne().toInt()
            val conflicts = store.database.conflictQueries.conflictCount().executeAsOne().toInt()
            PendingChanges(waiting = (unsynced - rejected - conflicts).coerceAtLeast(0), rejected = rejected, conflicts = conflicts)
        }
    }

    /**
     * 7.11 steps 2 to 5: stops the setup flow and a running sync (inside a timeout), revokes the app password if the
     * server answers within 5 seconds (the result does not matter, a failure sets the notice flag), removes alarm and
     * notifications, closes the database, deletes the files, the running login and the credentials. Runs once the user
     * confirmed; no further question.
     * @throws TeardownIncompleteException when a step failed (see the class description).
     */
    suspend fun logout(): LogoutResult =
        withContext(NonCancellable + ioDispatcher) {
            mutex.withLock {
                finished?.let { return@withLock it }
                try {
                    setupFlow?.abortForTeardown()
                } catch (e: Exception) {
                    // the flow only stops, a failure here must not keep the user logged in
                }
                val account = guarded { if (teardown.databaseClosed) null else accounts.account() }
                val creds = guarded { credentials.load() }
                var revoked = false
                val report = teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true) {
                    revoked = revoke(account?.serverUrl, creds)
                    if (!revoked && (account != null || creds != null)) settings.setRevokeFailedNoticePending(true)
                }
                if (!report.complete) throw TeardownIncompleteException(report.failure, report.markerFailed)
                LogoutResult(revoked).also { finished = it }
            }
        }

    private inline fun <T> guarded(block: () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    private suspend fun revoke(accountServer: String?, creds: Credentials?): Boolean {
        if (creds == null) return false
        // The app password goes only to the server it belongs to (7.12).
        if (accountServer != null && accountServer != creds.server) return false
        return withTimeoutOrNull(revokeTimeout.toMillis()) {
            try {
                remote.appPassword(creds.server, creds).revoke() is DavResult.Ok
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        } ?: false
    }
}
