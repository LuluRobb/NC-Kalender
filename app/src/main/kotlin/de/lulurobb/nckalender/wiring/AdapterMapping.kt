package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.core.event.ScopeIntent
import de.lulurobb.nckalender.core.sync.RejectedSummary
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.notify.OpenOccurrenceRequest
import de.lulurobb.nckalender.platform.startup.StartupState
import de.lulurobb.nckalender.state.RejectedEvent
import de.lulurobb.nckalender.state.ScopePurpose
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.transform
import java.time.LocalDate
import java.time.ZoneId

/*
 * The pure parts of the wiring (AP-21, AP-26): every decision of NcPlatformAdapter and MainActivity that does not need
 * Android or a running service, so it is tested on the JVM.
 */

/** The core's twin of [ScopePurpose] (WH-05, TE-11). */
fun ScopePurpose.toScopeIntent(): ScopeIntent = when (this) {
    ScopePurpose.EDIT -> ScopeIntent.EDIT
    ScopePurpose.DELETE -> ScopeIntent.DELETE
}

/**
 * Whether the setup flow is started when the database is open (7.2 step 4, KO-02, KO-04):
 * - no account: yes, the server entry is shown (or a login that was running before the process died goes on);
 * - a rejected account (AUTH_INVALID) only when a re-login was running: `SetupFlow.start` would otherwise begin a new
 *   re-login and open the browser at every app start; the sync hint "Anmeldung abgelehnt" is the way in instead;
 * - an active account: no, nothing to set up.
 */
fun shouldStartSetupFlow(accountState: AccountState?, loginPending: Boolean): Boolean = when (accountState) {
    null -> true
    AccountState.AUTH_INVALID -> loginPending
    else -> false
}

/** True when the network came back ([previous] offline, [online] now): the foreground asks for a sync then (SY-05). */
fun networkRegained(previous: Boolean?, online: Boolean): Boolean = previous == false && online

/**
 * The occurrence a tap on a reminder notification asks for (ER-04, [NotificationContract]): null for any other intent or
 * when an extra is missing. [get] reads one extra by name.
 */
fun openOccurrenceRef(action: String?, get: (String) -> Any?): OccurrenceRef? {
    if (action != NotificationContract.ACTION_OPEN_OCCURRENCE) return null
    val request = OpenOccurrenceRequest.fromExtras(get) ?: return null
    return OccurrenceRef(ObjectId(request.objectId), request.recurrenceKey)
}

/**
 * Reports the progress of reading [this] stream into two flags (the account signal of `AppPlatform.accountLoaded`):
 * [loaded] becomes true after the first value was handed on (so the collector holds the value when the flag is seen), [failed]
 * becomes true when the stream throws or ends without any value. Cancellation sets nothing.
 */
fun <T> Flow<T>.signalLoaded(loaded: MutableStateFlow<Boolean>, failed: MutableStateFlow<Boolean>): Flow<T> =
    transform { value ->
        emit(value)
        loaded.value = true
    }.catch { e ->
        if (e is CancellationException) throw e
        failed.value = true
    }.onCompletion { cause ->
        if (cause == null && !loaded.value) failed.value = true
    }

/** What the activity shows for a start-up state (7.11, AP-26). */
enum class StartupScreen {
    /** The database is not open yet: only the window background, no setup screen flashes up. */
    LOADING,

    /** The app with its routes. */
    APP,

    /** A logout or wipe could not be finished: the screen with "Erneut versuchen". */
    TEARDOWN_INCOMPLETE,

    /** The process is being restarted: nothing. */
    NOTHING,

    /** The start-up threw (the database could not be opened): the error screen with "Erneut versuchen". */
    START_FAILED,

    /** The account data on the device was written by a newer version of the app (16.12): a hint to install the current version, no button. */
    UNSUPPORTED_VERSION,
}

/**
 * The screen for [state]. [startFailed] is true when the last `NcPlatform.start()` threw: the platform then falls back to
 * `NotStarted`, which without the flag would look like a start that has not begun yet. At `Running` the app shows only once
 * the account is read ([accountLoaded]): until then the loading screen stays, so the server entry never flashes for a logged-in
 * user; [accountFailed] (the account stream broke) shows the start-failed screen instead of the setup.
 */
fun startupScreen(
    state: StartupState,
    startFailed: Boolean = false,
    accountLoaded: Boolean = true,
    accountFailed: Boolean = false,
): StartupScreen = when (state) {
    StartupState.NotStarted -> if (startFailed) StartupScreen.START_FAILED else StartupScreen.LOADING
    StartupState.Starting -> StartupScreen.LOADING
    StartupState.Running -> when {
        accountFailed -> StartupScreen.START_FAILED
        !accountLoaded -> StartupScreen.LOADING
        else -> StartupScreen.APP
    }
    StartupState.TeardownIncomplete -> StartupScreen.TEARDOWN_INCOMPLETE
    StartupState.Restarting -> StartupScreen.NOTHING
    StartupState.UnsupportedRegistry -> StartupScreen.UNSUPPORTED_VERSION
}

/**
 * The detail of a rejected object (SY-10) when its text cannot be read as an occurrence (a rejected deletion, or no
 * occurrence in the window): title and calendar from the list, the day of the last local change as an all-day date in
 * [zone], no rights (the actions of the sync details do not need them).
 */
fun rejectedFallbackDetail(summary: RejectedSummary, zone: ZoneId): EventDetail {
    val day = summary.updatedAt.atZone(zone).toLocalDate()
    return EventDetail(
        ref = OccurrenceRef(summary.objectId, ""),
        calendarId = summary.calendarId,
        title = summary.title,
        time = EventTime.AllDay(day, day),
        description = null,
        location = null,
        reminders = emptyList(),
        recurrence = RecurrenceInfo.None,
        canEdit = false,
        canDelete = false,
        isInvitation = false,
        hasConflict = false,
        uploadRejected = true,
    )
}

/** The rejected event of the sync details: [detail] with whether the server has a version of it (an ETag, 7.7). */
fun rejectedEventOf(summary: RejectedSummary, detail: EventDetail): RejectedEvent = RejectedEvent(detail, summary.knownToServer)

/** The sync overview before the database is open: nothing to report. */
val EMPTY_SYNC_OVERVIEW = SyncOverview(
    running = false,
    offline = false,
    pendingCount = 0,
    conflictCount = 0,
    rejectedCount = 0,
    authInvalid = false,
    problem = null,
    lastSuccessAt = null,
    oldestPendingAt = null,
    lastUploadFailed = false,
)
