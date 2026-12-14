package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import de.lulurobb.nckalender.core.reminder.ReminderNotifier
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** Why the account data goes. Only a remote wipe is reported to the server afterwards. */
enum class TeardownKind { LOGOUT, REMOTE_WIPE }

/**
 * What a teardown run achieved. [complete] means every step succeeded and the marker is removed. Otherwise the marker
 * stays and [AccountTeardown.completePendingTeardown] finishes the work at the next start (or on a second call).
 * [failure] is the first exception of a step, for the caller to attach as a cause; its text is never shown (SE-02).
 * [markerFailed] means the [TeardownMarker] could not be written and the run ended before it changed anything: nothing was
 * stopped, revoked or erased, and no marker is pending.
 */
class TeardownReport(val complete: Boolean, val failure: Throwable?, val markerFailed: Boolean = false) {
    override fun toString(): String = "TeardownReport(complete=$complete)"
}

/** Result of [AccountTeardown.completePendingTeardown]. */
enum class PendingTeardownResult {
    /** No marker: nothing was pending, nothing was done. */
    NONE_PENDING,

    /** A pending logout or wipe was finished; the app may open a (new, empty) database now. */
    COMPLETED,

    /** A step failed again. The marker stays. The app must not open the database and should tell the user to try again. */
    STILL_INCOMPLETE,
}

/**
 * The steps that logout (7.11, KO-06, KO-10) and remote wipe (7.2) have in common: stop everything that works in the
 * background, then remove everything local of ONE account. Device settings stay (7.11 step 6). With several accounts
 * (KO-01) there is one object per account slot, built over the stores and ports of that slot.
 *
 * Order (crash consistent, every step idempotent, the whole teardown can be run again):
 *
 * 1. Persist the [TeardownMarker] of the account (the teardown entry in the account registry, which also makes another
 *    account active when this one was, KO-06). If that fails the run ends at once with an incomplete report and changes
 *    nothing else (no stop of the sync, no revoke, no erasing): a teardown without a durable marker could be left half
 *    done by a crash. For a remote wipe then set `wipeNoticePending` in the device settings
 *    (KO-09); the start-up completion sets it again, so the notice is not lost when the app dies between the two
 *    writes. Both must be written durably. A slot that has no registry entry (an account that was never mirrored, 16.12)
 *    has nothing the marker could protect: [TeardownMarker.mark] then does nothing without an error and the teardown goes on.
 * 2. Block the sync and, for a logout, stop a running run (inside a timeout); cancel the background work.
 *    A hook of the caller runs here (logout: the revoke of the app password).
 * 3. Cancel the alarm and the notifications.
 * 4. Close the database ([DatabaseCloser]); [databaseClosed] turns true before. Alarms are cancelled once more
 *    afterwards, so a reminder refresh that was in flight cannot leave one armed.
 * 5. Wipe the files ([LocalDataWiper]).
 * 6. Remote wipe only: tell the server that the data is gone (best effort, no retry once the credentials are gone).
 * 7. Delete the running login with its candidate credentials.
 * 8. Delete the credentials, LAST, and only when everything before succeeded; then complete the marker (the account
 *    leaves the registry).
 *
 * A failing step after the marker does not stop the others (except 6 and 8, which need success before), but leaves the marker and the
 * credentials, so that [completePendingTeardown] can finish the work. The whole run is shielded from cancellation of
 * the caller (also from the cancel of the very sync worker that calls it for a remote wipe) and runs on [ioDispatcher].
 * One teardown runs at a time.
 *
 * Contract (B1): once the database is closed the app process must be restarted by the Android side. Nothing here or
 * after it reads the database again.
 *
 * @param marker the durable teardown marker of this account; it also tells the kind of a teardown that must be finished.
 * @param ioDispatcher where the steps run (they do file and keystore work).
 * @param stopTimeout how long a logout waits for a running sync run to end.
 * @param confirmTimeout how long the confirmation of a remote wipe may take.
 */
class AccountTeardown(
    private val syncControl: SyncControl,
    private val syncScheduler: SyncScheduler,
    private val alarms: AlarmScheduler,
    private val notifier: ReminderNotifier,
    private val credentials: CredentialStore,
    private val pendingLogins: PendingLoginStore,
    private val databaseCloser: DatabaseCloser,
    private val wiper: LocalDataWiper,
    private val settings: SettingsService,
    private val marker: TeardownMarker,
    private val remote: AccountRemote,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val stopTimeout: Duration = Duration.ofSeconds(10),
    private val confirmTimeout: Duration = Duration.ofSeconds(5),
) {
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    /**
     * True once a teardown of this process closed the database. From then on `AccountRepository`, the setup flow, the
     * logout service and the account service do not touch the database (B1); pass `::databaseClosed` of this object to
     * `AccountRepository`. Never reset: the process is restarted.
     */
    val databaseClosed: Boolean get() = closed

    /**
     * Runs the teardown (see the class description). Returns a report, never throws for a failing step.
     *
     * @param awaitSyncRun true for a logout: a running run is cancelled and waited for. False for a wipe found by a run
     *   itself: the caller is that run, so the sync is only blocked.
     * @param wipeCredentials for [TeardownKind.REMOTE_WIPE] the credentials the server asked to wipe, used for the confirmation.
     * @param beforeErase runs after step 2, before the first erasing step (logout: revoke). Exceptions are ignored.
     */
    suspend fun run(
        kind: TeardownKind,
        awaitSyncRun: Boolean,
        wipeCredentials: Credentials? = null,
        beforeErase: suspend () -> Unit = {},
    ): TeardownReport =
        withContext(NonCancellable + ioDispatcher) {
            mutex.withLock { execute(kind, awaitSyncRun, wipeCredentials, closeDatabase = true, beforeErase = beforeErase) }
        }

    /**
     * Entry point for the app start (D): finishes a teardown that was started and not completed, from the [TeardownMarker]
     * of this account, BEFORE any database is opened. It needs only ports, no database; the database closer is not
     * called. The Android side calls it first thing, and opens the database only for [PendingTeardownResult.NONE_PENDING]
     * and [PendingTeardownResult.COMPLETED].
     *
     * The kind is read from the marker: for a remote wipe the notice flag is set again ([noteWipe]) and the confirmation
     * is sent (best effort) while the credentials still exist. For a logout that did not finish, the revoke of the app password
     * may not have happened: if credentials are still stored the notice flag for the Nextcloud security settings is set.
     * Callable again after [PendingTeardownResult.STILL_INCOMPLETE]. When the credentials are temporarily unavailable
     * ([CredentialsUnavailableException]) the local data is erased, but the confirmation, the deletion of the credentials
     * and the marker wait: the result is STILL_INCOMPLETE and the next call finishes them.
     */
    suspend fun completePendingTeardown(): PendingTeardownResult =
        withContext(NonCancellable + ioDispatcher) {
            mutex.withLock {
                val kind = marker.pendingKind() ?: return@withLock PendingTeardownResult.NONE_PENDING
                var unavailable: CredentialsUnavailableException? = null
                val stored = try {
                    credentials.load()
                } catch (e: CredentialsUnavailableException) {
                    unavailable = e
                    null
                } catch (e: Exception) {
                    null
                }
                val report = execute(
                    kind, awaitSyncRun = false, wipeCredentials = stored, closeDatabase = false, deferEnd = unavailable,
                    beforeErase = { if (kind == TeardownKind.LOGOUT && stored != null) settings.setRevokeFailedNoticePending(true) },
                )
                if (report.complete) PendingTeardownResult.COMPLETED else PendingTeardownResult.STILL_INCOMPLETE
            }
        }

    private suspend fun execute(
        kind: TeardownKind,
        awaitSyncRun: Boolean,
        wipeCredentials: Credentials?,
        closeDatabase: Boolean,
        beforeErase: suspend () -> Unit,
        deferEnd: Throwable? = null,
    ): TeardownReport {
        // deferEnd: the credentials are only temporarily unavailable. Everything is erased, but the confirmation, the
        // deletion of the credentials and the marker wait for the next try (no step is skipped for good).
        var first: Throwable? = deferEnd
        var erased = deferEnd == null

        suspend fun attempt(erasing: Boolean, step: suspend () -> Unit) {
            try {
                step()
            } catch (e: Exception) {
                val earlier = first
                if (earlier == null) first = e else earlier.addSuppressed(e)
                if (erasing) erased = false
            }
        }

        // 1. marker (idempotent, also when finishing at the start), then for a remote wipe the notice. Without a durable marker
        // nothing may be erased: a crash in the middle would leave a half deleted account that nobody finishes. So a marker that
        // cannot be written ends the run here, before any step that changes something (the account stays as it was, a remote
        // wipe is asked again at the next start while the account is invalid).
        try {
            marker.mark(kind)
        } catch (e: Exception) {
            return TeardownReport(complete = false, failure = e, markerFailed = true)
        }
        attempt(erasing = false) { noteWipe(kind) }

        // 2. stop background work, then the hook of the caller
        stopBackgroundWork(awaitSyncRun)
        try {
            beforeErase()
        } catch (e: Exception) {
            // the hook (revoke) is best effort and never stops the teardown
        }

        // 3. alarms and notifications
        attempt(erasing = true) { alarms.scheduleNext(null) }
        attempt(erasing = true) { notifier.cancelAll() }

        // 4. database, then the alarm again for a refresh that was in flight
        if (closeDatabase) {
            closed = true
            attempt(erasing = true) { databaseCloser.close() }
            attempt(erasing = true) { alarms.scheduleNext(null) }
        }

        // 5. files
        attempt(erasing = true) { wiper.wipeFiles() }

        // 6. confirmation of a remote wipe: best effort, only when the data is really gone
        if (kind == TeardownKind.REMOTE_WIPE && erased && wipeCredentials != null) confirmWipe(wipeCredentials)

        // 7. pending login with the candidate credentials
        attempt(erasing = true) { pendingLogins.clear() }

        // 8. credentials last, then the marker (the account leaves the registry)
        if (erased) {
            attempt(erasing = true) { credentials.clear() }
            if (erased) attempt(erasing = true) { marker.complete() }
        }
        return TeardownReport(complete = erased && first == null, failure = first)
    }

    /**
     * Hook for the wipe notice (KO-09): a remote wipe tells the user once that the data of an account was deleted on the
     * server's order. Called after the marker was written, by a teardown run and again by the start-up completion
     * ([completePendingTeardown]), so the notice survives a death between marker and notice. A logout sets nothing.
     */
    private fun noteWipe(kind: TeardownKind) {
        if (kind == TeardownKind.REMOTE_WIPE) settings.setWipeNoticePending(true)
    }

    private suspend fun stopBackgroundWork(awaitRun: Boolean) {
        try {
            if (awaitRun) {
                val stopped = withTimeoutOrNull(stopTimeout.toMillis()) { syncControl.stopAndBlock() }
                if (stopped == null) syncControl.block()
            } else {
                syncControl.block()
            }
        } catch (e: Exception) {
            try {
                syncControl.block()
            } catch (ignored: Exception) {
                // nothing more can be done; the data is erased anyway
            }
        }
        try {
            syncScheduler.cancelAll()
        } catch (e: Exception) {
            // best effort: a worker that starts later finds no account
        }
    }

    private suspend fun confirmWipe(creds: Credentials) {
        try {
            withTimeoutOrNull(confirmTimeout.toMillis()) {
                val result = remote.wipe().success(creds.server, creds.appPassword)
                result is DavResult.Ok
            }
        } catch (e: Exception) {
            // best effort: after the credentials are gone there is no second try
        }
    }
}
