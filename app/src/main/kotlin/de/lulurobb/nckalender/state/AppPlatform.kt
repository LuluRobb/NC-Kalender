package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.AttendeeSearchResult
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.place.DeviceFix
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceResult
import de.lulurobb.nckalender.model.search.SearchResult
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
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.LocalDateTime

private val ALWAYS_LOADED: StateFlow<Boolean> = MutableStateFlow(true)
private val NEVER_FAILED: StateFlow<Boolean> = MutableStateFlow(false)
private val ALWAYS_ONLINE: StateFlow<Boolean> = MutableStateFlow(true)
private val NO_ACCOUNTS: StateFlow<List<AccountListItem>> = MutableStateFlow(emptyList())
private val NO_RETURN_ACCOUNT: StateFlow<AccountListItem?> = MutableStateFlow(null)
private val NO_AVATARS: StateFlow<Map<Int, AccountAvatar>> = MutableStateFlow(emptyMap())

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

    /**
     * TE-03: true while the device has a network that can carry Internet traffic. Not the state of the sync (`syncOverview.offline` also
     * turns true when only the Nextcloud server cannot be reached, for example away from the home network): the map and the place
     * search use public services and depend on the Internet alone. Maps to `ConnectivityMonitor.online`. Additive: the default is always true.
     */
    val internetAvailable: StateFlow<Boolean> get() = ALWAYS_ONLINE
    val notices: StateFlow<List<Notice>>
    val permissions: StateFlow<PermissionState>
    val update: StateFlow<UpdateState>
    val versionName: String

    // ---- Views and detail ----

    /** The occurrences that overlap [from, to) (visible period plus neighbours, 9.6). */
    fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>>

    fun eventDetail(ref: OccurrenceRef): Flow<EventDetail?>

    /**
     * The search over all events of the visible calendars, past and future, in title, location and description (SU-01): a flow of
     * the hits for [query] ordered by start; it follows changes of the data. A query shorter than 2 characters gives no hits.
     * Maps to `EventSearch.search`. Additive: the default finds nothing.
     */
    fun searchEvents(query: String): Flow<SearchResult> = flowOf(SearchResult.EMPTY)

    fun conflicts(): Flow<List<ConflictView>>

    fun rejectedEvents(): Flow<List<RejectedEvent>>

    // ---- Events (results and undo, 14.1 Nr. 6) ----

    /** Defaults for a new event (TE-15, ER-02); [start] and [end] null = from the clock and the default duration. */
    suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields

    suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields?

    /**
     * The values of the form "new event" for "Duplizieren" (TE-09): a copy of [ref] with its recurrence, reminders, colour and visibility, without
     * attendees; saved only from the form. Maps to `EventService.fieldsForDuplicate`. Additive: the default gives no copy.
     */
    suspend fun fieldsForDuplicate(ref: OccurrenceRef): EventFields? = null

    /** Location suggestions for the text typed so far (TE-04), from locations used before; local only, at most 5. Maps to `EventQueries.locationSuggestions`. */
    suspend fun locationSuggestions(input: String): List<String> = emptyList()

    /** The iCalendar text to share for [ref] (TE-10: the event or series with overrides, without personal alarms), null if unknown. Maps to `EventQueries.shareIcs`. */
    suspend fun shareIcs(ref: OccurrenceRef): String? = null

    /**
     * TN-01: Nextcloud users and contacts for [query] (at least 2 characters), online only; offline the result says so and the form takes
     * typed mail addresses only. Maps to `AttendeeSearch.search`. Additive: the default finds nothing and counts as offline.
     */
    suspend fun searchAttendees(query: String): AttendeeSearchResult = AttendeeSearchResult.OFFLINE

    /**
     * TE-03: searches places for the map of the event form ([query] at least 3 characters, sent on submit only, never while typing),
     * ranked towards [near] (the visible map) when given. Online only; the result says offline or failed. Keeps the usage policy of
     * the public Nominatim service (one request per second, pause when blocked). Maps to `PlaceLookup.search`. Additive: the default
     * counts as offline.
     */
    suspend fun searchPlaces(query: String, near: GeoBounds?): PlaceResult = PlaceResult.OFFLINE

    /**
     * TE-03: the address at [point] (a tap on the map): one hit with the short address, or no hit. Same rules as [searchPlaces].
     * Maps to `PlaceLookup.reverse`. Additive: the default counts as offline.
     */
    suspend fun placeAt(point: GeoPoint): PlaceResult = PlaceResult.OFFLINE

    /**
     * TE-03: one fresh position of the device for "Mein Standort", at most 15 seconds, no continuous updates. Maps to
     * `DeviceLocation.current`. Additive: the default is [DeviceFix.Unavailable].
     */
    suspend fun currentLocation(): DeviceFix = DeviceFix.Unavailable

    /**
     * TE-03: prepares the map library (main thread, idempotent) and returns the style address, or null when there is no map
     * (gallery, tests, native library missing). Maps to `MapSupport.prepare`. Additive: the default is null.
     */
    fun prepareMap(): String? = null

    /**
     * TN-03: answers the invitation [ref] (the whole series); queued like any change, so it works offline (SY-04). Edit and delete of an
     * invitation stay refused (TN-04). Maps to `EventService.answerInvitation`. Additive: the default refuses.
     */
    suspend fun answerInvitation(ref: OccurrenceRef, answer: InvitationAnswer): ChangeResult = ChangeResult.Rejected(ChangeRejection.READ_ONLY)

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

    /**
     * Switches the change notifications of a shared or group calendar on or off on this device (ER-08, default off); the state is
     * [CalendarInfo.notifyChanges]. Maps to `CalendarRepository.setNotifyChanges`. Additive: the default does nothing.
     */
    fun setCalendarNotifyChanges(id: CalendarId, enabled: Boolean) {}

    // ---- Calendar management (KA-04 to KA-06, KA-08; stage 2). Online only, nothing is queued. Maps to CalendarAdminService. ----

    /** Creates a calendar on the server ([color] 0xRRGGBB, alpha ignored); it appears in [calendars] once DONE. Default FAILED. */
    suspend fun createCalendar(name: String, color: Int): CalendarActionResult = CalendarActionResult.FAILED

    /** Renames an own calendar on the server (KA-04). Default FAILED. */
    suspend fun renameCalendar(id: CalendarId, name: String): CalendarActionResult = CalendarActionResult.FAILED

    /**
     * Sets the colour of a calendar on the server (KA-03, KA-08); the shown colour is always the server colour. Works for an own
     * calendar, a shared calendar (the colour is per user) and a subscription, not for a system calendar (NO_PERMISSION). Default FAILED.
     */
    suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult = CalendarActionResult.FAILED

    /** Name and number of changes not uploaded yet, for the delete confirmation (KA-05); null if gone. Default null. */
    suspend fun calendarDeleteInfo(id: CalendarId): CalendarDeleteInfo? = null

    /** Deletes an own calendar on the server and then here, with all its events (KA-05). Default FAILED. */
    suspend fun deleteCalendar(id: CalendarId): CalendarActionResult = CalendarActionResult.FAILED

    // ---- Sharing and subscriptions (FR-01, FR-02, FR-04, FR-05; stage 2). Online only. Maps to CalendarSharingService
    // and SubscriptionService. Defaults FAILED. ----

    /** The shares of an own calendar (FR-02). */
    suspend fun calendarShares(id: CalendarId): de.lulurobb.nckalender.model.SharesResult =
        de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.FAILED)

    /** Users and groups matching [term] for sharing calendar [id] (FR-01); shorter than two characters finds nothing. */
    suspend fun searchSharees(id: CalendarId, term: String): de.lulurobb.nckalender.model.ShareeSearchResult =
        de.lulurobb.nckalender.model.ShareeSearchResult(CalendarActionResult.FAILED)

    /** Shares calendar [id] with [candidate], read only (FR-01); the result holds the list as the server reports it. */
    suspend fun shareCalendar(id: CalendarId, candidate: de.lulurobb.nckalender.model.ShareeCandidate): de.lulurobb.nckalender.model.SharesResult =
        de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.FAILED)

    /** Changes the share of [principal] to read and write or read only (FR-02). */
    suspend fun setShareAccess(id: CalendarId, principal: String, readWrite: Boolean): de.lulurobb.nckalender.model.SharesResult =
        de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.FAILED)

    /** Removes the share of [principal] (FR-02). */
    suspend fun removeShare(id: CalendarId, principal: String): de.lulurobb.nckalender.model.SharesResult =
        de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.FAILED)

    /** Creates a subscription of [address] in Nextcloud (FR-05, [color] 0xRRGGBB); it appears in [calendars] once DONE. */
    suspend fun addSubscription(address: String, name: String, color: Int): CalendarActionResult = CalendarActionResult.FAILED

    /** Removes the subscription [id] in Nextcloud and here (FR-04). */
    suspend fun removeSubscription(id: CalendarId): CalendarActionResult = CalendarActionResult.FAILED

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

    // ---- Several accounts (KO-07 to KO-10). Additive: the defaults describe a platform with one account and no switching. ----

    /**
     * The accounts of the device for the list under Einstellungen > Konten (KO-07), the one in use marked [AccountListItem.active]. While an
     * account is being added (see [returnToAccount]) none is marked. Maps to `NcPlatform.accountList`. Default: empty (the page then shows
     * [account] alone).
     */
    val accounts: StateFlow<List<AccountListItem>> get() = NO_ACCOUNTS

    /**
     * While an account is being added (KO-08): the account "Zurück zu <Name>" leads back to, else null. The setup screen is then in its add
     * mode and back cancels the add ([cancelAddAccount]). Maps to `NcPlatform.returnToAccount`. Default: null.
     */
    val returnToAccount: StateFlow<AccountListItem?> get() = NO_RETURN_ACCOUNT

    /**
     * The normalized profile pictures (KO-12) of the accounts that have a custom one, by account key (see [AccountListItem.key]); the file is
     * a square PNG that [AccountAvatar.version] identifies. Accounts without a custom picture are not in the map, the screens show their own
     * initials. The first value may be empty (the stored pictures are read from the files in the background), then it is filled. Maps to `NcPlatform.accountAvatars`. Default: empty.
     */
    val accountAvatars: StateFlow<Map<Int, AccountAvatar>> get() = NO_AVATARS

    /**
     * Asks for a current profile picture of the active account (at most once an hour) and fetches the missing ones of the other accounts
     * (KO-12); the account sheet and the account list call it when they open. Returns at once, the result arrives in [accountAvatars]. Maps to
     * `NcPlatform.refreshAvatars`. Default: nothing.
     */
    fun refreshAccountAvatars() {}

    /**
     * Makes the account [key] the active one (KO-07). [AccountActionResult.RESTARTING]: the app process restarts now, the UI keeps its
     * "Wechsle zu ..." overlay; `DONE` (it is the active account already), `BUSY` (another account operation runs) and `FAILED` (nothing
     * changed) leave the app as it is. Maps to `NcPlatform.switchAccount`. Default: `FAILED`.
     */
    suspend fun switchAccount(key: Int): AccountActionResult = AccountActionResult.FAILED

    /** Starts adding an account (KO-08): a restart into the setup in add mode. Results as [switchAccount]. Maps to `NcPlatform.addAccount`. Default: `FAILED`. */
    suspend fun addAccount(): AccountActionResult = AccountActionResult.FAILED

    /** Cancels the add that is running (KO-08): a restart back into the account [returnToAccount]. Results as [switchAccount]. Maps to `NcPlatform.cancelAddAccount`. Default: `FAILED`. */
    suspend fun cancelAddAccount(): AccountActionResult = AccountActionResult.FAILED

    /** The number of changes of the account [key] that were not uploaded yet, for the warning before its logout (KO-06, KO-10). Maps to `NcPlatform.pendingChangesOf`. Default: 0. */
    suspend fun pendingChangesForLogout(key: Int): Int = 0

    /**
     * Logs out the account [key] (KO-10) and deletes its data. The active account goes the way of [logout] (`RESTARTING`), any other one is
     * removed without a restart (`DONE`). `BUSY` and `FAILED` change nothing. Maps to `NcPlatform.logoutAccount`. Default: `FAILED`.
     */
    suspend fun logoutAccount(key: Int): AccountActionResult = AccountActionResult.FAILED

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
