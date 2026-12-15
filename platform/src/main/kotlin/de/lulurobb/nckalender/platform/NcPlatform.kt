package de.lulurobb.nckalender.platform

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo
import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AccountService
import de.lulurobb.nckalender.core.account.AccountTeardown
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.DatabaseCloser
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.LogoutService
import de.lulurobb.nckalender.core.account.PendingLoginStore
import de.lulurobb.nckalender.core.account.RemoteApiAccountRemote
import de.lulurobb.nckalender.core.account.SetupFlow
import de.lulurobb.nckalender.core.account.TeardownIncompleteException
import de.lulurobb.nckalender.core.avatar.AccountAvatarService
import de.lulurobb.nckalender.core.avatar.AccountLock
import de.lulurobb.nckalender.core.avatar.RemoteAvatarApiFactory
import de.lulurobb.nckalender.core.calendar.CalendarAdminService
import de.lulurobb.nckalender.core.calendar.CalendarRepository
import de.lulurobb.nckalender.core.calendar.DefaultCalendarChooser
import de.lulurobb.nckalender.core.event.EventQueries
import de.lulurobb.nckalender.core.event.EventService
import de.lulurobb.nckalender.core.importing.ImportService
import de.lulurobb.nckalender.core.occurrence.ObjectContentSource
import de.lulurobb.nckalender.core.place.PlaceLookup
import de.lulurobb.nckalender.core.place.RequestSpacer
import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import de.lulurobb.nckalender.core.reminder.PermissionReader
import de.lulurobb.nckalender.core.reminder.ReminderNotifier
import de.lulurobb.nckalender.core.sync.ChangeNotifier
import de.lulurobb.nckalender.core.reminder.ReminderPlanner
import de.lulurobb.nckalender.core.reminder.ReminderService
import de.lulurobb.nckalender.core.reminder.chainListeners
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.settings.SettingsStore
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.sync.ConflictService
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.QueueUploader
import de.lulurobb.nckalender.core.sync.RejectedObjectService
import de.lulurobb.nckalender.core.sync.RemoteDavClientFactory
import de.lulurobb.nckalender.core.sync.SyncCoordinator
import de.lulurobb.nckalender.core.sync.SyncEngine
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.theme.RemoteServerThemingApiFactory
import de.lulurobb.nckalender.core.theme.ServerThemeService
import de.lulurobb.nckalender.core.time.SystemTimeSource
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.core.update.ApkInstaller
import de.lulurobb.nckalender.core.update.DatabaseAvailableUpdateStore
import de.lulurobb.nckalender.core.update.UpdateService
import de.lulurobb.nckalender.ical.event.EventEditor
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.NewEventBuilder
import de.lulurobb.nckalender.ical.event.SeriesEditor
import de.lulurobb.nckalender.ical.importing.IcsImportSplitter
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.platform.account.AccountSlotNames
import de.lulurobb.nckalender.platform.account.AccountSwitcher
import de.lulurobb.nckalender.platform.account.AndroidSlotInventory
import de.lulurobb.nckalender.platform.account.InactiveAccounts
import de.lulurobb.nckalender.platform.account.LegacyDataCleanup
import de.lulurobb.nckalender.platform.account.PrefsAccountRegistryStore
import de.lulurobb.nckalender.platform.account.RegistryMirror
import de.lulurobb.nckalender.platform.account.SlotGuard
import de.lulurobb.nckalender.platform.account.SlotHousekeeping
import de.lulurobb.nckalender.platform.account.UnsupportedRegistryVersionException
import de.lulurobb.nckalender.platform.account.SlotNames
import de.lulurobb.nckalender.platform.account.SlotPorts
import de.lulurobb.nckalender.platform.alarm.AndroidAlarmScheduler
import de.lulurobb.nckalender.platform.avatar.AvatarImageNormalizer
import de.lulurobb.nckalender.platform.avatar.SlotAvatarStore
import de.lulurobb.nckalender.platform.db.AndroidDatabase
import de.lulurobb.nckalender.platform.db.ClosableSqlDriver
import de.lulurobb.nckalender.platform.db.requireSlotAvailable
import de.lulurobb.nckalender.platform.hooks.CorePlatformHooks
import de.lulurobb.nckalender.platform.hooks.PlatformHooks
import de.lulurobb.nckalender.platform.install.GitHubApkDownloader
import de.lulurobb.nckalender.platform.install.PackageInstallerApkInstaller
import de.lulurobb.nckalender.platform.install.UpdateCache
import de.lulurobb.nckalender.platform.notify.AndroidChangeNotifier
import de.lulurobb.nckalender.platform.notify.AndroidReminderNotifier
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.place.DeviceLocation
import de.lulurobb.nckalender.platform.place.MapSupport
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.startup.ForegroundSync
import de.lulurobb.nckalender.platform.startup.StartController
import de.lulurobb.nckalender.platform.startup.StartupSequence
import de.lulurobb.nckalender.platform.startup.StartupState
import de.lulurobb.nckalender.platform.sync.CoordinatedSyncScheduler
import de.lulurobb.nckalender.platform.sync.LazySyncControl
import de.lulurobb.nckalender.platform.sync.RestartingAuthHandler
import de.lulurobb.nckalender.platform.system.AndroidConnectivityMonitor
import de.lulurobb.nckalender.platform.system.AndroidPermissionReader
import de.lulurobb.nckalender.platform.system.AndroidXmlParserFactory
import de.lulurobb.nckalender.platform.system.CustomTabsLauncher
import de.lulurobb.nckalender.platform.system.IcuWindowsZoneMapper
import de.lulurobb.nckalender.platform.system.PlatformUserAgent
import de.lulurobb.nckalender.platform.system.ProcessRestart
import de.lulurobb.nckalender.platform.system.SystemAccent
import de.lulurobb.nckalender.platform.system.SystemAccentColors
import de.lulurobb.nckalender.platform.theme.RegistryServerThemeStore
import de.lulurobb.nckalender.platform.theme.ServerThemeTriggers
import de.lulurobb.nckalender.platform.work.WorkManagerSyncScheduler
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.place.PlaceApi
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import de.lulurobb.nckalender.store.createDatabase
import de.lulurobb.nckalender.store.db.NcDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.Locale
import android.os.SystemClock

/**
 * Facade of the Android glue and the one place where all services are built by hand (7.4, 13.3 AP-17, AP-18, wiring).
 * The app creates it once in `NcApplication.onCreate` with [init] and calls [start]; the screens reach everything through
 * its members. It builds the Android implementations of the ports of `:core` and the services of `:core` from them, in
 * dependency order, with one application wide [CoroutineScope] (`SupervisorJob`, `Default`).
 *
 * Nothing here opens the database or touches the network at construction; everything that needs the database is lazy and
 * is first used by [start] on an IO thread. The database open path refuses (throws) while the account registry is missing,
 * a logout or wipe of the slot is pending in the registry, or the process is leaving the slot (`SlotGuard`), so a half
 * finished logout or wipe can never be run over by the app.
 *
 * **One slot per process (KO-01, architektur 16.5).** The account data of the device lives in slots (`AccountSlotNames`).
 * At construction the facade reads the account registry (`nck_accounts`) with a pure read and binds to one slot, `activeKey`
 * or else `nextKey`, and to slot 1 while the registry is missing. Everything per account (credentials, pending login, database
 * driver, wiper, objects folder, sync version store, backfill marker, teardown marker) is built for that slot and never changes
 * in this process. Another account is reached by a restart of the process.
 *
 * **Account operations (KO-07, KO-08, KO-10, architektur 16.6, 16.7, 16.9).** [accountList] and [returnToAccount] show the
 * registry. [switchAccount], [addAccount] and [cancelAddAccount] leave the slot in a fixed order and restart the process
 * (`AccountSwitcher`); [logoutAccount] of the account in use is [logoutAndRestart], of any other account it runs without a
 * restart (`InactiveAccounts`, [pendingChangesOf] gives the warning number). All of them share one lock: a second operation
 * answers `BUSY`, and after one that ends in a restart the lock is never released.
 *
 * **Cycles.** The sync coordinator, the account service and the teardown refer to each other (the coordinator runs the
 * engine, the engine calls the account service, the teardown stops the coordinator); the materializer, the planner and the
 * store refer to each other (the store calls them on every write, they read objects from the store). The wiring breaks both
 * with lazy references that are asked only when a method is called, never while objects are built.
 *
 * START-UP ORDER, run by [start] (the unit is `StartupSequence`, tested with fakes):
 * 0. While the account registry is missing: the one-time cleanup of the old single-account data (`LegacyDataCleanup`, KO-11),
 *    which ends by creating the registry. A failure: [startupState] becomes `TeardownIncomplete` (database closed, "try again").
 *    Afterwards the old app password is revoked in the background (best effort, 5 seconds).
 * 1. [cleanUpUpdateCache] (leftover update APKs; no database).
 * 2. `SlotHousekeeping.completePendingTeardowns()`: the pending logouts and wipes of all accounts, each with the ports of its
 *    own slot, before the database is opened. `STILL_INCOMPLETE`: [startupState] becomes `TeardownIncomplete`, nothing else
 *    runs and the database stays closed; the app shows "try again" and calls [retryTeardown], which runs the sequence again
 *    from step 0. Only the teardown of the slot of this process blocks the start; one that is stuck in another slot (hidden from
 *    the list) is retried in the background by `retryDeferredTeardowns` and at every start. Then
 *    `SlotHousekeeping.sweepOrphans()` quietly deletes slot data that belongs to nobody. (Step 0 refuses a registry of a NEWER
 *    version: [startupState] becomes `UnsupportedRegistry`, nothing is deleted or written, 16.12.)
 * 3. Open the database (on an IO thread) and start the `RegistryMirror`; [startupState] becomes `Running`: the services may
 *    be used now.
 * 4. `reminderService.refreshAndSchedule()`, `settingsService.applySyncInterval()`, and `accountService.recheckRemoteWipe()`
 *    (does something only while the account is invalid). After `WIPED` or `WIPE_INCOMPLETE` the process is restarted
 *    ([restartProcess]) and the state is `Restarting`.
 * 5. `updateService.checkOnStart()` (throttled to once in 24 hours). The sync of the app start is [onAppForeground]
 *    (`MainActivity.onStart`): only if the last attempt is older than 5 minutes or changes wait (spec 7.9). Step 4 sets
 *    the sync interval only if an account exists; it is set again when an account appears.
 * 6. Once `Running` is reached, [watchServerTheme] refreshes the cached accent color of the server (`serverTheme`, [serverAccentColor]) after
 *    each completed sync run and when the account appears (DA-01, DA-07). [watchAvatars] does the same for the profile picture of
 *    the active account (KO-12) and, when the account appears, fetches the missing pictures of the other accounts once.
 *
 * **Processes.** The restart process `:restart` runs `Application.onCreate` too: `init` and `start` belong to the main
 * process only ([isMainProcess]); `start` does nothing elsewhere.
 *
 * **Restart.** After a logout ([logoutAndRestart]), a remote wipe found by a sync run (the auth handler of the engine
 * restarts after a short delay) and a wipe found at start, the database is closed for good and the process is restarted
 * by [ProcessRestart]: with the app in the foreground a small activity in the process `:restart` starts the launcher
 * activity and kills the old process; in the background the process is killed. No library, no alarm, no background
 * activity start.
 *
 * **Workers and receivers** (alarm, boot and zone events, WorkManager) call [hooks], which does nothing while the registry is
 * missing, a teardown of the slot is pending, the slot is being left or the database is closed, and otherwise calls the core services (`runUntilIdle`, `deliverDueAndSchedule`,
 * `refreshAndSchedule`, and for a zone change `materializer.onTimeZoneChanged()` then `rebuildAfterZoneChange()`).
 *
 * @param updateRepo `owner/repo` of the update check (`BuildConfig.UPDATE_REPO` of the app), null or blank = not configured.
 */
class NcPlatform private constructor(
    /** Application context, safe to keep for the life of the process. */
    val appContext: Context,
    private val updateRepo: String?,
) {
    /** Application wide scope for work that must outlive a screen (sync runs, start-up, restart). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Current time and zone (SY-03, ER-03). */
    val time: TimeSource = SystemTimeSource()

    // ---- ports implemented in :platform ----

    /** Device settings (ES-01 to ES-06); they are global, not per account (16.13). */
    val settingsStore: SettingsStore = PrefsSettingsStore(appContext)

    // ---- account registry and the bound slot (16.3, 16.5) ----

    /** Which accounts exist, which one is active, which teardowns are pending (`nck_accounts`). Missing until the first start-up. */
    internal val accountRegistry: AccountRegistryStore get() = registryStore

    private val registryStore = PrefsAccountRegistryStore(appContext)

    /** The slot this process works on, decided once by a pure read of the registry: active key, else next key, 1 while it is missing. */
    internal val slotKey: AccountKey = AccountRegistryRules.boundKey(accountRegistry.state.value)

    private val slot: SlotNames = AccountSlotNames.of(slotKey)

    private val slotPorts = SlotPorts(appContext, accountRegistry)

    /** Refuses database and hooks while the registry is missing, a teardown of the slot is pending or the slot is being left (16.5). */
    internal val slotGuard = SlotGuard(accountRegistry, slotKey)

    /** The one lock of the account operations: switch, add, cancel of an add, logout of any account (16.6). */
    private val accountOperations = Mutex()

    /** The accounts for the list under Einstellungen > Konten (KO-07): the ready entries of the registry by key, the account of this process marked active. Empty while the registry is missing. */
    val accountList: StateFlow<List<AccountListItem>> =
        accountRegistry.state.map(::accountItemsOf).stateIn(appScope, SharingStarted.Eagerly, accountItemsOf(accountRegistry.state.value))

    /** While an account is being added: the account "Zurück zu ..." leads to (KO-08), else null. */
    val returnToAccount: StateFlow<AccountListItem?> =
        accountRegistry.state.map(::returnItemOf).stateIn(appScope, SharingStarted.Eagerly, returnItemOf(accountRegistry.state.value))

    /** The cache of the server color on the registry entry of the slot (DA-01, 16.3); the one registry store of the app, no second instance. */
    private val serverThemeStore = RegistryServerThemeStore(accountRegistry, slotKey, appScope)

    /**
     * The cached accent color of the server for the account of this process (DA-01, DA-07, architektur 9.5): the field `serverColor` of its
     * entry in the account registry, ARGB, null = none (no theming block, invalid or never read; the UI then uses the standard blue, D2).
     * Read synchronously from the registry at construction, so the first frame already has the right color; it changes after
     * `ServerThemeService.refresh()` stored a new one and is gone with the account. Needs no database and no network.
     */
    val serverAccentColor: StateFlow<Int?> get() = serverThemeStore.color

    private fun accountItemsOf(state: AccountRegistryState?): List<AccountListItem> =
        state?.let { AccountRegistryRules.listItems(it, slotKey) }.orEmpty()

    private fun returnItemOf(state: AccountRegistryState?): AccountListItem? {
        val key = state?.returnToKey ?: return null
        return accountItemsOf(state).firstOrNull { it.key == key }
    }

    /** The app password of the slot, encrypted with a Keystore key (KO-03). */
    val credentialStore: CredentialStore = slotPorts.credentials(slotKey)

    /** The running browser login with its candidate credentials, encrypted with its own Keystore key (7.2 step 4). */
    val pendingLoginStore: PendingLoginStore = slotPorts.pendingLogin(slotKey)

    /** Network state (SY-05, SY-09). Created on first use. */
    val connectivity: ConnectivityMonitor by lazy { AndroidConnectivityMonitor(appContext) }

    /** Notification and exact-alarm permissions (ER-07). */
    val permissions: PermissionReader = AndroidPermissionReader(appContext, NotificationContract.CHANNEL_REMINDERS)

    /** Opens the login page of Login Flow v2 (KO-02). */
    val customTabs: CustomTabsLauncher = CustomTabsLauncher()

    /** The system accent colour (DA-01), or null when the system gives none. Read on demand. */
    fun systemAccent(): SystemAccentColors? = SystemAccent.read(appContext)

    /** The one exact alarm of the next reminder (ER-03, 8.3). */
    val alarmScheduler: AlarmScheduler by lazy { AndroidAlarmScheduler(appContext) }

    /** Reminder notifications in the channel "Erinnerungen" (ER-03, ER-04, 8.4). Creates the channel on first use. */
    val reminderNotifier: ReminderNotifier by lazy { AndroidReminderNotifier(appContext, time) }

    /** Change notifications of shared calendars in the channel "Änderungen in geteilten Kalendern" (ER-08, DESIGN 9.3). Creates the channel on first use. */
    val changeNotifier: ChangeNotifier get() = androidChangeNotifier

    /** The same notifier with its class method `cancelAll`, which the account switch uses (the `:core` interface does not have it). */
    private val androidChangeNotifier: AndroidChangeNotifier by lazy { AndroidChangeNotifier(appContext, time) }

    /** Installs the downloaded update through the package installer (UP-02, UP-03, UP-05, 10.3). */
    val apkInstaller: ApkInstaller by lazy { PackageInstallerApkInstaller(appContext) }

    /** Deletes leftover update files in `cacheDir/updates` (10.3). Best effort, no database. Part of [start]. */
    fun cleanUpUpdateCache(): Boolean = UpdateCache.cleanUp(appContext)

    // ---- remote access (created on first use) ----

    /** The XML pull parser of the platform for the CalDAV client. */
    internal val xmlParsers: XmlParserFactory = AndroidXmlParserFactory()

    /** Windows time zone names to IANA ids through ICU (TE-12). */
    internal val windowsZones: WindowsZoneMapper = IcuWindowsZoneMapper()

    /** Factory of the HTTP clients, one connection pool, User-Agent of this installation (7.1). */
    internal val remoteApis: RemoteApiFactory by lazy { RemoteApiFactory(PlatformUserAgent.create(appContext)) }

    /** The server side of the account code: status, Login Flow v2, wipe check, app password, discovery. */
    val accountRemote: AccountRemote by lazy { RemoteApiAccountRemote(remoteApis, xmlParsers) }

    // ---- database and wiping ----

    private val driver = ClosableSqlDriver {
        // The open path refuses while the registry is missing, a logout or wipe of the slot is pending (its files may be half
        // deleted) or the process is leaving the slot.
        requireSlotAvailable(slotGuard.refusal())
        AndroidDatabase.openDriver(appContext, slot.databaseName)
    }

    private val database: NcDatabase by lazy { createDatabase(driver) }

    /**
     * Closes the database for good (7.11 step 5): every later use throws, the process must be restarted. Idempotent.
     * Must not race a running transaction; the teardown stops the sync first.
     */
    val databaseCloser: DatabaseCloser = DatabaseCloser { driver.close() }

    /** True once the database was closed by a logout or wipe of this process. */
    fun isDatabaseClosed(): Boolean = driver.isClosed || accountTeardown.databaseClosed

    /** Deletes the database files, objects, sync state and marker of the slot, and the caches (KO-06, 7.11 step 5). Credentials, pending login and settings are not touched. */
    val localDataWiper: LocalDataWiper = slotPorts.wiper(slotKey)

    // ---- time zones, reading and the local store ----

    private val resolver: TimeZoneResolver by lazy { TimeZoneResolver(windowsZones) }
    private val reader: EventReader by lazy { EventReader(resolver) }
    private val contentSource = ObjectContentSource { id -> store.objectContent(id) }

    /** Keeps the occurrence rows up to date (5.3). The store calls it inside every write. */
    val materializer: OccurrenceMaterializer by lazy { OccurrenceMaterializer(database, time, reader, resolver, contentSource) }

    private val planner: ReminderPlanner by lazy { ReminderPlanner(database, time, reader, resolver, contentSource) }

    /** The local database access (5, 7.6). The first access opens the database (and throws while a teardown is pending). */
    val store: LocalStore by lazy {
        LocalStore(
            database = database,
            objectsDirectory = slotPorts.objectsDirectory(slotKey),
            time = time,
            // Occurrences and reminder rows are committed with the text of the object (SY-03).
            listener = chainListeners(materializer, planner),
        )
    }

    // ---- reminders ----

    /** Delivers due reminders and keeps the one alarm on the next trigger; also the `ReminderRefresher` of sync and edits (8.4, 8.9). */
    val reminderService: ReminderService by lazy {
        ReminderService(database, time, planner, materializer, reminderNotifier, alarmScheduler, permissions)
    }

    // ---- sync ----

    private val workScheduler: SyncScheduler by lazy { WorkManagerSyncScheduler(appContext) }

    /**
     * What the core services use to ask for a sync (7.9): sets the re-run flag of the coordinator and queues the one-time
     * work, so a run finishes even if the app is left at once. Also takes the interval (SY-06) and `cancelAll`.
     */
    val syncScheduler: SyncScheduler by lazy { CoordinatedSyncScheduler(workScheduler) { trigger -> coordinator.request(trigger) } }

    private val syncControl = LazySyncControl(initialised = { coordinatorLazy.isInitialized() }) { coordinator }

    /** The sync engine of one account (7.5). */
    private val engine: SyncEngine by lazy {
        SyncEngine(
            store = store,
            accounts = accounts,
            auth = RestartingAuthHandler(accountService) { appScope.launch { delay(RESTART_DELAY_MILLIS); restartProcess() } },
            davFactory = RemoteDavClientFactory(remoteApis, xmlParsers),
            reader = reader,
            reminders = reminderService,
            connectivity = connectivity,
            time = time,
            uploads = QueueUploader(store, time, reader),
            appVersion = PlatformUserAgent.installedVersion(appContext),
            versionStore = slotPorts.syncVersionStore(slotKey),
            changeNotifier = changeNotifier,
        )
    }

    /** Runs the engine one run at a time, never loses a request; also the `SyncControl` of the account code (7.9, 7.10). */
    val coordinator: SyncCoordinator get() = coordinatorLazy.value

    private val coordinatorLazy = lazy { SyncCoordinator(engine, store, connectivity, time, appScope) }

    /** The open conflicts and their resolution (SY-08, 7.7). */
    val conflictService: ConflictService by lazy { ConflictService(store, reader, reminderService, syncScheduler, time) }

    /** The rejected objects and their actions (SY-10, 7.7). */
    val rejectedObjectService: RejectedObjectService by lazy { RejectedObjectService(store, reminderService, syncScheduler, time) }

    // ---- settings and account ----

    /** The device settings with their rules (ES-01 to ES-06, SY-06). */
    val settingsService: SettingsService by lazy { SettingsService(settingsStore, syncScheduler) }

    /** Logout and remote wipe, crash consistent (KO-06, 7.11, 7.2). Needs no database to finish a pending teardown. */
    val accountTeardown: AccountTeardown by lazy {
        AccountTeardown(
            syncControl = syncControl,
            syncScheduler = syncScheduler,
            alarms = alarmScheduler,
            notifier = reminderNotifier,
            credentials = credentialStore,
            pendingLogins = pendingLoginStore,
            databaseCloser = databaseCloser,
            wiper = localDataWiper,
            settings = settingsService,
            marker = slotPorts.marker(slotKey),
            remote = accountRemote,
        )
    }

    /** The account row and its state (7.2). After the database was closed it answers "no account" (B1). */
    val accounts: AccountRepository by lazy { AccountRepository(store, isDatabaseClosed = ::isDatabaseClosed) }

    /** Reaction to rejected credentials and the remote wipe check (KO-04, 7.2). */
    val accountService: AccountService by lazy { AccountService(accountRemote, accounts, credentialStore, accountTeardown) }

    /**
     * Refreshes the cached accent color of the server (DA-01, DA-07, 9.5). Created on first use; [start] triggers it after every completed
     * sync run (SUCCESS or PARTIAL) and when the account appears, see [watchServerTheme].
     */
    val serverTheme: ServerThemeService by lazy {
        ServerThemeService(accountService, RemoteServerThemingApiFactory(remoteApis), serverThemeStore, SystemClock::elapsedRealtime)
    }

    /** The stored profile pictures (`a<k>_avatar.png` and `.json` in `noBackupFilesDir`), by slot key; scanned from the files on the IO dispatcher at first use (KO-12). */
    private val avatarStore: SlotAvatarStore by lazy {
        SlotAvatarStore(appContext.noBackupFilesDir, accountRegistry, appScope, AvatarImageNormalizer::normalize)
    }

    /**
     * The normalized profile pictures of all accounts that have a custom one (KO-12, architektur 16.16), by slot key: a 256 px PNG file
     * and a version that changes with every new picture. Empty at first access and filled from the files by one scan on the IO dispatcher
     * (the screens show the initials until then, no disk access on the main thread), kept current by [refreshAvatars] and the triggers of
     * [watchAvatars], and cleared with the account (logout, remote wipe). Accounts without a custom picture are not in the map; the screens
     * show their own initials. Needs no database and no network.
     */
    val accountAvatars: StateFlow<Map<AccountKey, AccountAvatar>> get() = avatarStore.avatars

    /**
     * Keeps the profile pictures up to date (KO-12). [start] triggers it, see [watchAvatars]; [refreshAvatars] triggers it on demand.
     *
     * The backfill of the other accounts (decision D-A2) reads the credentials and makes its request WITHOUT a lock, and takes
     * [accountOperations] with `tryLock` only around the final write: a switch, add or logout of ANY account holds the same lock for
     * its whole run (and for good when it ends in a restart), so the write never runs beside them and never lands in a slot that is
     * just being left or removed; a busy lock skips that account until the next trigger. One shared lock instead of one per account,
     * because a switch or add changes the registry for all slots, and the lock has to exclude exactly those operations. A slow or
     * unreachable server therefore never blocks a switch, add or logout.
     */
    val avatarService: AccountAvatarService by lazy {
        AccountAvatarService(
            boundKey = slotKey,
            registry = accountRegistry,
            auth = accountService,
            apis = RemoteAvatarApiFactory(remoteApis),
            store = avatarStore,
            credentialsOf = { key -> withContext(Dispatchers.IO) { slotPorts.credentials(key).load() } },
            accountLock = object : AccountLock {
                override suspend fun <T> withAccountLock(key: AccountKey, block: suspend () -> T): T? {
                    if (!accountOperations.tryLock()) return null
                    try {
                        return block()
                    } finally {
                        accountOperations.unlock()
                    }
                }
            },
            clock = SystemClock::elapsedRealtime,
        )
    }

    /**
     * The setup and re-login flow (KO-02 to KO-05). It runs on a single-threaded dispatcher and uses the monotonic clock
     * (`elapsedRealtimeNanos`, also while the device sleeps) for the 20 minute expiry of the login.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val setupFlow: SetupFlow by lazy {
        SetupFlow(
            dispatcher = Dispatchers.Default.limitedParallelism(1),
            remote = accountRemote,
            accounts = accounts,
            credentialStore = credentialStore,
            pendingLogins = pendingLoginStore,
            syncScheduler = syncScheduler,
            syncControl = syncControl,
            time = time,
            ticker = { SystemClock.elapsedRealtimeNanos() },
            // KO-08: asked only for a slot without an account; compares with all other accounts of the registry.
            isDuplicate = { serverUrl, userId ->
                accountRegistry.state.value?.let { AccountRegistryRules.isDuplicate(it, slotKey, serverUrl, userId) } ?: false
            },
        )
    }

    /** Logout with the warning numbers (KO-06). After `logout()` use [restartProcess], or call [logoutAndRestart]. */
    val logoutService: LogoutService by lazy {
        LogoutService(accountRemote, store, accounts, credentialStore, accountTeardown, settingsService, setupFlow)
    }

    // ---- calendars, events, import, update ----

    /** The calendar list and its settings (KA-01 to KA-03). */
    val calendars: CalendarRepository by lazy { CalendarRepository(store, reminderService) }

    /**
     * Create, rename, recolour and delete calendars on the server (KA-04 to KA-06, KA-08). Online only; its server calls run
     * while no sync run is active (the coordinator is the gate, 7.1).
     */
    val calendarAdmin: CalendarAdminService by lazy {
        CalendarAdminService(
            store = store,
            accounts = accounts,
            auth = accountService,
            davFactory = RemoteDavClientFactory(remoteApis, xmlParsers),
            connectivity = connectivity,
            reminders = reminderService,
            scheduler = syncScheduler,
            gate = coordinator,
            time = time,
        )
    }

    /** Sharing of own calendars with users and groups (FR-01, FR-02). Online only; it does not wait for a sync run. */
    val calendarSharing: de.lulurobb.nckalender.core.calendar.CalendarSharingService by lazy {
        de.lulurobb.nckalender.core.calendar.CalendarSharingService(
            store = store,
            accounts = accounts,
            auth = accountService,
            davFactory = RemoteDavClientFactory(remoteApis, xmlParsers),
            connectivity = connectivity,
            scheduler = syncScheduler,
        )
    }

    /** Add and remove subscriptions on the server (FR-04, FR-05). Online only, inside the sync gate (7.1). */
    val subscriptions: de.lulurobb.nckalender.core.calendar.SubscriptionService by lazy {
        de.lulurobb.nckalender.core.calendar.SubscriptionService(
            store = store,
            accounts = accounts,
            auth = accountService,
            davFactory = RemoteDavClientFactory(remoteApis, xmlParsers),
            connectivity = connectivity,
            reminders = reminderService,
            scheduler = syncScheduler,
            gate = coordinator,
            time = time,
        )
    }

    /** The attendee search of the event form (TN-01): Nextcloud users and contacts, online only, read only. */
    val attendeeSearch: de.lulurobb.nckalender.core.event.AttendeeSearch by lazy {
        de.lulurobb.nckalender.core.event.AttendeeSearch(
            accounts = accounts,
            auth = accountService,
            davFactory = RemoteDavClientFactory(remoteApis, xmlParsers),
            contactsFactory = de.lulurobb.nckalender.core.event.RemoteContactSearchFactory(remoteApis, xmlParsers),
            connectivity = connectivity,
        )
    }

    // ---- places and map (TE-03), all created on first use; MapLibre is not touched at app start ----

    private val placeApi: PlaceApi by lazy { remoteApis.placeApi() }

    /**
     * Place search and reverse lookup at Nominatim for the map of the event form, with the usage policy of the service (one request
     * per second, pause when blocked, cache). The names come in the language of the device.
     */
    val placeLookup: PlaceLookup by lazy {
        PlaceLookup(
            api = { placeApi },
            connectivity = connectivity,
            language = { Locale.getDefault().language },
            spacer = RequestSpacer(clock = SystemClock::elapsedRealtime),
            // The pause after a block is kept in the settings and so measured on the wall clock, not on the boot clock.
            clock = System::currentTimeMillis,
            pauseStore = settingsStore,
        )
    }

    /** The position of the device for "Mein Standort" (no Play services, one position per call). */
    val deviceLocation: DeviceLocation by lazy { DeviceLocation(appContext) }

    /** Prepares the map library on first use ([MapSupport.prepare], main thread). */
    val mapSupport: MapSupport by lazy { MapSupport(appContext) { remoteApis.mapTileCallFactory() } }

    /** The queries of the views and the event detail (AN-04, TE-14). */
    val eventQueries: EventQueries by lazy { EventQueries(store, materializer, reader, time) }

    /** The search over all events (SU-01, SU-02). */
    val eventSearch: de.lulurobb.nckalender.core.search.EventSearch by lazy { de.lulurobb.nckalender.core.search.EventSearch(store, reader) { time.zone() } }

    private val chooser: DefaultCalendarChooser by lazy { DefaultCalendarChooser(store) }

    /** Create, change, move, delete and undo of events (TE-01 to TE-15, WH-05, WH-06, GE-03). */
    val eventService: EventService by lazy {
        EventService(
            store = store,
            reader = reader,
            editor = EventEditor(resolver),
            seriesEditor = SeriesEditor(resolver),
            builder = NewEventBuilder(PlatformUserAgent.installedVersion(appContext)),
            chooser = chooser,
            settings = settingsService,
            reminders = reminderService,
            requestSync = syncScheduler::requestSoon,
            time = time,
        )
    }

    /** Import of `.ics` files (IM-01 to IM-04). */
    val importService: ImportService by lazy {
        ImportService(store, IcsImportSplitter(resolver), chooser, reminderService, syncScheduler::requestSoon, time)
    }

    // ---- small accessors of the app adapter (wiring AP-21) ----

    /** The one-time snackbar of the notice [id] was shown (SY-07); it stays in the sync details until acknowledged. */
    suspend fun markNoticeShown(id: Long) {
        withContext(store.ioDispatcher) { store.database.noticeQueries.markNoticeSnackbarShown(id) }
    }

    /** "OK" on the notice [id] in the sync details (SY-07, SY-10): it leaves the list. */
    suspend fun acknowledgeNotice(id: Long) {
        withContext(store.ioDispatcher) { store.database.noticeQueries.acknowledgeNotice(id) }
    }

    /**
     * The recurrence key of the earliest materialized occurrence of [objectId], null when it has none in the window. The
     * sync details use it to read the detail of a rejected series (its master has no key of its own).
     */
    suspend fun firstOccurrenceKey(objectId: ObjectId): String? =
        withContext(store.ioDispatcher) {
            // Ordered by start: the first row is the earliest occurrence.
            store.database.occurrenceQueries.selectOccurrencesOfObject(objectId.value).executeAsList().firstOrNull()?.recurrence_key
        }

    /** The update check, download and installation (UP-01 to UP-05). */
    val updateService: UpdateService by lazy {
        UpdateService(
            repo = updateRepo,
            installedVersion = PlatformUserAgent.installedVersion(appContext),
            releases = remoteApis.gitHubReleasesApi(),
            downloader = GitHubApkDownloader(remoteApis.gitHubDownloadApi()),
            installer = apkInstaller,
            settings = settingsService,
            time = time,
            updateDirectory = UpdateCache.directory(appContext),
            availableStore = DatabaseAvailableUpdateStore(database),
        )
    }

    // ---- workers and receivers ----

    /** The seam of workers and receivers to the core services (see the class comment). */
    internal val hooks: PlatformHooks = CorePlatformHooks(
        available = { !isDatabaseClosed() && slotGuard.available() },
        sync = { trigger -> coordinator.runUntilIdle(trigger) },
        deliver = { reminderService.deliverDueAndSchedule() },
        refresh = { reminderService.refreshAndSchedule() },
        zoneChanged = {
            materializer.onTimeZoneChanged()
            reminderService.rebuildAfterZoneChange()
        },
    )

    // ---- start-up and restart ----

    private val state = MutableStateFlow<StartupState>(StartupState.NotStarted)

    /** Where the start-up is. The app shows data for `Running`, a "try again" screen for `TeardownIncomplete`. */
    val startupState: StateFlow<StartupState> = state.asStateFlow()

    /** The housekeeping of the slots at every start: pending teardowns of all accounts and the orphan sweep (16.9, 16.10). */
    private val housekeeping: SlotHousekeeping by lazy {
        SlotHousekeeping(
            registry = accountRegistry,
            boundKey = slotKey,
            inventory = AndroidSlotInventory(appContext),
            teardownOf = { key -> slotPorts.inertTeardown(key, settingsService, accountRemote) },
            erase = slotPorts::erase,
            cancelNotifications = { appContext.getSystemService(NotificationManager::class.java)?.cancelAll() },
        )
    }

    /** The one-time removal of the data of the single-account version, run while the registry is missing (KO-11, 16.11). */
    private val legacyCleanup: LegacyDataCleanup by lazy {
        LegacyDataCleanup.forApp(
            context = appContext,
            registry = accountRegistry,
            settings = settingsService,
            alarms = alarmScheduler,
            work = syncScheduler,
            // No registry: the keys of all slots on the device are not trustworthy, every slot goes (16.12).
            sweepSlots = { housekeeping.sweepOrphans(includeBound = true) },
        )
    }

    /** Copies the account row of the slot into the registry (16.3). Started by the start-up once the database is open. */
    private val mirror: RegistryMirror by lazy {
        RegistryMirror(key = slotKey, registry = accountRegistry, changes = accounts.observe(), readRecord = { accounts.account() })
    }

    /** Step 0 of the start-up: creates the registry, cleaning up old data first (see [legacyCleanup]); throws when a step failed. */
    private suspend fun prepareStorage() {
        // A registry of a newer app version is neither missing nor damaged: no cleanup, no write, the start ends here (16.12).
        if (registryStore.isNewerVersion) throw UnsupportedRegistryVersionException()
        if (!legacyCleanup.needed()) return
        val result = withContext(Dispatchers.IO) { legacyCleanup.run() }
        val old = result.oldCredentials ?: return
        // The old app password is revoked in the background with the credentials read before they were deleted. The notice
        // (revokeFailedNoticePending) was set BEFORE they were deleted, so a process that dies within the 5 seconds of the
        // revoke still tells the user once at the setup screen; a confirmed revoke takes it back (unless it was set before).
        appScope.launch {
            val revoked = LegacyDataCleanup.revokeOldPassword(old, LegacyDataCleanup.revokerOf(accountRemote))
            try {
                if (!revoked) settingsService.setRevokeFailedNoticePending(true)
                else if (!result.noticeWasPending) settingsService.setRevokeFailedNoticePending(false)
            } catch (_: Exception) {
                // The notice stays as it is.
            }
        }
    }

    private val sequence = StartupSequence(
        prepareStorage = { prepareStorage() },
        cleanUpUpdateCache = { cleanUpUpdateCache() },
        completePendingTeardowns = { housekeeping.completePendingTeardowns() },
        sweepOrphans = { withContext(Dispatchers.IO) { housekeeping.sweepOrphans() } },
        openDatabase = { withContext(Dispatchers.IO) { store.database } },
        startMirror = { mirror.start(appScope) },
        refreshReminders = {
            withContext(Dispatchers.IO) {
                // S2-1 TE-05: rows written before schema version 2 get their event colour in one full pass; a marker file ends it for good.
                try {
                    val marker = slotPorts.backfillMarker(slotKey)
                    if (!marker.exists()) {
                        materializer.backfillEventColors()
                        marker.writeText("done")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Colours stay missing until the next change of the object; the start goes on.
                }
                reminderService.refreshAndSchedule()
            }
        },
        applySyncInterval = { applySyncIntervalIfAccount() },
        recheckRemoteWipe = { accountService.recheckRemoteWipe() },
        checkForUpdate = { updateService.checkOnStart() },
        restart = { restartProcess() },
        retryDeferredTeardowns = { withContext(Dispatchers.IO) { housekeeping.retryDeferredTeardowns() } },
    )

    private val starter = StartController(
        scope = appScope,
        state = state,
        sequence = { onReady ->
            sequence.run { reached ->
                if (reached == StartupState.Running) {
                    watchAccountForSyncInterval()
                    watchServerTheme()
                    watchAvatars()
                }
                onReady(reached)
            }
        },
        allowed = { isMainProcess(appContext) },
    )

    /** The background interval is set only while an account exists (SY-06); there is nothing to sync without one. */
    private suspend fun applySyncIntervalIfAccount() {
        if (accounts.account() != null) settingsService.applySyncInterval()
    }

    private var accountWatch: Job? = null

    /** Sets the interval when an account appears (setup or re-login completed); logout cancels the work in the teardown. */
    private fun watchAccountForSyncInterval() {
        if (accountWatch != null) return
        accountWatch = appScope.launch {
            try {
                accounts.observe().map { it != null }.distinctUntilChanged().collect { exists ->
                    if (exists) settingsService.applySyncInterval()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The database went away (logout): nothing to watch any more.
            }
        }
    }

    private var themeWatch: ServerThemeTriggers? = null

    /**
     * Hooks the refresh of the server color (DA-01, architektur 7.5 step "Themenfarbe") to its two triggers, outside the sync engine:
     * every completed run of the coordinator with SUCCESS or PARTIAL (`coordinator.lastReport`), and the moment the account appears (row
     * in the database and entry in the registry, e.g. after setup or re-login; also once at each start while it exists). Skipped while the
     * slot is not available (a teardown is pending or the process leaves the slot) or the database is closed.
     */
    private fun watchServerTheme() {
        if (themeWatch != null) return
        themeWatch = ServerThemeTriggers(
            reports = coordinator.lastReport,
            accountReady = accountReadyFlow(),
            allowed = ::slotUsable,
            refresh = { serverTheme.refresh() },
        ).also { it.start(appScope) }
    }

    private var avatarWatch: ServerThemeTriggers? = null
    private var avatarBackfillWatch: ServerThemeTriggers? = null

    /** True while the database is open and the slot may be used; the guard of the server color and avatar triggers. */
    private fun slotUsable(): Boolean = !isDatabaseClosed() && slotGuard.available()

    /** True while the account row and the registry entry of the slot both exist. */
    private fun accountReadyFlow() = combine(
        accounts.observe().map { it != null },
        accountRegistry.state.map { state -> state?.accounts?.any { it.key == slotKey && it.ready } == true },
    ) { row, entry -> row && entry }

    /**
     * Hooks the profile picture of the active account (KO-12, architektur 16.16) to the same triggers as the server color: after every
     * completed run with SUCCESS or PARTIAL and when the account appears (`refreshBound`, limited to once an hour by the service). A
     * second instance runs the one-time backfill of the other accounts only when the account appears (decision D-A2), never after a sync
     * run. Both are skipped while the slot is not available or the database is closed; the service never throws.
     */
    private fun watchAvatars() {
        if (avatarWatch != null) return
        avatarWatch = ServerThemeTriggers(
            reports = coordinator.lastReport,
            accountReady = accountReadyFlow(),
            allowed = ::slotUsable,
            refresh = { avatarService.refreshBound() },
        ).also { it.start(appScope) }
        avatarBackfillWatch = ServerThemeTriggers(
            reports = emptyFlow(),
            accountReady = accountReadyFlow(),
            allowed = ::slotUsable,
            refresh = { avatarService.backfillInactive() },
        ).also { it.start(appScope) }
    }

    /**
     * Asks for the profile picture of the active account (limited to once an hour by the service) and fetches the missing pictures of the
     * other accounts (KO-12, decision D-A2); the screens call it when the account list opens. Returns at once, the work runs in the
     * application scope and ends in [accountAvatars]. Does nothing before the start-up reached `Running`, while the slot is not
     * available or after the database was closed; a failure leaves everything as it was.
     */
    fun refreshAvatars() {
        if (state.value != StartupState.Running) return
        appScope.launch {
            try {
                if (!slotUsable()) return@launch
                avatarService.refreshBound()
                avatarService.backfillInactive()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next trigger asks again.
            }
        }
    }

    /**
     * Runs the start-up (see the class comment) and returns as soon as the app can act on it: `Running` (database open),
     * `TeardownIncomplete` or `Restarting`. The remaining steps go on in the application scope. A second call while the
     * start runs awaits the same run; it never returns `Starting`. Cancelling the caller does not stop the start. After
     * `TeardownIncomplete` a call runs the start-up again, see [retryTeardown]. Outside the main process it does nothing.
     */
    suspend fun start(): StartupState = starter.start()

    /** The "try again" of the screen for `TeardownIncomplete`: runs the start-up again, which finishes the pending teardown first. */
    suspend fun retryTeardown(): StartupState = start()

    /**
     * Call from `MainActivity.onStart`: requests a sync with trigger `APP_START` only if the last attempt is older than
     * 5 minutes or changes are waiting (spec 7.9). Does nothing before the start-up reached `Running`, without an account,
     * or after the database was closed. Returns at once; the decision runs in the application scope.
     */
    fun onAppForeground() {
        if (state.value != StartupState.Running) return
        appScope.launch {
            try {
                if (isDatabaseClosed() || accounts.account() == null) return@launch
                val overview = coordinator.overview.first()
                val lastAttempt = listOfNotNull(coordinator.lastReport.value?.finishedAt, overview.lastSuccessAt).maxOrNull()
                if (ForegroundSync.shouldRequest(time.now(), lastAttempt, overview.pendingCount)) {
                    coordinator.request(SyncTrigger.APP_START)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The next foreground tries again.
            }
        }
    }

    /**
     * Logs out the account of this process (KO-06) and restarts the process; it comes up in the next account or in the setup. A
     * logout whose last steps failed still restarts: the marker stays and the next start finishes it. The notice "device entry
     * may remain" is in the settings for the setup screen. Waits for a running account operation (a switch that fails gives the
     * lock back); the lock is not released afterwards, the process ends.
     */
    suspend fun logoutAndRestart() {
        accountOperations.lock()
        logoutActiveAndRestart()
    }

    /** The logout of the account of this process; the caller holds [accountOperations] and keeps it. */
    private suspend fun logoutActiveAndRestart() {
        try {
            logoutService.logout()
        } catch (_: TeardownIncompleteException) {
            // The restart finishes it (start-up step 2).
        }
        restartProcess()
    }

    private val accountSwitcher: AccountSwitcher by lazy {
        AccountSwitcher(
            registry = accountRegistry,
            boundKey = slotKey,
            lock = accountOperations,
            leaving = { slotGuard.leaving = it },
            syncControl = syncControl,
            cancelWork = { syncScheduler.cancelAll() },
            cancelAlarm = { alarmScheduler.scheduleNext(null) },
            cancelReminderNotifications = { reminderNotifier.cancelAll() },
            cancelChangeNotifications = { androidChangeNotifier.cancelAll() },
            readLastUpdateCheck = { settingsService.settings.value.lastUpdateCheckAt },
            writeLastUpdateCheck = { settingsService.setLastUpdateCheckAt(it) },
            rescheduleReminders = { reminderService.refreshAndSchedule() },
            applySyncInterval = { applySyncIntervalIfAccount() },
            pendingLogin = pendingLoginStore,
            revokeCandidate = { baseUrl, credentials -> accountRemote.appPassword(baseUrl, credentials).revoke() is DavResult.Ok },
            onRevokeFailed = { settingsService.setRevokeFailedNoticePending(true) },
            restart = ::restartProcess,
            credentials = credentialStore,
            // The setup flow is stopped first, so a login that is being finished cannot write into the slot that is left (16.6).
            abortSetup = { setupFlow.abortForLeave() },
            resumeSetup = { setupFlow.resumeAfterLeave() },
        )
    }

    private val inactiveAccounts: InactiveAccounts by lazy {
        InactiveAccounts(
            registry = accountRegistry,
            boundKey = slotKey,
            lock = accountOperations,
            time = time,
            settings = settingsService,
            remote = accountRemote,
            openDriver = { key -> AndroidDatabase.openDriver(appContext, slotPorts.databaseName(key)) },
            objectsDirectory = slotPorts::objectsDirectory,
            credentials = slotPorts::credentials,
            teardownOf = { key, closer -> slotPorts.inertTeardown(key, settingsService, accountRemote, closer) },
        )
    }

    /**
     * Switches to the account [key] (KO-07): stops sync, alarm and notifications of this one, writes the registry and restarts the
     * process (`AccountSwitcher`, 16.6). `RESTARTING` when the restart is under way (show "Wechsle zu ..." and wait), `DONE` when [key] is
     * the account of this process already, `BUSY` while another account operation runs, `FAILED` when nothing could be done (everything
     * was undone, the user may try again).
     */
    suspend fun switchAccount(key: AccountKey): AccountActionResult = accountSwitcher.switchTo(key)

    /** Starts adding an account (KO-08): restarts into an empty slot, with the account of this process as the return target. Results as [switchAccount]. */
    suspend fun addAccount(): AccountActionResult = accountSwitcher.beginAdd()

    /** Cancels the add that is running (KO-08): revokes the candidate app password (best effort) and restarts into the account that was active before. Results as [switchAccount]. */
    suspend fun cancelAddAccount(): AccountActionResult = accountSwitcher.cancelAdd()

    /**
     * The number of changes of the account [key] that are not on the server, for the warning before its logout (KO-06, KO-10). Of an
     * inactive account it is read from its own database through a temporary connection, 0 when that cannot be read.
     */
    suspend fun pendingChangesOf(key: AccountKey): Int =
        if (key == slotKey) logoutService.pendingChangesForLogout().total else inactiveAccounts.pendingChanges(key)

    /**
     * Logs out the account [key] (KO-06, KO-10). The account of this process goes the way of [logoutAndRestart] and the result is `RESTARTING`
     * (`BUSY` while another account operation runs). Any other account is removed without a restart: `DONE`, `BUSY`, or `FAILED` (unknown
     * account or its database could not be opened; nothing changed). A revoke that failed sets the notice once (`revokeFailedNoticePending`).
     */
    suspend fun logoutAccount(key: AccountKey): AccountActionResult {
        if (key != slotKey) return inactiveAccounts.logout(key)
        if (!accountOperations.tryLock()) return AccountActionResult.BUSY
        logoutActiveAndRestart()
        return AccountActionResult.RESTARTING
    }

    /** Restarts the app process (see [ProcessRestart]). Call it after a logout or wipe; the database must not be used afterwards. */
    fun restartProcess() {
        ProcessRestart.restart(appContext)
    }

    companion object {
        /** How long the auth handler waits after a wipe before it restarts, so the sync run can unwind (milliseconds). */
        private const val RESTART_DELAY_MILLIS = 500L

        /**
         * True when the final wiring is done and no stand-in of [STAND_INS] is left. `NcPlatformStandInsTest` fails with
         * "replace the stand-ins in NcPlatform (AP-21)" if this is true while stand-ins are still listed.
         */
        internal const val WIRING_COMPLETE = true

        /** The stand-ins of the current wiring, by name; they must all appear in this file's source. None is left. */
        internal val STAND_INS: List<String> = emptyList()

        @Volatile
        private var instance: NcPlatform? = null

        /** True when [processName] is the main process of [packageName] (the process name of the main process is the package name). */
        internal fun isMainProcessName(processName: String?, packageName: String): Boolean = processName == packageName

        /**
         * True in the main process of the app. The process `:restart` (see `ProcessRestart`) runs `Application.onCreate` as
         * well; `NcApplication.onCreate` must return early when this is false, and [start] does nothing there.
         */
        fun isMainProcess(context: Context): Boolean =
            isMainProcessName(Application.getProcessName(), context.applicationContext.packageName)

        /**
         * Creates the facade on first use and returns the same instance afterwards. [updateRepo] is `owner/repo` of the
         * update check (`BuildConfig.UPDATE_REPO`), null or blank = no update check; it is only used by the first call. Call
         * it only in the main process ([isMainProcess]). In another process the object is cheap and starts nothing
         * (nothing runs until [start], which refuses there).
         */
        fun init(context: Context, updateRepo: String? = null): NcPlatform =
            instance ?: synchronized(this) {
                instance ?: NcPlatform(context.applicationContext, updateRepo).also { instance = it }
            }

        /**
         * Returns the facade. `Application.onCreate` must have run [init] first. If not, a debuggable build fails loudly
         * (the update repository and the whole start-up would be missing); a release build creates it without an update
         * repository. Safe in every process: it never starts anything.
         */
        fun get(context: Context): NcPlatform {
            instance?.let { return it }
            val app = context.applicationContext
            val debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            check(!debuggable || !isMainProcess(app)) { "NcPlatform.init must run in Application.onCreate before get" }
            return init(app)
        }
    }
}
