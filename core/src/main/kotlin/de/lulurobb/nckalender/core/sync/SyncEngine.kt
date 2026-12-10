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
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * One sync run (SY-01, SY-02, SY-03, SY-07, KO-04, docs/architektur.md 7.5): precondition, calendar list, upload (the seam
 * [UploadPhase], [QueueUploader]), download per calendar, wrap-up. Use it through the `SyncCoordinator`, which makes sure that
 * only one run is active (7.9); the engine itself is not re-entrant.
 *
 * **Failure levels (7.8).** A run level failure (offline, certificate, 401, 429, 503, an unreadable answer) ends the run: nothing
 * more is asked, the objects applied so far stay. A calendar level failure (a 403, a 404 or a 5xx other than 503 on one
 * calendar, an object that cannot be fetched) lets the other calendars go on and makes the run PARTIAL; a failed calendar is
 * then left alone by background runs for six hours and tried at once by a manual run (M4). Applying is idempotent: when a run
 * ends early the next one asks for the same range again, because a calendar's token only advances after all its changes were
 * applied.
 *
 * **Credentials (KO-03, KO-04).** They come only from [AuthRejectionHandler.credentialsForRun]. `null` means no usable
 * account and nothing is done and written; [CredentialsUnavailableException] means "try later": nothing is changed. A 401 is
 * reported with [AuthRejectionHandler.authenticationRejected]; after a wipe the engine does not touch the database again.
 *
 * Offline (no network known to the [connectivity]) and unreachable server end the run quietly as OFFLINE: the state is
 * written (`offline = 1`), the earlier problem and upload state stay (SY-07, m8).
 *
 * **Reminders (M3).** Everything a run wrote is reported to the [reminders] when the run ends, however it ends (finished,
 * failed, cancelled), except after a wipe closed the database.
 *
 * @param uploads step 3 of 7.5; the default uploads nothing, the final wiring passes a [QueueUploader].
 * @param changeNotifier ER-08: shows the notifications for changes of others in shared calendars; null switches the feature off.
 * @param appVersion the version of the app; when it differs from the one [versionStore] remembers, every calendar gets one
 * full comparison (a parser fix can pick up objects that were unreadable before, M5). Null switches that off.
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
    private val appVersion: String? = null,
    private val versionStore: SyncVersionStore = InMemorySyncVersionStore(),
    changeNotifier: ChangeNotifier? = null,
) {
    private val reportIds = AtomicLong(0)
    private val list = CalendarListSync(store, accounts, time)
    private val downloader = CalendarDownloader(store, ObjectApplier(store, reader, time), time)
    private val changeNotifications = changeNotifier?.let(::ChangeNotificationService)

    private class FailedCalendar(val at: Instant, val problem: SyncProblem?)

    /** Calendars whose download failed, by calendar id (in memory per process, M4). */
    private val failedCalendars = ConcurrentHashMap<Long, FailedCalendar>()

    /**
     * Runs once and returns what happened. Cancellation (a logout, [SyncCoordinator.stopAndBlock]) is rethrown; whatever was
     * applied before stays and is consistent, because every change is one transaction.
     */
    suspend fun run(request: SyncRequest): SyncReport =
        withContext(store.ioDispatcher) {
            val state = RunState()
            try {
                guarded(request, state)
            } finally {
                if (!state.skipReminders) notifyReminders(state)
            }
        }

    private suspend fun guarded(request: SyncRequest, state: RunState): SyncReport {
        var credentials: Credentials? = null
        return try {
            credentials = try {
                auth.credentialsForRun()
            } catch (e: CredentialsUnavailableException) {
                return report(request, SyncOutcome.FAILED, null, state)
            }
            if (credentials == null) {
                val account = accounts.account()
                return report(request, if (account == null) SyncOutcome.NO_ACCOUNT else SyncOutcome.AUTH_INVALID, null, state)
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
                unexpected(request, e, state)
            }
        } catch (e: Exception) {
            unexpected(request, e, state)
        }
    }

    private suspend fun execute(request: SyncRequest, credentials: Credentials, state: RunState): SyncReport {
        val account = accounts.account() ?: return report(request, SyncOutcome.NO_ACCOUNT, null, state)
        if (account.state != AccountState.ACTIVE) return report(request, SyncOutcome.AUTH_INVALID, null, state)
        if (!connectivity.online.value) {
            writeState(state, offline = true, problem = null, success = false, keepProblem = true)
            return report(request, SyncOutcome.OFFLINE, null, state)
        }
        val dav = try {
            davFactory.create(account.serverUrl, credentials, interactive = request.trigger == SyncTrigger.MANUAL)
        } catch (e: IllegalArgumentException) {
            throw RunAbort(RemoteFailure.Protocol("invalid-request"))
        }
        val current = list.refreshPrincipalIfDue(dav, account, request.trigger, state)
        val remote = list.sync(dav, current, state)
        forceFullAfterUpdate()

        // Step 3 of 7.5: upload in queue order. It runs after the list (so revoked rights are known) and before the download;
        // an upload problem ends only the upload phase. An exception of the upload must not stop the download (m7).
        val upload = try {
            uploads.upload(UploadContext(dav, current, request.trigger))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RunAbort) {
            throw e
        } catch (e: Exception) {
            state.partial(SyncProblem.PROTOCOL)
            state.lastUploadFailed = true
            null
        }
        if (upload != null) {
            state.uploaded += upload.uploaded
            state.newConflicts += upload.newConflicts
            state.newRejected += upload.newRejected
            state.lastUploadFailed = upload.lastUploadFailed
            state.changed.addAll(upload.changed)
            state.calendarsReset += upload.calendarsReset
            upload.abort?.let { throw RunAbort(it) }
            if (upload.problem != null) state.partial(upload.problem)
            if (upload.newRejected > 0) state.partial(null)
        }

        downloadAll(dav, remote, request, state)
        notifyChanges(dav, state, account.userId)

        val problem = if (state.partial) state.problem else null
        writeState(state, offline = false, problem = problem, success = true)
        return report(request, if (state.partial) SyncOutcome.PARTIAL else SyncOutcome.SUCCESS, problem, state)
    }

    /** ER-08, ER-09: notifications for what others changed. Never fails the run; the author lookup is one extra call only if something was detected. */
    private suspend fun notifyChanges(dav: DavClient, state: RunState, ownUserId: String?) {
        val service = changeNotifications ?: return
        val batches = state.calendarChanges.toList()
        state.calendarChanges.clear()
        try {
            service.process(dav, batches, ownUserId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The notification could not be built or shown: the sync result does not depend on it.
        }
    }

    /** A new app version gives every calendar one full comparison (M5). Done once per version, the flags live in the database. */
    private fun forceFullAfterUpdate() {
        val version = appVersion ?: return
        if (versionStore.lastSeen() == version) return
        store.transaction<Unit> {
            for (calendar in store.database.calendarQueries.selectAllCalendars().executeAsList()) {
                store.database.calendarQueries.updateCalendarForceFullSync(true, calendar.id)
            }
        }
        versionStore.remember(version)
    }

    private suspend fun downloadAll(dav: DavClient, remote: Map<String, RemoteCalendar>, request: SyncRequest, state: RunState) {
        for (local in store.database.calendarQueries.selectSyncableCalendars().executeAsList()) {
            val server = remote[local.href] ?: continue
            val failed = failedCalendars[local.id]
            val now = time.now()
            if (failed != null && request.trigger != SyncTrigger.MANUAL && Duration.between(failed.at, now) < SyncPolicy.CALENDAR_BACKOFF) {
                state.partial(failed.problem)
                continue
            }
            try {
                downloader.download(dav, local, server, state)
                failedCalendars.remove(local.id)
            } catch (abort: RunAbort) {
                if (abort.failure.endsRun()) throw abort
                val problem = abort.failure.toProblem()
                failedCalendars[local.id] = FailedCalendar(now, problem)
                state.partial(problem)
            }
        }
    }

    // ---- wrap-up ----

    private suspend fun abortResult(request: SyncRequest, failure: RemoteFailure, credentials: Credentials?, state: RunState): SyncReport {
        if (failure == RemoteFailure.AuthInvalid && credentials != null) return authRejected(request, credentials, state)
        return when (failure) {
            RemoteFailure.Unreachable -> {
                writeState(state, offline = true, problem = null, success = false, keepProblem = true)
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
            AuthRejectionOutcome.WIPED, AuthRejectionOutcome.WIPE_INCOMPLETE, AuthRejectionOutcome.NO_ACCOUNT -> {
                state.skipReminders = true
                report(request, SyncOutcome.NO_ACCOUNT, null, state)
            }
            AuthRejectionOutcome.MARKED_INVALID -> {
                writeState(state, offline = false, problem = SyncProblem.AUTH_INVALID, success = false)
                report(request, SyncOutcome.AUTH_INVALID, SyncProblem.AUTH_INVALID, state)
            }
            // Someone else handled the 401, or the credentials cannot be read now: nothing is decided, try again later (m17).
            AuthRejectionOutcome.ALREADY_HANDLED, AuthRejectionOutcome.NOT_INVALID, AuthRejectionOutcome.TRY_LATER ->
                report(request, SyncOutcome.FAILED, null, state)
        }
    }

    /**
     * An error nobody planned for. A local storage failure (disk full, a broken database) or any other internal error must not be
     * silent (m6): the run is FAILED with a problem that the sync details show, if the database still accepts the write. There is no
     * dedicated problem value for local failures yet, so STORAGE_FULL stands for storage trouble and PROTOCOL for the rest.
     */
    private fun unexpected(request: SyncRequest, error: Exception, state: RunState): SyncReport {
        val problem = if (looksLikeStorageFailure(error)) SyncProblem.STORAGE_FULL else SyncProblem.PROTOCOL
        try {
            writeState(state, offline = false, problem = problem, success = false)
        } catch (_: Exception) {
            // The database is closed or full: nothing more can be written.
        }
        return report(request, SyncOutcome.FAILED, problem, state)
    }

    private fun looksLikeStorageFailure(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(6).any {
            val name = it.javaClass.name
            name.contains("SQL") || name.contains("Sqlite", ignoreCase = true) || name.contains("Full") || it is java.io.IOException
        }

    /**
     * `sync_state` (SY-09): the attempt always, the success time only for a run that was not aborted (7.5 step 5). The upload
     * state of an earlier run stays if this run attempted no upload; with [keepProblem] (an offline run) so does the problem.
     */
    private fun writeState(state: RunState, offline: Boolean, problem: SyncProblem?, success: Boolean, keepProblem: Boolean = false) {
        store.transaction<Unit> {
            val queries = store.database.syncStateQueries
            val previous = queries.selectSyncState().executeAsOneOrNull()
            val now = time.now().toEpochMilli()
            val effective = if (keepProblem) previous?.problem else problem?.name
            val since = when {
                effective == null -> null
                previous?.problem == effective -> previous.problem_since ?: now
                else -> now
            }
            val uploadFailed = state.lastUploadFailed ?: previous?.last_upload_failed ?: false
            queries.recordSyncAttempt(now, offline, uploadFailed, effective, since)
            if (success) queries.recordSyncSuccess(now)
        }
    }

    private fun notifyReminders(state: RunState) {
        try {
            if (state.calendarsRemoved > 0 || state.calendarsReset > 0) reminders.allChanged()
            if (state.changed.isNotEmpty()) reminders.objectsChanged(state.changed.toList())
        } catch (_: Exception) {
            // The reminder planning failed or the database is closed: it catches up at the next start (8.9).
        } finally {
            state.changed.clear()
            state.calendarsRemoved = 0
            state.calendarsReset = 0
        }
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
