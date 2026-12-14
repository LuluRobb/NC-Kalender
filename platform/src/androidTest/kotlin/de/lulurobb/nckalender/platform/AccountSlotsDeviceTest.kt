package de.lulurobb.nckalender.platform

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.core.account.PendingTeardownResult
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.core.reminder.NoOpAlarmScheduler
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.platform.account.AccountSlotNames
import de.lulurobb.nckalender.platform.account.AndroidSlotInventory
import de.lulurobb.nckalender.platform.account.LegacyDataCleanup
import de.lulurobb.nckalender.platform.account.PrefsAccountRegistryStore
import de.lulurobb.nckalender.platform.account.SlotHousekeeping
import de.lulurobb.nckalender.platform.account.SlotPorts
import de.lulurobb.nckalender.platform.db.AndroidDatabase
import de.lulurobb.nckalender.platform.keystore.KeystoreCredentialStore
import de.lulurobb.nckalender.platform.keystore.KeystorePendingLoginStore
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.sync.PrefsSyncVersionStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.time.Instant

/**
 * The account slots on a real device or emulator (KO-01, KO-06, KO-08, KO-11, architektur 16): independent Keystore keys per
 * slot, the one-time cleanup of the old single-account data, the orphan sweep and the finish of a pending teardown of another
 * slot. It runs in the library test APK (its own package, no installed app is touched). The slot keys used here are high
 * numbers (70 and up); the preferences files of the registry and the settings have test names. The one-time cleanup removes
 * the OLD names of the test package (`nckalender.db`, `credentials.bin`, key `nck_credentials`), which only this test creates.
 */
@RunWith(AndroidJUnit4::class)
class AccountSlotsDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val registryFile = "nck_test_accounts"
    private val settingsFile = "nck_test_settings_slots"
    private val credentials = Credentials("https://cloud.example.org", "anna.beispiel", "abcde-fghij-klmno-pqrst-uvwxy")
    private val other = Credentials("https://cloud.example.org", "ben.beispiel", "zzzzz-yyyyy-xxxxx-wwwww-vvvvv")
    private val usedKeys = mutableSetOf<Int>()

    private fun registryStore() = PrefsAccountRegistryStore(context, registryFile)

    private fun ports(registry: PrefsAccountRegistryStore = registryStore()) = SlotPorts(context, registry)

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun noBackup(name: String) = File(context.noBackupFilesDir, name)

    private fun prefsFile(name: String) = File(context.applicationInfo.dataDir, "shared_prefs/$name.xml")

    private fun entry(key: Int, teardown: TeardownKind? = null) =
        RegisteredAccount(key, "https://cloud.example.org", "u$key", "u$key", null, false, Instant.ofEpochMilli(1_000), teardown)

    private val remote = object : AccountRemote {
        override fun status() = throw UnsupportedOperationException()
        override fun loginFlow() = throw UnsupportedOperationException()
        override fun wipe() = throw UnsupportedOperationException()
        override fun appPassword(baseUrl: String, credentials: Credentials) = throw UnsupportedOperationException()
        override fun dav(baseUrl: String, credentials: Credentials) = throw UnsupportedOperationException()
    }

    /** Creates all kinds of data of the slot [key]: database, objects, credentials, pending login, sync state, marker. */
    private fun createSlotData(key: Int) {
        usedKeys += key
        val names = AccountSlotNames.of(key)
        val ports = ports()
        AndroidDatabase.openDriver(context, names.databaseName).close()
        File(noBackup(names.objectsDirectoryName), "x.ics").apply { parentFile!!.mkdirs() }.writeText("x")
        ports.credentials(key).save(credentials)
        ports.pendingLogin(key).save(PendingLogin("https://cloud.example.org", "https://cloud.example.org/l", "t", Instant.parse("2026-12-09T10:00:00Z")))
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

    @Before
    fun clean() {
        removeEverything()
    }

    @After
    fun cleanUp() {
        removeEverything()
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
        // The old names of the single-account version, created by the cleanup test.
        KeystoreCredentialStore(context).clear()
        KeystorePendingLoginStore(context).clear()
        context.deleteDatabase("nckalender.db")
        File(context.noBackupFilesDir, "objects").deleteRecursively()
        File(context.noBackupFilesDir, "event_color_backfill.done").delete()
        context.deleteSharedPreferences("nck_sync_state")
    }

    // ---- Keystore slots ----

    @Test
    fun keystoreSlotsAreIndependentAndClearOfOneLeavesTheOther() {
        usedKeys += listOf(71, 72)
        val ports = ports()
        ports.credentials(71).save(credentials)
        ports.credentials(72).save(other)
        ports.pendingLogin(71).save(PendingLogin("https://cloud.example.org", "https://cloud.example.org/l", "t", Instant.parse("2026-12-09T10:00:00Z")))
        ports.pendingLogin(72).save(PendingLogin("https://cloud.example.org", "https://cloud.example.org/m", "u", Instant.parse("2026-12-09T10:00:00Z")))

        assertEquals(credentials, ports.credentials(71).load())
        assertEquals(other, ports.credentials(72).load())
        for (key in listOf(71, 72)) {
            assertTrue(keyStore().containsAlias(AccountSlotNames.of(key).credentialsAlias))
            assertTrue(keyStore().containsAlias(AccountSlotNames.of(key).pendingLoginAlias))
        }

        ports.credentials(71).clear()

        assertNull(ports.credentials(71).load())
        assertFalse(keyStore().containsAlias(AccountSlotNames.of(71).credentialsAlias))
        assertEquals("the credentials of the other slot", other, ports.credentials(72).load())
        assertTrue(keyStore().containsAlias(AccountSlotNames.of(72).credentialsAlias))
        // The pending login of the same slot has its own key and stays.
        assertNotNull(ports.pendingLogin(71).load())
        assertTrue(keyStore().containsAlias(AccountSlotNames.of(71).pendingLoginAlias))

        ports.pendingLogin(72).clear()
        assertNull(ports.pendingLogin(72).load())
        assertEquals(other, ports.credentials(72).load())
    }

    @Test
    fun theFileOfOneSlotCannotBeReadAsTheOtherSlot() {
        usedKeys += listOf(73, 74)
        val ports = ports()
        ports.credentials(73).save(credentials)

        noBackup(AccountSlotNames.of(73).credentialsFileName).copyTo(noBackup(AccountSlotNames.of(74).credentialsFileName), overwrite = true)

        // Another key and another file name: the copy is "gone", never the credentials of slot 73.
        assertNull(ports.credentials(74).load())
        assertEquals(credentials, ports.credentials(73).load())
    }

    // ---- registry on real preferences ----

    @Test
    fun theRegistryIsWrittenDurablyAndReadBackByANewStore() = runBlocking<Unit> {
        val state = AccountRegistryState(listOf(entry(1), entry(2).copy(serverColor = -16750690)), activeKey = 2, returnToKey = null, nextKey = 3)

        registryStore().initialise(state)

        assertEquals(state, registryStore().state.value)
        registryStore().update { it.copy(activeKey = 1) }
        assertEquals(1, registryStore().state.value!!.activeKey)
    }

    @Test
    fun aDamagedRegistryValueReadsAsMissingAndInitialiseReplacesIt() = runBlocking<Unit> {
        context.getSharedPreferences(registryFile, Context.MODE_PRIVATE).edit().putString("registry", "{broken").commit()

        val store = registryStore()
        assertNull(store.state.value)

        store.initialise(AccountRegistryState())
        assertEquals(AccountRegistryState(), registryStore().state.value)
    }

    // ---- one-time cleanup of the old data (KO-11) ----

    private fun legacyCleanup(registry: PrefsAccountRegistryStore, settings: SettingsService, sweep: () -> Unit = {}) =
        LegacyDataCleanup.forApp(context, registry, settings, NoOpAlarmScheduler, NoOpSyncScheduler, sweep)

    private fun createOldData() {
        AndroidDatabase.openDriver(context).close()
        File(noBackup("objects"), "x.ics").apply { parentFile!!.mkdirs() }.writeText("x")
        KeystoreCredentialStore(context).save(credentials)
        KeystorePendingLoginStore(context).save(PendingLogin("https://cloud.example.org", "https://cloud.example.org/l", "t", Instant.parse("2026-12-09T10:00:00Z")))
        PrefsSyncVersionStore(context).remember("1.0")
        noBackup("event_color_backfill.done").writeText("done")
    }

    private fun oldDataExists(): Boolean =
        context.getDatabasePath("nckalender.db").exists() ||
            noBackup("objects").exists() ||
            noBackup("credentials.bin").exists() ||
            noBackup("pending_login.bin").exists() ||
            noBackup("event_color_backfill.done").exists() ||
            prefsFile("nck_sync_state").exists() ||
            listOf("nck_credentials", "nck_credentials_b", "nck_pending_login", "nck_pending_login_b").any { keyStore().containsAlias(it) }

    @Test
    fun theLegacyCleanupRemovesTheOldNamedFilesAndKeysResetsTheFlagsAndWritesTheRegistry() = runBlocking<Unit> {
        createOldData()
        assertTrue(oldDataExists())
        val settings = SettingsService(PrefsSettingsStore(context, settingsFile), NoOpSyncScheduler)
        settings.update { it.copy(teardownPending = true, wipeNoticePending = true) }
        val registry = registryStore()
        assertNull(registry.state.value)

        val result = legacyCleanup(registry, settings).run()

        assertFalse("old data is left", oldDataExists())
        assertEquals("the old app password is handed back for the revoke", credentials, result.oldCredentials)
        assertFalse(settings.settings.value.teardownPending)
        assertFalse(settings.settings.value.wipeNoticePending)
        assertEquals(AccountRegistryState(), registry.state.value)
        assertEquals(AccountRegistryState(), registryStore().state.value)
        assertFalse(legacyCleanup(registry, settings).needed())
    }

    @Test
    fun theLegacyCleanupCanBeRepeatedAndAFailureWritesNoRegistry() = runBlocking<Unit> {
        createOldData()
        val settings = SettingsService(PrefsSettingsStore(context, settingsFile), NoOpSyncScheduler)
        val registry = registryStore()

        try {
            legacyCleanup(registry, settings, sweep = { throw IOException("sweep failed") }).run()
            fail("the failing step must be reported")
        } catch (expected: IOException) {
            assertEquals("sweep failed", expected.message)
        }

        assertNull("no registry after a failed cleanup", registryStore().state.value)
        // The old app password stays readable, so the repeated run can still revoke it.
        assertEquals(credentials, KeystoreCredentialStore(context).load())

        val result = legacyCleanup(registryStore(), settings).run()

        assertFalse(oldDataExists())
        assertEquals(credentials, result.oldCredentials)
        assertNotNull(registryStore().state.value)
        // A third run (the registry exists now) is not needed, and a forced one finds nothing and still works.
        assertFalse(legacyCleanup(registryStore(), settings).needed())
        legacyCleanup(PrefsAccountRegistryStore(context, "nck_test_accounts_second"), settings).run()
        context.deleteSharedPreferences("nck_test_accounts_second")
    }

    @Test
    fun aFreshInstallJustCreatesTheRegistry() = runBlocking<Unit> {
        val settings = SettingsService(PrefsSettingsStore(context, settingsFile), NoOpSyncScheduler)
        val registry = registryStore()

        val result = legacyCleanup(registry, settings).run()

        assertNull(result.oldCredentials)
        assertEquals(AccountRegistryState(), registry.state.value)
    }

    // ---- orphan sweep and pending teardowns of other slots (16.9, 16.10) ----

    @Test
    fun theOrphanSweepDeletesFilesAndKeysOfUnregisteredSlotsOnly() = runBlocking<Unit> {
        createSlotData(81)
        createSlotData(82)
        createSlotData(83)
        // Slot 84 left only a Keystore key behind (a crash between the file and the key delete).
        usedKeys += 84
        ports().credentials(84).save(credentials)
        noBackup(AccountSlotNames.of(84).credentialsFileName).delete()
        assertTrue(slotDataExists(84))

        // Everything that is on the device counts as registered, except the slots 82 and 84 of this test.
        val inventory = AndroidSlotInventory(context)
        val onDevice = (inventory.fileNames().mapNotNull(AccountSlotNames::keyOfFile) + inventory.keystoreAliases().mapNotNull(AccountSlotNames::keyOfAlias)).toSet()
        val registered = onDevice - setOf(82, 84, 83)
        val registry = registryStore()
        registry.initialise(AccountRegistryState(registered.sorted().map { entry(it) }, activeKey = 81, nextKey = 100))
        val ports = ports()
        val housekeeping = SlotHousekeeping(
            registry = registry,
            boundKey = 83,
            inventory = inventory,
            teardownOf = { error("not used") },
            erase = ports::erase,
            cancelNotifications = {},
        )

        val deleted = housekeeping.sweepOrphans()

        assertEquals(setOf(82, 84), deleted)
        assertFalse(slotDataExists(82))
        assertFalse(slotDataExists(84))
        assertTrue("registered slot", slotDataExists(81))
        assertTrue("slot of this process without an entry", slotDataExists(83))
        assertTrue(housekeeping.sweepOrphans().isEmpty())
    }

    @Test
    fun aPendingTeardownOfAnotherSlotIsFinishedWithItsOwnFilesAndKeys() = runBlocking<Unit> {
        createSlotData(85)
        createSlotData(86)
        val registry = registryStore()
        val inventory = AndroidSlotInventory(context)
        val onDevice = (inventory.fileNames().mapNotNull(AccountSlotNames::keyOfFile) + inventory.keystoreAliases().mapNotNull(AccountSlotNames::keyOfAlias)).toSet()
        val others = (onDevice - setOf(85, 86)).sorted().map { entry(it) }
        registry.initialise(AccountRegistryState(others + entry(85, TeardownKind.LOGOUT) + entry(86), activeKey = 86, nextKey = 100))
        val settings = SettingsService(PrefsSettingsStore(context, settingsFile), NoOpSyncScheduler)
        val ports = ports(registry)
        var notifications = 0
        val housekeeping = SlotHousekeeping(
            registry = registry,
            boundKey = 86,
            inventory = inventory,
            teardownOf = { key -> ports.inertTeardown(key, settings, remote) },
            erase = ports::erase,
            cancelNotifications = { notifications++ },
        )

        val result = housekeeping.completePendingTeardowns()

        assertEquals(PendingTeardownResult.COMPLETED, result)
        assertFalse(slotDataExists(85))
        assertTrue("the other slot is untouched", slotDataExists(86))
        assertEquals(credentials, ports.credentials(86).load())
        assertNull(registry.state.value!!.accounts.firstOrNull { it.key == 85 })
        assertEquals(1, notifications)
        assertEquals(PendingTeardownResult.NONE_PENDING, housekeeping.completePendingTeardowns())
    }
}
