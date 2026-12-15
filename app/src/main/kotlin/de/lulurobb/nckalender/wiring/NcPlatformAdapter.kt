package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.core.intent.InsertIntentMapper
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
import de.lulurobb.nckalender.model.event.ChangeResult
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
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.platform.startup.StartupState
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.RejectedEvent
import de.lulurobb.nckalender.state.ScopePurpose
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The real [AppPlatform] (AP-21, 9.1): maps every member to the services of [NcPlatform]. One instance per process, held by
 * `NcApplication`, so its flows and its [scope] outlive every activity.
 *
 * - **Start-up.** Everything that needs the database waits until `NcPlatform.startupState` is `Running` (the database is
 *   open, 7.11): state flows start with a neutral value (no account, the server entry, no calendars, an idle sync) and
 *   follow the services from then on; queries ([occurrences], [eventDetail], ...) start then; actions wait for it. The
 *   activity shows nothing but the window background until the database is open and [accountLoaded] is true (the first real
 *   account value is in [account]), so the neutral values are never seen; a failing account stream sets [accountFailed] and
 *   the activity shows the start-failed screen instead of the server entry.
 * - **Setup flow.** Started once when the database is open, only without an account or for a re-login that was running
 *   before the process died ([shouldStartSetupFlow]); a rejected account waits for the tap on the sync hint.
 * - **Threads.** Suspend calls run on the IO dispatcher (the services switch themselves as well); settings are written one
 *   after the other on one IO thread, so the order of the calls is kept and no `commit()` runs on the main thread.
 * - **Failures.** A query that fails ends without a value (the models show their empty state); a fire-and-forget action
 *   that fails is dropped quietly (no logging, SE-02) and repaired by the next trigger. Suspend calls pass unexpected
 *   exceptions on: the models catch them and show a message.
 * - **Theme.** [updateSettings] goes through `SettingsService` into the preferences file `nck_settings`, the same file and
 *   key `theme_mode` that `ThemeBootstrap` and the preference listener of `MainActivity` read (DA-02).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NcPlatformAdapter(
    private val nc: NcPlatform,
    override val versionName: String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> }),
) : AppPlatform {

    private val io = Dispatchers.IO

    /** One writer for the settings, so two quick changes are stored in their order. */
    private val settingsWriter = Dispatchers.IO.limitedParallelism(1)

    /** Suspends until the database is open. */
    private suspend fun ready() {
        nc.startupState.first { it == StartupState.Running }
    }

    /** [source] once the database is open; a failure ends the flow quietly. */
    private fun <T> afterStart(source: () -> Flow<T>): Flow<T> =
        flow {
            ready()
            emitAll(source())
        }.catch { e -> if (e is CancellationException) throw e }

    private fun <T> stateAfterStart(initial: T, source: () -> Flow<T>): StateFlow<T> =
        afterStart(source).stateIn(scope, SharingStarted.Eagerly, initial)

    /** Runs [action] in the app scope once the database is open; failures are dropped. */
    private fun launchWhenReady(action: suspend () -> Unit) {
        scope.launch {
            ready()
            try {
                withContext(io) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Dropped on purpose: the next trigger repeats it (see the class comment).
            }
        }
    }

    private suspend fun <T> service(block: suspend () -> T): T {
        ready()
        return withContext(io) { block() }
    }

    // ---- state ----

    private val accountLoadedFlag = MutableStateFlow(false)
    private val accountFailedFlag = MutableStateFlow(false)

    override val account: StateFlow<AccountView?> =
        stateAfterStart(null) { nc.accounts.observe().signalLoaded(accountLoadedFlag, accountFailedFlag) }

    override val accountLoaded: StateFlow<Boolean> = accountLoadedFlag.asStateFlow()

    override val accountFailed: StateFlow<Boolean> = accountFailedFlag.asStateFlow()

    override val setup: StateFlow<SetupView> =
        stateAfterStart(SetupView.EnterServer("", null, false)) { nc.setupFlow.view }

    override val settings: StateFlow<AppSettings> = nc.settingsStore.settings

    override val calendars: StateFlow<List<CalendarInfo>> = stateAfterStart(emptyList()) { nc.calendars.calendars }

    override val syncOverview: StateFlow<SyncOverview> = stateAfterStart(EMPTY_SYNC_OVERVIEW) { nc.coordinator.overview }

    /** TE-03: the network state of the device, not the reachability of the Nextcloud (that is part of [syncOverview]). */
    override val internetAvailable: StateFlow<Boolean> get() = nc.connectivity.online

    override val lastSyncReport: StateFlow<SyncReport?> = stateAfterStart(null) { nc.coordinator.lastReport }

    override val notices: StateFlow<List<Notice>> = stateAfterStart(emptyList()) { nc.store.observeOpenNotices() }

    private val permissionState = MutableStateFlow(readPermissions())

    override val permissions: StateFlow<PermissionState> = permissionState.asStateFlow()

    override val update: StateFlow<UpdateState> = stateAfterStart(UpdateState.NotConfigured) { nc.updateService.state }

    override val openBrowser: Flow<String> = afterStart { nc.setupFlow.openBrowser }

    override val deviceEntryMayRemain: StateFlow<Boolean> = stateAfterStart(false) { nc.setupFlow.deviceEntryMayRemain }

    /** The app is visible (between `ON_RESUME` and `ON_STOP`): the network coming back asks for a sync then. */
    @Volatile
    private var foreground = false

    init {
        scope.launch {
            ready()
            try {
                val record = withContext(io) { nc.accounts.account() }
                val pending = try {
                    withContext(io) { nc.pendingLoginStore.load() } != null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (shouldStartSetupFlow(record?.state, pending)) nc.setupFlow.start()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Without a readable account row the server entry stays (the initial view of the flow).
            }
        }
        scope.launch {
            ready()
            var previous: Boolean? = null
            nc.connectivity.online.collect { online ->
                if (networkRegained(previous, online) && foreground) nc.coordinator.request(SyncTrigger.NETWORK)
                previous = online
            }
        }
    }

    private fun readPermissions(): PermissionState = try {
        nc.permissions.read()
    } catch (_: Exception) {
        PermissionState(notificationsAllowed = false, exactAlarmsAllowed = false)
    }

    // ---- views and detail ----

    override fun occurrences(from: java.time.Instant, to: java.time.Instant): Flow<List<Occurrence>> =
        afterStart { nc.eventQueries.occurrences(from, to) }

    override fun eventDetail(ref: OccurrenceRef): Flow<EventDetail?> = afterStart { nc.eventQueries.observeDetail(ref) }

    override fun searchEvents(query: String): Flow<SearchResult> = afterStart {
        nc.eventSearch.search(query) { nc.time.now().atZone(nc.time.zone()).toLocalDate().atStartOfDay(nc.time.zone()).toInstant() }
    }

    override fun conflicts(): Flow<List<ConflictView>> = afterStart {
        nc.conflictService.observeConflicts().mapLatest { list ->
            list.mapNotNull { nc.conflictService.view(it.objectId) }
        }
    }

    override fun rejectedEvents(): Flow<List<RejectedEvent>> = afterStart {
        nc.rejectedObjectService.observeRejected().mapLatest { list ->
            list.map { summary ->
                val key = nc.firstOccurrenceKey(summary.objectId) ?: ""
                val detail = nc.eventQueries.detail(OccurrenceRef(summary.objectId, key)) ?: rejectedFallbackDetail(summary, nc.time.zone())
                rejectedEventOf(summary, detail)
            }
        }
    }

    // ---- events ----

    override suspend fun newEventFields(start: java.time.LocalDateTime?, end: java.time.LocalDateTime?, allDay: Boolean): EventFields =
        service { nc.eventService.newEventFields(start, end, allDay) }

    override suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields? =
        service { nc.eventService.fieldsForEdit(ref, scope) }

    override suspend fun fieldsForDuplicate(ref: OccurrenceRef): EventFields? =
        service { nc.eventService.fieldsForDuplicate(ref) }

    override suspend fun locationSuggestions(input: String): List<String> = service { nc.eventQueries.locationSuggestions(input) }

    override suspend fun shareIcs(ref: OccurrenceRef): String? = service { nc.eventQueries.shareIcs(ref) }

    override suspend fun searchAttendees(query: String): de.lulurobb.nckalender.model.event.AttendeeSearchResult =
        service { nc.attendeeSearch.search(query) }

    override suspend fun searchPlaces(query: String, near: GeoBounds?): PlaceResult =
        service { nc.placeLookup.search(query, near) }

    override suspend fun placeAt(point: GeoPoint): PlaceResult = service { nc.placeLookup.reverse(point) }

    override suspend fun currentLocation(): DeviceFix = withContext(io) { nc.deviceLocation.current() }

    override fun prepareMap(): String? = nc.mapSupport.prepare()

    override suspend fun answerInvitation(ref: OccurrenceRef, answer: de.lulurobb.nckalender.model.event.InvitationAnswer): ChangeResult =
        service { nc.eventService.answerInvitation(ref, answer) }

    override suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean, purpose: ScopePurpose): Set<SeriesScope> =
        service { nc.eventService.allowedScopes(ref, dayShift, purpose.toScopeIntent()) }

    override suspend fun createEvent(fields: EventFields): ChangeResult = service { nc.eventService.createEvent(fields) }

    override suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult =
        service { nc.eventService.updateEvent(ref, scope, fields) }

    override suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult =
        service { nc.eventService.moveEvent(ref, scope, newTime) }

    override suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult =
        service { nc.eventService.deleteEvent(ref, scope) }

    override suspend fun undo(token: UndoToken): ChangeResult = service { nc.eventService.undo(token) }

    override suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice) {
        service { nc.conflictService.resolve(objectId, choice) }
    }

    override suspend fun retryRejected(objectId: ObjectId) {
        service { nc.rejectedObjectService.retry(objectId) }
    }

    override suspend fun takeServerVersion(objectId: ObjectId) {
        service { nc.rejectedObjectService.takeServerVersion(objectId) }
    }

    // ---- calendars ----

    override fun setCalendarHidden(id: CalendarId, hidden: Boolean) = launchWhenReady { nc.calendars.setHidden(id, hidden) }

    override fun setCalendarNotifyChanges(id: CalendarId, enabled: Boolean) = launchWhenReady { nc.calendars.setNotifyChanges(id, enabled) }

    // ---- calendar management (KA-04 to KA-06, KA-08) ----

    override suspend fun createCalendar(name: String, color: Int): CalendarActionResult = service { nc.calendarAdmin.create(name, color) }

    override suspend fun renameCalendar(id: CalendarId, name: String): CalendarActionResult = service { nc.calendarAdmin.rename(id, name) }

    override suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult =
        service { nc.calendarAdmin.setServerColor(id, color) }

    override suspend fun calendarDeleteInfo(id: CalendarId): CalendarDeleteInfo? = service { nc.calendarAdmin.deleteInfo(id) }

    override suspend fun deleteCalendar(id: CalendarId): CalendarActionResult = service { nc.calendarAdmin.delete(id) }

    // ---- sharing and subscriptions (FR-01, FR-02, FR-04, FR-05) ----

    override suspend fun calendarShares(id: CalendarId): de.lulurobb.nckalender.model.SharesResult =
        service { nc.calendarSharing.shares(id) }

    override suspend fun searchSharees(id: CalendarId, term: String): de.lulurobb.nckalender.model.ShareeSearchResult =
        service { nc.calendarSharing.search(id, term) }

    override suspend fun shareCalendar(id: CalendarId, candidate: de.lulurobb.nckalender.model.ShareeCandidate): de.lulurobb.nckalender.model.SharesResult =
        service { nc.calendarSharing.share(id, candidate) }

    override suspend fun setShareAccess(id: CalendarId, principal: String, readWrite: Boolean): de.lulurobb.nckalender.model.SharesResult =
        service { nc.calendarSharing.setAccess(id, principal, readWrite) }

    override suspend fun removeShare(id: CalendarId, principal: String): de.lulurobb.nckalender.model.SharesResult =
        service { nc.calendarSharing.unshare(id, principal) }

    override suspend fun addSubscription(address: String, name: String, color: Int): CalendarActionResult =
        service { nc.subscriptions.add(address, name, color) }

    override suspend fun removeSubscription(id: CalendarId): CalendarActionResult = service { nc.subscriptions.remove(id) }

    // ---- import ----

    override suspend fun previewImport(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview =
        service { nc.importService.preview(text, fileName, calendarId) }

    override suspend fun retargetImport(sessionId: Long, calendarId: CalendarId): ImportPreview =
        service { nc.importService.retarget(sessionId, calendarId) }

    override suspend fun commitImport(sessionId: Long, calendarId: CalendarId): ImportResult =
        service { nc.importService.commit(sessionId, calendarId) }

    override suspend fun cancelImport(sessionId: Long) {
        service { nc.importService.cancel(sessionId) }
    }

    override suspend fun insertPrefill(extras: Map<String, Any?>): EventFields? = try {
        service {
            val request = InsertIntentMapper.map(extras, nc.time.zone(), nc.time.now())
            nc.eventService.fieldsForInsert(request)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Contract: null opens the form as for the plus button.
        null
    }

    // ---- sync and notices ----

    override fun requestSync(trigger: SyncTrigger) = launchWhenReady { nc.coordinator.request(trigger) }

    override fun markNoticeShown(id: Long) = launchWhenReady { nc.markNoticeShown(id) }

    override fun acknowledgeNotice(id: Long) = launchWhenReady { nc.acknowledgeNotice(id) }

    // ---- setup, account, settings, permissions, update ----

    override fun submitServer(address: String) = launchWhenReady { nc.setupFlow.submitAddress(address) }

    override fun cancelLogin() = launchWhenReady { nc.setupFlow.cancel() }

    override fun startRelogin() = launchWhenReady { nc.setupFlow.start(relogin = true) }

    override fun onSetupForeground() = launchWhenReady { nc.setupFlow.onForeground() }

    override fun onSetupBackground() = launchWhenReady { nc.setupFlow.onBackground() }

    override suspend fun pendingChangesForLogout(): Int = service { nc.logoutService.pendingChangesForLogout().total }

    // ---- several accounts (KO-07 to KO-10) ----

    override val accounts: StateFlow<List<AccountListItem>> get() = nc.accountList

    override val returnToAccount: StateFlow<AccountListItem?> get() = nc.returnToAccount

    /** The stored profile pictures by account key (KO-12); the key type of the platform is the same Int. */
    override val accountAvatars: StateFlow<Map<Int, AccountAvatar>> get() = nc.accountAvatars

    /** Asks the platform for fresh pictures (throttled there, runs in its own scope, nothing to wait for). */
    override fun refreshAccountAvatars() = nc.refreshAvatars()

    /** Switches the account (KO-07): `RESTARTING` means the process restarts now; this call does not come back in a running app then. */
    override suspend fun switchAccount(key: Int): AccountActionResult = service { nc.switchAccount(key) }

    override suspend fun addAccount(): AccountActionResult = service { nc.addAccount() }

    override suspend fun cancelAddAccount(): AccountActionResult = service { nc.cancelAddAccount() }

    override suspend fun pendingChangesForLogout(key: Int): Int = service { nc.pendingChangesOf(key) }

    override suspend fun logoutAccount(key: Int): AccountActionResult = service { nc.logoutAccount(key) }

    /** Logs out and restarts the process (KO-06, 7.11): this call does not come back in a running app. */
    override suspend fun logout() {
        service { nc.logoutAndRestart() }
    }

    override fun updateSettings(transform: (AppSettings) -> AppSettings) {
        scope.launch(settingsWriter) {
            try {
                nc.settingsService.update(transform)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed write leaves the stored settings unchanged; the screen shows what is stored.
            }
        }
    }

    override fun refreshPermissions() {
        permissionState.value = readPermissions()
    }

    override fun checkForUpdate() = launchWhenReady { nc.updateService.checkNow() }

    override fun startUpdate() = launchWhenReady { nc.updateService.update() }

    override fun onAppResumed() {
        foreground = true
        launchWhenReady { nc.reminderService.deliverDueAndSchedule() }
    }

    override fun onAppStarted() {
        // At a cold start this waits for the open database; NcPlatform decides whether a sync is due (7.9).
        scope.launch {
            ready()
            nc.onAppForeground()
        }
    }

    override fun onAppStopped() {
        foreground = false
    }
}
