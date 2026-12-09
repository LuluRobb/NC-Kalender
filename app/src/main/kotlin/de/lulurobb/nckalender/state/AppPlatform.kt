package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.model.update.UpdateState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDateTime

private val ALWAYS_LOADED: StateFlow<Boolean> = MutableStateFlow(true)
private val NEVER_FAILED: StateFlow<Boolean> = MutableStateFlow(false)

/**
 * The interface between the UI and the logic layers (9.1). It uses only types of `:model` and Kotlin/Java
 * standard types, so `:app` is built and tested against [FakeAppPlatform] while the real implementation
 * (`NcPlatformAdapter`, wiring package) comes later and covers all methods. State is exposed as [StateFlow]s,
 * queries as [Flow]s, actions as functions; `suspend` functions return a result and never throw for expected
 * outcomes.
 */
interface AppPlatform {
    val account: StateFlow<AccountView?>

    /**
     * True once [account] holds the real value (the account row was read after the database opened); until then [account] is
     * null only as a neutral start value. The UI keeps its loading screen until this is true, so a logged-in user never sees
     * the server entry for a moment (7.11). Additive: a platform without a loading phase keeps the default (always true).
     */
    val accountLoaded: StateFlow<Boolean> get() = ALWAYS_LOADED

    /** True when reading the account failed for good (the stream ended with an error): the UI shows the start-failed screen. Default false. */
    val accountFailed: StateFlow<Boolean> get() = NEVER_FAILED

    val setup: StateFlow<SetupView>
    val settings: StateFlow<AppSettings>
    val calendars: StateFlow<List<CalendarInfo>>
    val syncOverview: StateFlow<SyncOverview>
    val lastSyncReport: StateFlow<SyncReport?>
    val notices: StateFlow<List<Notice>>
    val permissions: StateFlow<PermissionState>
    val update: StateFlow<UpdateState>
    val versionName: String

    // ---- Views and detail ----

    /** The occurrences that overlap [from, to) (visible period plus neighbours, 9.6). */
    fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>>

    fun eventDetail(ref: OccurrenceRef): Flow<EventDetail?>

    fun conflicts(): Flow<List<ConflictView>>

    fun rejectedEvents(): Flow<List<RejectedEvent>>

    // ---- Events (results and undo, 14.1 Nr. 6) ----

    /** Defaults for a new event (TE-15, ER-02); [start] and [end] null = from the clock and the default duration. */
    suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields

    suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields?

    /**
     * The scopes the series question offers (WH-05); [dayShift] true when a gesture moved the event to another day.
     * [purpose] tells a change from a deletion: deleting ignores the day shift, and a calendar that allows deleting but not
     * changing offers only [SeriesScope.ALL] for a deletion (a partial delete of a series is a change). Maps to
     * `EventService.allowedScopes` with its `ScopeIntent`.
     */
    suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean, purpose: ScopePurpose = ScopePurpose.EDIT): Set<SeriesScope>

    suspend fun createEvent(fields: EventFields): ChangeResult

    suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult

    suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult

    suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult

    suspend fun undo(token: UndoToken): ChangeResult

    suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice)

    suspend fun retryRejected(objectId: ObjectId)

    suspend fun takeServerVersion(objectId: ObjectId)

    // ---- Calendars ----

    fun setCalendarHidden(id: CalendarId, hidden: Boolean)

    /** [color] null removes the colour override of this device (KA-03). */
    fun setCalendarColor(id: CalendarId, color: Int?)

    // ---- Import (IM-02 to IM-05) ----

    suspend fun previewImport(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview

    suspend fun retargetImport(sessionId: Long, calendarId: CalendarId): ImportPreview

    suspend fun commitImport(sessionId: Long, calendarId: CalendarId): ImportResult

    /**
     * The user left the import screen without importing (IM-02): drops the session. Maps to `ImportService.cancel`.
     * Default: nothing (a platform that keeps no sessions needs no override).
     */
    suspend fun cancelImport(sessionId: Long) {}

    /**
     * "Zum Kalender hinzufuegen" from another app (IM-03, 10.1): the form fields for the extras of an `ACTION_INSERT` intent
     * (keys `title`, `description`, `eventLocation`, `beginTime`, `endTime`, `allDay`, `rrule`, see `InsertIntentMapper`), with the
     * calendar of TE-15 and the default reminder (ER-02). Maps to `InsertIntentMapper.map` plus `EventService.fieldsForInsert`.
     * Null: no prefill possible, the form then opens as for the plus button. Default null.
     */
    suspend fun insertPrefill(extras: Map<String, Any?>): EventFields? = null

    // ---- Sync and notices ----

    fun requestSync(trigger: SyncTrigger)

    fun markNoticeShown(id: Long)

    fun acknowledgeNotice(id: Long)

    // ---- Setup, account, settings, permissions, update ----

    /**
     * The user entered a server address on the server entry. [setup] goes on from `EnterServer`: to `EnterServer`
     * with an error (empty address, http, unreachable ...) or through `CheckingServer` to `WaitingForBrowser`,
     * then `Discovering` and `Done`. The `relogin` flag of the flow is kept in every state that has it.
     */
    fun submitServer(address: String)

    /**
     * The user leaves the running login (back on the waiting step, "Abbrechen"). Contract: [setup] returns to
     * `EnterServer` with the `relogin` flag of the cancelled flow; a re-login therefore stays `relogin = true`
     * and the account stays `AUTH_INVALID`, nothing is logged out. The UI itself decides that a cancelled
     * re-login returns to the main view (see `AppController`); the platform does not.
     */
    fun cancelLogin()

    /**
     * Starts a re-login for the rejected account (KO-04, tap on the sync hint): [setup] becomes
     * `EnterServer(prefill = account server, error = null, relogin = true)`. The account is unchanged. The real platform
     * (`SetupFlow.start(relogin = true)`) needs no input for a re-login and checks the stored address at once, so [setup]
     * may go straight to `CheckingServer` and `WaitingForBrowser(relogin = true)`.
     */
    fun startRelogin()

    /**
     * One-shot event "open this login URL in the browser now" (KO-02, 7.2 step 5). Emitted exactly once when a new
     * login was started and stored; not when a stored login is continued after a restart (the `WaitingForBrowser`
     * state still carries the URL for the "open again" button). Conflated: the last undelivered event is kept until a
     * collector takes it. Maps to `SetupFlow.openBrowser`.
     */
    val openBrowser: Flow<String>

    /**
     * True when the last login ended after the server had handed out its one-time answer, but the answer is lost or
     * could not be stored: an unused device entry may remain in the Nextcloud security settings (KO-02). Reset by the
     * next attempt. Maps to `SetupFlow.deviceEntryMayRemain`.
     */
    val deviceEntryMayRemain: StateFlow<Boolean>

    /** The app is visible: polling of a waiting login goes on (7.2 step 6). Maps to `SetupFlow.onForeground()`. */
    fun onSetupForeground()

    /** The app is not visible: polling stops, the login stays stored. Maps to `SetupFlow.onBackground()`. */
    fun onSetupBackground()

    /** Number of changes that were not uploaded yet, for the warning of the log out dialog (KO-06). */
    suspend fun pendingChangesForLogout(): Int

    /**
     * Logs out (KO-06): deletes the account and all local data. [account] becomes null and [setup] becomes
     * `EnterServer("", null, relogin = false)`.
     */
    suspend fun logout()

    /** Applies [transform] to the current settings and stores the result. */
    fun updateSettings(transform: (AppSettings) -> AppSettings)

    fun refreshPermissions()

    /**
     * The app came to the foreground (`ON_RESUME`): deliver due reminders and set the next alarm again (8.5, ER-03); the
     * network coming back while visible asks for a sync (SY-05). The caller reads the permissions separately
     * ([refreshPermissions]). Default: nothing.
     */
    fun onAppResumed() {}

    /**
     * The app became visible (`ON_START`): a sync when the last attempt is older than 5 minutes or changes wait (7.9,
     * SY-05); at a cold start once the database is open. Default: nothing.
     */
    fun onAppStarted() {}

    /** The app is no longer visible (`ON_STOP`, not for a configuration change). Default: nothing. */
    fun onAppStopped() {}

    fun checkForUpdate()

    fun startUpdate()
}

/**
 * What the series question of [AppPlatform.allowedScopes] is asked for (WH-05, TE-11): a change (form, gesture) or a
 * deletion. The app-side twin of the core's `ScopeIntent`, so the interface keeps to `:model` and standard types.
 */
enum class ScopePurpose { EDIT, DELETE }
