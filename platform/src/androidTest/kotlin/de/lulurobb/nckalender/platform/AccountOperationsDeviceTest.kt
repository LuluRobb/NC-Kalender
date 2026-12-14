package de.lulurobb.nckalender.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.core.time.SystemTimeSource
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.platform.account.AccountSlotNames
import de.lulurobb.nckalender.platform.account.InactiveAccounts
import de.lulurobb.nckalender.platform.account.PrefsAccountRegistryStore
import de.lulurobb.nckalender.platform.account.SlotPorts
import de.lulurobb.nckalender.platform.db.AndroidDatabase
import de.lulurobb.nckalender.platform.notify.AndroidChangeNotifier
import de.lulurobb.nckalender.platform.notify.AndroidReminderNotifier
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.sync.PrefsSyncVersionStore
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.AppPasswordApi
import de.lulurobb.nckalender.store.createDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.time.Instant

/**
 * The account operations of the platform on a real device or emulator (KO-07, KO-09, KO-10, architektur 16.6, 16.9): the
 * removal of change notifications when the process leaves its account, and the logout of an inactive account over real
 * Keystore keys, real database files and the registry on real preferences. It runs in the library test APK (its own package,
 * no installed app is touched). The slot keys are high numbers (75 and up); the preferences files have test names.
 */
@RunWith(AndroidJUnit4::class)
class AccountOperationsDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val registryFile = "nck_test_accounts_ops"
    private val settingsFile = "nck_test_settings_ops"
    private val server = "https://cloud.example.org"
    private val bound = 75
    private val inactive = 76
    private val usedKeys = mutableSetOf<Int>()
    private var revokeAnswer: DavResult<Unit> = DavResult.Ok(Unit)
    private var revokeCalls = 0

    private fun registryStore() = PrefsAccountRegistryStore(context, registryFile)

    private fun ports() = SlotPorts(context, registryStore())

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun noBackup(name: String) = File(context.noBackupFilesDir, name)

    private fun prefsFile(name: String) = File(context.applicationInfo.dataDir, "shared_prefs/$name.xml")

    private fun entry(key: Int) = RegisteredAccount(key, server, "user$key", "user$key", null, false, Instant.ofEpochMilli(1_000L * key))

    private fun credentialsOf(key: Int) = Credentials(server, "user$key", "abcde-fghij-klmno-pqrst-$key")

    private val remote = object : AccountRemote {
        override fun status() = throw UnsupportedOperationException()
        override fun loginFlow() = throw UnsupportedOperationException()
        override fun wipe() = throw UnsupportedOperationException()
        override fun appPassword(baseUrl: String, credentials: Credentials): AppPasswordApi =
            object : AppPasswordApi {
                override suspend fun revoke(): DavResult<Unit> {
                    revokeCalls++
                    return revokeAnswer
                }
            }

        override fun dav(baseUrl: String, credentials: Credentials) = throw UnsupportedOperationException()
    }

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        removeEverything()
    }

    @After
    fun cleanUp() {
        removeEverything()
        AndroidReminderNotifier(context, SystemTimeSource()).cancelAll()
        AndroidChangeNotifier(context, SystemTimeSource()).cancelAll()
    }

    private fun removeEverything() {
        val ports = ports()
        for (key in usedKeys) {
            try {
                ports.erase(key)
            } catch (_: Exception) {
                // Best effort: the test failed before it created everything.
            }
        }
        usedKeys.clear()
        context.deleteSharedPreferences(registryFile)
        context.deleteSharedPreferences(settingsFile)
    }

    private fun createSlotData(key: Int) {
        usedKeys += key
        val names = AccountSlotNames.of(key)
        val ports = ports()
        // The driver opens lazily: one query creates the file with its schema.
        val driver = AndroidDatabase.openDriver(context, names.databaseName)
        createDatabase(driver).accountQueries.selectAccount().executeAsOneOrNull()
        driver.close()
        File(noBackup(names.objectsDirectoryName), "x.ics").apply { parentFile!!.mkdirs() }.writeText("x")
        ports.credentials(key).save(credentialsOf(key))
        ports.pendingLogin(key).save(PendingLogin(server, "$server/l", "t", Instant.parse("2026-12-09T10:00:00Z")))
        PrefsSyncVersionStore(context, names.syncStateFileName).remember("1.0")
        noBackup(names.backfillMarkerName).writeText("done")
    }

    private fun slotDataExists(key: Int): Boolean {
        val names = AccountSlotNames.of(key)
        return context.getDatabasePath(names.databaseName).exists() ||
            noBackup(names.objectsDirectoryName).exists() ||
            noBackup(names.credentialsFileName).exists() ||
            noBackup(names.pendingLoginFileName).exists() ||
            noBackup(names.backfillMarkerName).exists() ||
            prefsFile(names.syncStateFileName).exists() ||
            names.aliases.any { keyStore().containsAlias(it) || keyStore().containsAlias(it + "_b") }
    }

    private fun slotDataComplete(key: Int): Boolean {
        val names = AccountSlotNames.of(key)
        return context.getDatabasePath(names.databaseName).exists() &&
            noBackup(names.objectsDirectoryName).exists() &&
            noBackup(names.credentialsFileName).exists() &&
            noBackup(names.pendingLoginFileName).exists() &&
            noBackup(names.backfillMarkerName).exists() &&
            prefsFile(names.syncStateFileName).exists() &&
            keyStore().containsAlias(names.credentialsAlias) &&
            keyStore().containsAlias(names.pendingLoginAlias)
    }

    private fun inactiveAccounts(settings: SettingsService): InactiveAccounts {
        val ports = ports()
        return InactiveAccounts(
            registry = registryStore(),
            boundKey = bound,
            lock = Mutex(),
            time = SystemTimeSource(),
            settings = settings,
            remote = remote,
            openDriver = { key -> AndroidDatabase.openDriver(context, ports.databaseName(key)) },
            objectsDirectory = ports::objectsDirectory,
            credentials = ports::credentials,
            teardownOf = { key, closer -> ports.inertTeardown(key, settings, remote, closer) },
        )
    }

    private fun settings() = SettingsService(PrefsSettingsStore(context, settingsFile), NoOpSyncScheduler)

    // ---- change notifications ----

    @Test
    fun cancelAllRemovesTheChangeNotificationsAndLeavesTheReminderNotificationsAlone() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val changes = AndroidChangeNotifier(context, SystemTimeSource())
        AndroidReminderNotifier(context, SystemTimeSource())
        fun post(channel: String, tag: String) = manager.notify(
            tag, 1,
            Notification.Builder(context, channel).setSmallIcon(R.drawable.platform_ic_notification).setContentTitle("x").build(),
        )
        post(NotificationContract.CHANNEL_CHANGES, "ops-change-a")
        post(NotificationContract.CHANNEL_CHANGES, "ops-change-b")
        post(NotificationContract.CHANNEL_REMINDERS, "ops-reminder")
        manager.awaitActive { a -> a.count { it.tag?.startsWith("ops-") == true } == 3 }

        changes.cancelAll()

        val left = manager.awaitActive { a -> a.none { it.tag?.startsWith("ops-change") == true } }.mapNotNull { it.tag }.filter { it.startsWith("ops-") }
        assertEquals(listOf("ops-reminder"), left)
        // Idempotent.
        changes.cancelAll()
    }

    // ---- logout of an inactive account ----

    @Test
    fun loggingOutAnInactiveAccountDeletesItsSlotAndLeavesTheBoundSlotUntouched() = runBlocking<Unit> {
        createSlotData(bound)
        createSlotData(inactive)
        registryStore().initialise(AccountRegistryState(listOf(entry(bound), entry(inactive)), activeKey = bound, nextKey = 77))
        assertTrue(slotDataComplete(bound))
        assertTrue(slotDataComplete(inactive))
        val settings = settings()
        val accounts = inactiveAccounts(settings)

        assertEquals(0, accounts.pendingChanges(inactive))
        val result = accounts.logout(inactive)

        assertEquals(AccountActionResult.DONE, result)
        assertFalse("the files and Keystore keys of the logged out slot are left", slotDataExists(inactive))
        assertTrue("the bound slot is untouched", slotDataComplete(bound))
        assertEquals(credentialsOf(bound), ports().credentials(bound).load())
        assertNotNull(ports().pendingLogin(bound).load())
        assertNull(ports().credentials(inactive).load())
        val state = registryStore().state.value!!
        assertEquals(listOf(bound), state.accounts.map { it.key })
        assertEquals(bound, state.activeKey)
        assertEquals(1, revokeCalls)
        assertFalse(settings.settings.value.revokeFailedNoticePending)
    }

    @Test
    fun aFailedRevokeOfTheLoggedOutInactiveAccountSetsTheNoticeAndTheDataIsGoneAnyway() = runBlocking<Unit> {
        createSlotData(bound)
        createSlotData(inactive)
        registryStore().initialise(AccountRegistryState(listOf(entry(bound), entry(inactive)), activeKey = bound, nextKey = 77))
        revokeAnswer = DavResult.Failed(RemoteFailure.Unreachable)
        val settings = settings()

        assertEquals(AccountActionResult.DONE, inactiveAccounts(settings).logout(inactive))

        assertTrue(settings.settings.value.revokeFailedNoticePending)
        assertFalse(slotDataExists(inactive))
        assertTrue(slotDataComplete(bound))
        assertEquals(listOf(bound), registryStore().state.value!!.accounts.map { it.key })
    }

    @Test
    fun theBoundSlotIsRefusedAndItsDataStays() = runBlocking<Unit> {
        createSlotData(bound)
        registryStore().initialise(AccountRegistryState(listOf(entry(bound)), activeKey = bound, nextKey = 76))

        assertEquals(AccountActionResult.FAILED, inactiveAccounts(settings()).logout(bound))

        assertTrue(slotDataComplete(bound))
        assertEquals(0, revokeCalls)
    }
}
