package de.lulurobb.nckalender.platform

import android.content.Context
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.DatabaseCloser
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.PendingLoginStore
import de.lulurobb.nckalender.core.account.RemoteApiAccountRemote
import de.lulurobb.nckalender.core.calendar.CalendarRepository
import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import de.lulurobb.nckalender.core.reminder.NoOpReminderRefresher
import de.lulurobb.nckalender.core.reminder.ReminderNotifier
import de.lulurobb.nckalender.core.reminder.PermissionReader
import de.lulurobb.nckalender.core.settings.SettingsStore
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.time.SystemTimeSource
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.core.update.ApkInstaller
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.platform.alarm.AndroidAlarmScheduler
import de.lulurobb.nckalender.platform.db.AndroidDatabase
import de.lulurobb.nckalender.platform.db.ClosableSqlDriver
import de.lulurobb.nckalender.platform.db.requireNoPendingTeardown
import de.lulurobb.nckalender.platform.hooks.NoOpPlatformHooks
import de.lulurobb.nckalender.platform.hooks.PlatformHooks
import de.lulurobb.nckalender.platform.install.PackageInstallerApkInstaller
import de.lulurobb.nckalender.platform.install.UpdateCache
import de.lulurobb.nckalender.platform.keystore.KeystoreCredentialStore
import de.lulurobb.nckalender.platform.keystore.KeystorePendingLoginStore
import de.lulurobb.nckalender.platform.notify.AndroidReminderNotifier
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.system.AndroidConnectivityMonitor
import de.lulurobb.nckalender.platform.system.AndroidPermissionReader
import de.lulurobb.nckalender.platform.system.AndroidXmlParserFactory
import de.lulurobb.nckalender.platform.system.CustomTabsLauncher
import de.lulurobb.nckalender.platform.system.IcuWindowsZoneMapper
import de.lulurobb.nckalender.platform.system.PlatformUserAgent
import de.lulurobb.nckalender.platform.system.SystemAccent
import de.lulurobb.nckalender.platform.system.SystemAccentColors
import de.lulurobb.nckalender.platform.wipe.AndroidLocalDataWiper
import de.lulurobb.nckalender.platform.work.WorkManagerSyncScheduler
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import de.lulurobb.nckalender.store.createDatabase
import java.io.File

/**
 * Facade of the Android glue. The app creates it once in `NcApplication.onCreate` and the screens reach everything
 * Android-specific through it (7.4, 13.3 AP-17). It builds the services by hand, in dependency order, from the
 * Android implementations of the ports of `:core`.
 *
 * Built today (AP-17): the database with the Android driver, `LocalStore`, account and calendar repositories, the
 * settings store, the credential and pending-login stores, connectivity, permissions, the Custom Tabs launcher, the
 * remote clients and the wipe and database-closer ports. AP-18 adds the alarm scheduler, the reminder notifier, the
 * WorkManager sync scheduler and the APK installer, and the `hooks` seam that the workers and receivers call.
 *
 * Nothing here opens the database or touches the network at construction. The database is opened on first use of
 * [store], and that open path refuses (throws) while `AppSettings.teardownPending` is set, so a half finished logout
 * or wipe can never be run over by the app.
 *
 * START-UP ORDER once the services of the LATER block exist (the `Application` or the first activity does this, before
 * any screen reads data):
 * 1. `NcPlatform.init(context)`: cheap objects only, no database, no network.
 *    Also call [cleanUpUpdateCache] once (leftover update APKs of an earlier run; it touches no database and can run
 *    in parallel to the next steps).
 * 2. Build `SettingsService(settingsStore, syncScheduler)` and `AccountTeardown(...)` from the ports. None of them touches
 *    the database.
 * 3. Call `accountTeardown.completePendingTeardown()` (suspend) FIRST, before [store], [accounts] or [calendars] is
 *    touched and before any sync, alarm or reminder work is started:
 *    - `NONE_PENDING` or `COMPLETED`: go on with step 4.
 *    - `STILL_INCOMPLETE`: do NOT touch [store], [accounts] or [calendars] (they throw while the marker is set). Show a
 *      "try again" screen that calls `completePendingTeardown()` again; go on only after it returned `COMPLETED`.
 * 4. Now build the services that use the database (sync engine, event service, reminders, `AccountService`,
 *    `LogoutService`, `SetupFlow`), schedule the background work and run the remote wipe re-check. [accounts] already
 *    gets the state of [databaseCloser] as its `isDatabaseClosed`; pass `::isDatabaseClosed` to anything else that
 *    takes such a check.
 * 5. After a logout or remote wipe (`WIPED` or `WIPE_INCOMPLETE`) in this process the database is closed for good: the
 *    Android side restarts the process, and the start-up above runs again (step 3 finishes what is left).
 */
class NcPlatform private constructor(
    /** Application context, safe to keep for the life of the process. */
    val appContext: Context,
) {
    /** Current time and zone (SY-03, ER-03). */
    val time: TimeSource = SystemTimeSource()

    // ---- ports implemented in :platform (AP-17) ----

    /** Device settings (ES-01 to ES-06, teardown marker). */
    val settingsStore: SettingsStore = PrefsSettingsStore(appContext)

    /** The app password, encrypted with a Keystore key (KO-03). */
    val credentialStore: CredentialStore = KeystoreCredentialStore(appContext)

    /** The running browser login with its candidate credentials, encrypted with its own Keystore key (7.2 step 4). */
    val pendingLoginStore: PendingLoginStore = KeystorePendingLoginStore(appContext)

    /** Network state (SY-05, SY-09). Created on first use. */
    val connectivity: ConnectivityMonitor by lazy { AndroidConnectivityMonitor(appContext) }

    /** Notification and exact-alarm permissions (ER-07). */
    val permissions: PermissionReader = AndroidPermissionReader(appContext, NotificationContract.CHANNEL_REMINDERS)

    /** Opens the login page of Login Flow v2 (KO-02). */
    val customTabs: CustomTabsLauncher = CustomTabsLauncher()

    /** The system accent colour (DA-01), or null when the system gives none. Read on demand. */
    fun systemAccent(): SystemAccentColors? = SystemAccent.read(appContext)

    // ---- background, alarms, notifications, installer (AP-18); all created on first use ----

    /**
     * The seam of workers and receivers to the core services (sync coordinator, reminder service).
     * LATER (AP-21): replace [NoOpPlatformHooks] by the binding to `SyncCoordinator.runUntilIdle`,
     * `ReminderService.deliverDueAndSchedule` and the reschedule steps, and remove it from [STAND_INS]. Until then no
     * background sync runs and no reminder is delivered.
     */
    internal val hooks: PlatformHooks = NoOpPlatformHooks

    /** The one exact alarm of the next reminder (ER-03, 8.3). */
    val alarmScheduler: AlarmScheduler by lazy { AndroidAlarmScheduler(appContext) }

    /** Reminder notifications in the channel "Erinnerungen" (ER-03, ER-04, 8.4). Creates the channel on first use. */
    val reminderNotifier: ReminderNotifier by lazy { AndroidReminderNotifier(appContext, time) }

    /** Periodic and one-time background sync on WorkManager (SY-05, SY-06, 7.9). */
    val syncScheduler: SyncScheduler by lazy { WorkManagerSyncScheduler(appContext) }

    /** Deletes leftover update files in `cacheDir/updates` (10.3). Best effort, no database; call it once at start-up. */
    fun cleanUpUpdateCache(): Boolean = UpdateCache.cleanUp(appContext)

    /** Installs the downloaded update through the package installer (UP-02, UP-03, UP-05, 10.3). */
    val apkInstaller: ApkInstaller by lazy { PackageInstallerApkInstaller(appContext) }

    // ---- database and wiping ----

    private val driver = ClosableSqlDriver {
        // The open path refuses while a logout or wipe is pending: its files may be half deleted.
        requireNoPendingTeardown(settingsStore.settings.value.teardownPending)
        AndroidDatabase.openDriver(appContext)
    }

    /**
     * Closes the database for good (7.11 step 5): every later use throws, the process must be restarted. Idempotent.
     * Must not race a running transaction; the teardown stops the sync first.
     */
    val databaseCloser: DatabaseCloser = DatabaseCloser { driver.close() }

    /** True once [databaseCloser] was used. Pass it as `isDatabaseClosed` to `AccountRepository`. */
    fun isDatabaseClosed(): Boolean = driver.isClosed

    /**
     * Deletes database files, objects and caches (KO-06, 7.11 step 5). It does not touch credentials, pending login or
     * settings: the teardown clears the secrets itself, last.
     */
    val localDataWiper: LocalDataWiper = AndroidLocalDataWiper(appContext)

    /** The local database access (5, 7.6). The first access opens the database (and throws while a teardown is pending). */
    val store: LocalStore by lazy {
        LocalStore(
            database = createDatabase(driver),
            objectsDirectory = File(appContext.noBackupFilesDir, AndroidLocalDataWiper.OBJECTS_DIRECTORY),
            time = time,
            // LATER (AP-12 part 2): the occurrence materializer is plugged in here (same transaction as the object write).
            listener = ObjectWriteListener.None,
        )
    }

    /** The account row and its state (7.2). After the database was closed it answers "no account" (B1). */
    val accounts: AccountRepository by lazy { AccountRepository(store, isDatabaseClosed = ::isDatabaseClosed) }

    /**
     * The calendar list and its settings (KA-01 to KA-03).
     * LATER (AP-16): pass the real `ReminderRefresher` instead of the no-op, as soon as the reminder service exists.
     */
    val calendars: CalendarRepository by lazy { CalendarRepository(store, NoOpReminderRefresher) }

    // ---- remote access (created on first use) ----

    /** The XML pull parser of the platform for the CalDAV client. */
    internal val xmlParsers: XmlParserFactory = AndroidXmlParserFactory()

    /** Windows time zone names to IANA ids through ICU (TE-12). Used when the sync engine reads events. */
    internal val windowsZones: WindowsZoneMapper = IcuWindowsZoneMapper()

    /** Factory of the HTTP clients, one connection pool, User-Agent of this installation (7.1). */
    internal val remoteApis: RemoteApiFactory by lazy { RemoteApiFactory(PlatformUserAgent.create(appContext)) }

    /** The server side of the account code: status, Login Flow v2, wipe check, app password, discovery. */
    val accountRemote: AccountRemote by lazy { RemoteApiAccountRemote(remoteApis, xmlParsers) }

    // ---- LATER: services that do not exist yet are added here ----
    // The order of construction follows the START-UP ORDER of the class comment:
    // - SettingsService(settingsStore, syncScheduler) and AccountTeardown(syncControl, syncScheduler, alarms, notifier,
    //   credentialStore, pendingLoginStore, databaseCloser, localDataWiper, settingsService, accountRemote):
    //   first, they need no database. Then completePendingTeardown() as described above.
    // - Bind `hooks` (see its comment) to the coordinator and the reminder service; use `syncScheduler`, `alarmScheduler`,
    //   `reminderNotifier` and `apkInstaller` above as the ports of AccountTeardown, SettingsService, ReminderService
    //   and UpdateService (no stand-in is needed for them any more).
    // - OccurrenceMaterializer and ReminderRefresher/ReminderService (AP-12 part 2, AP-16): replace the stand-ins above
    //   (see STAND_INS) and set WIRING_COMPLETE to true.
    // - SyncEngine, SyncCoordinator and the SyncControl seam (AP-10 to AP-13).
    // - AccountService, LogoutService, SetupFlow.
    // - EventService (AP-15) and UpdateService with PackageInstallerApkInstaller (AP-16, AP-18).

    companion object {
        /**
         * True when the final wiring is done and no stand-in of [STAND_INS] is left. `NcPlatformStandInsTest` fails with
         * "replace the stand-ins in NcPlatform (AP-21)" if this is true while stand-ins are still listed.
         */
        internal const val WIRING_COMPLETE = false

        /** The stand-ins of the current wiring, by name; they must all appear in this file's source. */
        internal val STAND_INS: List<String> = listOf("ObjectWriteListener.None", "NoOpReminderRefresher", "NoOpPlatformHooks")

        @Volatile
        private var instance: NcPlatform? = null

        /** Creates the facade on first use and returns the same instance afterwards. */
        fun init(context: Context): NcPlatform =
            instance ?: synchronized(this) {
                instance ?: NcPlatform(context.applicationContext).also { instance = it }
            }

        /** Returns the facade; creates it if [init] has not run yet (e.g. in a receiver). */
        fun get(context: Context): NcPlatform = init(context)
    }
}
