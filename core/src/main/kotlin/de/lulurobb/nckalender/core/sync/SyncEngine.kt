package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * One sync run (SY-01, SY-02, SY-03, SY-07, KO-04, docs/architektur.md 7.5): precondition, calendar list, upload (the seam
 * [UploadPhase], AP-13b), download per calendar, wrap-up. Use it through the `SyncCoordinator`, which makes sure that only
 * one run is active (7.9); the engine itself is not re-entrant.
 *
 * **Failure levels (7.8).** A run level failure (offline, certificate, 401, 429, a 5xx) ends the run: nothing more is asked,
 * the objects applied so far stay. A calendar level failure (a 403 or a protocol error on one calendar, an object that
 * cannot be fetched) lets the other calendars go on and makes the run PARTIAL. Applying is idempotent: when a run ends early the
 * next one asks for the same range again, because a calendar's token only advances after all its changes were applied.
 *
 * **Credentials (KO-03, KO-04).** They come only from [AuthRejectionHandler.credentialsForRun]. `null` means no usable
 * account and nothing is done and written; [CredentialsUnavailableException] means "try later": nothing is changed. A 401 is
 * reported with [AuthRejectionHandler.authenticationRejected]; after a wipe the engine does not touch the database again.
 *
 * Offline (no network known to the [connectivity]) and unreachable server end the run quietly as OFFLINE: the state is
 * written (`offline = 1`), no problem is raised (SY-07).
 *
 * @param uploads step 3 of 7.5, left to AP-13b; the default uploads nothing.
 */
class SyncEngine(
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val auth: AuthRejectionHandler,
    private val davFactory: DavClientFactory,
    reader: EventReader,
    private val reminders: ReminderRefresher,
    private val connectivity: ConnectivityMonitor,
    private val time: TimeSource,
    private val uploads: UploadPhase = UploadPhase.None,
) {
    private val reportIds = AtomicLong(0)
    private val list = CalendarListSync(store, accounts, time)
    private val downloader = CalendarDownloader(store, ObjectApplier(store, reader, time), time)

    /**
     * Runs once and returns what happened. Cancellation (a logout, [SyncCoordinator.stopAndBlock]) is rethrown; whatever was
     * applied before stays and is consistent, because every change is one transaction.
     */
    suspend fun run(request: SyncRequest): SyncReport =
        withContext(store.ioDispatcher) {
            val state = RunState()
            var credentials: Credentials? = null
            val result = try {
                credentials = try {
                    auth.credentialsForRun()
                } catch (e: CredentialsUnavailableException) {
                    return@withContext report(request, SyncOutcome.FAILED, null, state)
                }
                if (credentials == null) {
                    val account = accounts.account()
                    val outcome = if (account == null) SyncOutcome.NO_ACCOUNT else SyncOutcome.AUTH_INVALID
                    return@withContext report(request, outcome, null, state)
                }
                execute(request, credentials, state)
            } catch (e: CancellationException) {
                throw e
            } catch (abort: RunAbort) {
                try {
                    abortResult(request, abort.failure, credentials, state)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    report(request, SyncOutcome.FAILED, null, state)
                }
            } catch (e: Exception) {
                // An unexpected error (for example the database was closed by a teardown): end quietly, write nothing.
                return@withContext report(request, SyncOutcome.FAILED, null, state)
            }
            result
        }

    private suspend fun execute(request: SyncRequest, credentials: Credentials, state: RunState): SyncReport {
        val account = accounts.account() ?: return report(request, SyncOutcome.NO_ACCOUNT, null, state)
        if (account.state != AccountState.ACTIVE) return report(request, SyncOutcome.AUTH_INVALID, null, state)
        if (!connectivity.online.value) {
            writeState(state, offline = true, problem = null, success = false)
            return report(request, SyncOutcome.OFFLINE, null, state)
        }
        val dav = try {
            davFactory.create(account.serverUrl, credentials, interactive = request.trigger == SyncTrigger.MANUAL)
        } catch (e: IllegalArgumentException) {
            throw RunAbort(RemoteFailure.Protocol("invalid-request"))
        }
        val current = list.refreshPrincipalIfDue(dav, account, request.trigger)
        val remote = list.sync(dav, current, state)

        // Step 3 of 7.5 (upload in queue order) is the seam of AP-13b. It runs after the list (so revoked rights are known) and
        // before the download; an upload problem ends only the upload phase.
        val upload = uploads.upload(UploadContext(dav, current, request.trigger))
        state.uploaded += upload.uploaded
        state.newConflicts += upload.newConflicts
        state.newRejected += upload.newRejected
        state.lastUploadFailed = upload.lastUploadFailed
        upload.abort?.let { throw RunAbort(it) }
        if (upload.problem != null) state.partial(upload.problem)
        if (upload.newRejected > 0) state.partial(null)

        downloadAll(dav, remote, state)

        val problem = if (state.partial) state.problem else null
        writeState(state, offline = false, problem = problem, success = true)
        notifyReminders(state)
        return report(request, if (state.partial) SyncOutcome.PARTIAL else SyncOutcome.SUCCESS, problem, state)
    }

    private suspend fun downloadAll(dav: DavClient, remote: Map<String, RemoteCalendar>, state: RunState) {
        for (local in store.database.calendarQueries.selectSyncableCalendars().executeAsList()) {
            val server = remote[local.href] ?: continue
            try {
                downloader.download(dav, local, server, state)
            } catch (abort: RunAbort) {
                if (abort.failure.endsRun()) throw abort
                if (abort.failure == RemoteFailure.NotFound) {
                    // 404 on the collection counts like "missing from the list" (7.5 step 2, 7.8).
                    store.database.calendarQueries.incrementMissingCount(local.id)
                }
                state.partial(abort.failure.toProblem())
            }
        }
    }

    // ---- wrap-up ----

    private suspend fun abortResult(request: SyncRequest, failure: RemoteFailure, credentials: Credentials?, state: RunState): SyncReport {
        if (failure == RemoteFailure.AuthInvalid && credentials != null) return authRejected(request, credentials, state)
        notifyReminders(state)
        return when (failure) {
            RemoteFailure.Unreachable -> {
                writeState(state, offline = true, problem = null, success = false)
                report(request, SyncOutcome.OFFLINE, null, state)
            }
            else -> {
                val problem = failure.toProblem()
                writeState(state, offline = false, problem = problem, success = false)
                report(request, SyncOutcome.FAILED, problem, state)
            }
        }
    }

    private suspend fun authRejected(request: SyncRequest, credentials: Credentials, state: RunState): SyncReport {
        return when (auth.authenticationRejected(credentials)) {
            // The database is closed and must not be touched again (B1).
            AuthRejectionOutcome.WIPED, AuthRejectionOutcome.WIPE_INCOMPLETE, AuthRejectionOutcome.NO_ACCOUNT ->
                report(request, SyncOutcome.NO_ACCOUNT, null, state)
            AuthRejectionOutcome.MARKED_INVALID -> {
                notifyReminders(state)
                writeState(state, offline = false, problem = SyncProblem.AUTH_INVALID, success = false)
                report(request, SyncOutcome.AUTH_INVALID, SyncProblem.AUTH_INVALID, state)
            }
            AuthRejectionOutcome.ALREADY_HANDLED, AuthRejectionOutcome.NOT_INVALID ->
                report(request, SyncOutcome.AUTH_INVALID, null, state)
            AuthRejectionOutcome.TRY_LATER -> report(request, SyncOutcome.FAILED, null, state)
        }
    }

    /** `sync_state` (SY-09): the attempt always, the success time only for a run that was not aborted (7.5 step 5). */
    private fun writeState(state: RunState, offline: Boolean, problem: SyncProblem?, success: Boolean) {
        store.transaction {
            val queries = store.database.syncStateQueries
            val previous = queries.selectSyncState().executeAsOneOrNull()
            val now = time.now().toEpochMilli()
            val since = when {
                problem == null -> null
                previous?.problem == problem.name -> previous.problem_since ?: now
                else -> now
            }
            queries.recordSyncAttempt(now, offline, state.lastUploadFailed, problem?.name, since)
            if (success) queries.recordSyncSuccess(now)
        }
    }

    private fun notifyReminders(state: RunState) {
        if (state.calendarsRemoved > 0 || state.calendarsReset > 0) reminders.allChanged()
        if (state.changed.isNotEmpty()) reminders.objectsChanged(state.changed.toList())
        state.changed.clear()
        state.calendarsRemoved = 0
        state.calendarsReset = 0
    }

    private fun report(request: SyncRequest, outcome: SyncOutcome, problem: SyncProblem?, state: RunState): SyncReport =
        SyncReport(
            id = reportIds.incrementAndGet(),
            trigger = request.trigger,
            finishedAt = time.now(),
            outcome = outcome,
            problem = problem,
            uploaded = state.uploaded,
            downloaded = state.downloaded,
            newConflicts = state.newConflicts,
            newRejected = state.newRejected,
        )
}
