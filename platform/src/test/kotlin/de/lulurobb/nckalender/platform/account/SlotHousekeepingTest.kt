package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.AccountTeardown
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.InMemoryCredentialStore
import de.lulurobb.nckalender.core.account.InMemoryPendingLoginStore
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.NoOpDatabaseCloser
import de.lulurobb.nckalender.core.account.NoOpSyncControl
import de.lulurobb.nckalender.core.account.PendingTeardownResult
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.RegistryTeardownMarker
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.core.reminder.NoOpAlarmScheduler
import de.lulurobb.nckalender.core.reminder.NoOpReminderNotifier
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.platform.FakeKeyValueStore
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.startup.StartupSequence
import de.lulurobb.nckalender.platform.startup.StartupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlotHousekeepingTest {

    /** The data of one slot as the teardown of that slot sees it. */
    private class Slot(creds: Credentials? = null) {
        var wipes = 0
        var wipeFailure: Exception? = null
        val credentials = InMemoryCredentialStore(creds)
        val pendingLogin = InMemoryPendingLoginStore()
    }

    private val slots = mutableMapOf<Int, Slot>()
    private var notificationsCancelled = 0
    private var registry = InMemoryAccountRegistryStore(null)
    private val settings = SettingsService(PrefsSettingsStore(FakeKeyValueStore()), NoOpSyncScheduler)

    private fun slot(key: Int) = slots.getOrPut(key) { Slot() }

    private fun entry(key: Int, teardown: TeardownKind? = null) =
        RegisteredAccount(key, "https://nextcloud.example.org", "user$key", "user$key", null, false, Instant.ofEpochMilli(key * 1000L), teardown)

    private val remote = object : AccountRemote {
        override fun status() = throw NotImplementedError()
        override fun loginFlow() = throw NotImplementedError()
        override fun wipe() = throw NotImplementedError()
        override fun appPassword(baseUrl: String, credentials: Credentials) = throw NotImplementedError()
        override fun dav(baseUrl: String, credentials: Credentials) = throw NotImplementedError()
    }

    private fun teardownOf(key: Int): AccountTeardown {
        val slot = slot(key)
        return AccountTeardown(
            syncControl = NoOpSyncControl,
            syncScheduler = NoOpSyncScheduler,
            alarms = NoOpAlarmScheduler,
            notifier = NoOpReminderNotifier,
            credentials = slot.credentials,
            pendingLogins = slot.pendingLogin,
            databaseCloser = NoOpDatabaseCloser,
            wiper = object : LocalDataWiper {
                override fun wipeFiles() {
                    slot.wipes++
                    slot.wipeFailure?.let { throw it }
                }
            },
            settings = settings,
            marker = RegistryTeardownMarker(registry, key) { Instant.ofEpochMilli(5_000) },
            remote = remote,
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    private class FakeInventory(val files: MutableList<String> = mutableListOf(), val aliases: MutableList<String> = mutableListOf()) : SlotInventory {
        override fun fileNames(): List<String> = files.toList()
        override fun keystoreAliases(): List<String> = aliases.toList()
    }

    private val inventory = FakeInventory()
    private val erased = mutableListOf<Int>()
    private var eraseFailsFor = emptySet<Int>()

    private fun housekeeping(boundKey: Int) = SlotHousekeeping(
        registry = registry,
        boundKey = boundKey,
        inventory = inventory,
        teardownOf = ::teardownOf,
        erase = { key ->
            erased += key
            if (key in eraseFailsFor) throw IOException("erase $key failed")
            val names = AccountSlotNames.of(key)
            inventory.files.removeAll { AccountSlotNames.keyOfFile(it) == key }
            inventory.aliases.removeAll { it.startsWith(names.credentialsAlias) || it.startsWith(names.pendingLoginAlias) }
        },
        cancelNotifications = { notificationsCancelled++ },
    )

    private fun state(vararg accounts: RegisteredAccount, active: Int? = null, returnTo: Int? = null, next: Int = 10) {
        registry = InMemoryAccountRegistryStore(AccountRegistryState(accounts.toList(), active, returnTo, next))
    }

    private fun addSlotData(vararg keys: Int) {
        for (key in keys) {
            val names = AccountSlotNames.of(key)
            inventory.files += listOf(names.databaseName, names.databaseName + "-wal", names.objectsDirectoryName, names.credentialsFileName, names.syncStateFileName + ".xml")
            inventory.aliases += listOf(names.credentialsAlias, names.credentialsAlias + "_b", names.pendingLoginAlias)
        }
    }

    // ---- pending teardowns (16.9) ----

    @Test
    fun `KO-06 every pending teardown is finished with the stores of its own slot`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2, TeardownKind.REMOTE_WIPE), entry(3), active = 3)

        val result = housekeeping(boundKey = 3).completePendingTeardowns()

        assertEquals(PendingTeardownResult.COMPLETED, result)
        assertEquals(1, slot(1).wipes)
        assertEquals(1, slot(2).wipes)
        assertFalse(3 in slots)
        assertNull(slot(1).credentials.load())
        assertEquals(listOf(3), registry.state.value!!.accounts.map { it.key })
        assertEquals(3, registry.state.value!!.activeKey)
    }

    @Test
    fun `KO-09 a pending remote wipe sets the notice again, a logout does not`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2), active = 2)
        housekeeping(2).completePendingTeardowns()
        assertFalse(settings.settings.value.wipeNoticePending)

        state(entry(1, TeardownKind.REMOTE_WIPE), entry(2), active = 2)
        housekeeping(2).completePendingTeardowns()
        assertTrue(settings.settings.value.wipeNoticePending)
    }

    @Test
    fun `when at least one teardown was finished all notifications are removed once`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2, TeardownKind.LOGOUT), entry(3), active = 3)

        housekeeping(3).completePendingTeardowns()

        assertEquals(1, notificationsCancelled)
    }

    @Test
    fun `nothing pending does nothing and removes no notification`() = runTest {
        state(entry(1), entry(2), active = 1)

        assertEquals(PendingTeardownResult.NONE_PENDING, housekeeping(1).completePendingTeardowns())

        assertEquals(0, notificationsCancelled)
        assertTrue(slots.isEmpty())
    }

    @Test
    fun `a missing registry has nothing pending`() = runTest {
        registry = InMemoryAccountRegistryStore(null)

        assertEquals(PendingTeardownResult.NONE_PENDING, housekeeping(1).completePendingTeardowns())
    }

    @Test
    fun `KO-06 a teardown of another slot that fails stays pending without blocking, the others are still finished and a second call completes it`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2, TeardownKind.LOGOUT), entry(3), active = 3)
        slot(1).wipeFailure = IOException("locked")
        val housekeeping = housekeeping(3)

        val first = housekeeping.completePendingTeardowns()

        assertEquals(PendingTeardownResult.COMPLETED, first, "only a stuck teardown of the bound slot blocks the start")
        assertEquals(setOf(1), housekeeping.deferredKeys)
        assertEquals(listOf(1, 3), registry.state.value!!.accounts.map { it.key })
        assertEquals(TeardownKind.LOGOUT, registry.state.value!!.accounts.first { it.key == 1 }.teardown)
        assertEquals(1, notificationsCancelled)

        slot(1).wipeFailure = null
        val second = housekeeping.completePendingTeardowns()

        assertEquals(PendingTeardownResult.COMPLETED, second)
        assertTrue(housekeeping.deferredKeys.isEmpty())
        assertEquals(listOf(3), registry.state.value!!.accounts.map { it.key })
        assertEquals(2, slot(1).wipes)
    }

    @Test
    fun `KO-06 a stuck teardown of the bound slot still blocks the start`() = runTest {
        // The bound slot 2 has a pending teardown (a registry written by hand, or a crash in the middle of a switch).
        state(entry(1), entry(2, TeardownKind.LOGOUT), active = 2)
        slot(2).wipeFailure = IOException("locked")

        assertEquals(PendingTeardownResult.STILL_INCOMPLETE, housekeeping(boundKey = 2).completePendingTeardowns())
        assertEquals(PendingTeardownResult.STILL_INCOMPLETE, housekeeping(boundKey = 2).completePendingTeardowns())
        assertEquals(listOf(1, 2), registry.state.value!!.accounts.map { it.key })

        slot(2).wipeFailure = null
        assertEquals(PendingTeardownResult.COMPLETED, housekeeping(boundKey = 2).completePendingTeardowns())
    }

    @Test
    fun `a stuck teardown of another slot is hidden from the account list and its entry stays`() = runTest {
        state(entry(1), entry(2, TeardownKind.LOGOUT), active = 1)
        slot(2).wipeFailure = IOException("locked")

        housekeeping(1).completePendingTeardowns()

        val state = registry.state.value!!
        assertEquals(listOf(1), AccountRegistryRules.listItems(state, boundKey = 1).map { it.key })
        assertEquals(TeardownKind.LOGOUT, state.accounts.single { it.key == 2 }.teardown)
        assertEquals(1, state.activeKey)
    }

    @Test
    fun `the deferred teardowns are retried once in the background without removing notifications`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2, TeardownKind.LOGOUT), entry(3), active = 3)
        slot(1).wipeFailure = IOException("locked")
        slot(2).wipeFailure = IOException("locked")
        val housekeeping = housekeeping(3)
        housekeeping.completePendingTeardowns()
        assertEquals(setOf(1, 2), housekeeping.deferredKeys)

        slot(1).wipeFailure = null
        housekeeping.retryDeferredTeardowns()

        assertEquals(setOf(2), housekeeping.deferredKeys)
        assertEquals(listOf(2, 3), registry.state.value!!.accounts.map { it.key })
        assertEquals(0, notificationsCancelled, "no notification of the running app is removed by the retry")
        assertEquals(2, slot(1).wipes)
        assertEquals(2, slot(2).wipes)
    }

    @Test
    fun `a retry with nothing deferred does nothing`() = runTest {
        state(entry(1), active = 1)
        val housekeeping = housekeeping(1)

        housekeeping.retryDeferredTeardowns()

        assertTrue(slots.isEmpty())
    }

    @Test
    fun `the start goes on with a stuck teardown of another slot and ends at the incomplete screen for the bound slot`() = runTest {
        val calls = mutableListOf<String>()
        fun sequence(housekeeping: SlotHousekeeping) = StartupSequence(
            prepareStorage = {},
            cleanUpUpdateCache = {},
            completePendingTeardowns = { housekeeping.completePendingTeardowns() },
            sweepOrphans = { calls += "sweep" },
            openDatabase = { calls += "open" },
            startMirror = {},
            refreshReminders = {},
            applySyncInterval = {},
            recheckRemoteWipe = { AuthRejectionOutcome.NOT_INVALID },
            checkForUpdate = { calls += "update" },
            restart = {},
            retryDeferredTeardowns = { housekeeping.retryDeferredTeardowns(); calls += "retry" },
        )
        state(entry(1), entry(2, TeardownKind.LOGOUT), active = 1)
        slot(2).wipeFailure = IOException("locked")

        assertEquals(StartupState.Running, sequence(housekeeping(boundKey = 1)).run { })
        assertEquals(listOf("sweep", "open", "retry", "update"), calls)
        assertEquals(listOf(1, 2), registry.state.value!!.accounts.map { it.key }, "retried at the next start")

        // The next start: the failure is gone, the entry is removed.
        calls.clear()
        slot(2).wipeFailure = null
        assertEquals(StartupState.Running, sequence(housekeeping(boundKey = 1)).run { })
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })

        // The same stuck teardown in the bound slot ends the start before the database is opened.
        calls.clear()
        state(entry(1, TeardownKind.LOGOUT), entry(2), active = 1)
        slot(1).wipeFailure = IOException("locked")
        assertEquals(StartupState.TeardownIncomplete, sequence(housekeeping(boundKey = 1)).run { })
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a pending teardown whose credentials are still there is finished and clears them`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2), active = 2)
        slots[1] = Slot(Credentials("https://nextcloud.example.org", "user1", "pw"))

        housekeeping(2).completePendingTeardowns()

        assertNull(slot(1).credentials.load())
        // The revoke could not have happened any more: the notice for the Nextcloud security settings is set (7.11).
        assertTrue(settings.settings.value.revokeFailedNoticePending)
    }

    @Test
    fun `cancellation passes through the teardown completion`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2), active = 2)
        val failing = SlotHousekeeping(
            registry, 2, inventory,
            teardownOf = { throw CancellationException("stop") }, erase = {}, cancelNotifications = {},
        )

        assertFailsWith<CancellationException> { failing.completePendingTeardowns() }
    }

    @Test
    fun `an exception of a teardown counts as still incomplete`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2), active = 2)
        val failing = SlotHousekeeping(
            registry, 2, inventory,
            teardownOf = { throw IllegalStateException("keystore") }, erase = {}, cancelNotifications = {},
        )

        // Another slot: deferred, no block. The bound slot: blocks.
        assertEquals(PendingTeardownResult.NONE_PENDING, failing.completePendingTeardowns())
        assertEquals(setOf(1), failing.deferredKeys)
        state(entry(1), entry(2, TeardownKind.LOGOUT), active = 3, next = 4)
        val boundFailing = SlotHousekeeping(
            registry, 2, inventory,
            teardownOf = { throw IllegalStateException("keystore") }, erase = {}, cancelNotifications = {},
        )
        assertEquals(PendingTeardownResult.STILL_INCOMPLETE, boundFailing.completePendingTeardowns())
    }

    // ---- orphan sweep (16.10) ----

    @Test
    fun `KO-08 the slots without an entry are deleted, files and Keystore keys, the others stay`() = runTest {
        state(entry(1), entry(2), active = 1)
        addSlotData(1, 2, 4, 5)
        // Slot 6 left only a Keystore key behind (crash between the file and the key delete).
        inventory.aliases += listOf("nck_a6_pending_login", "nck_a6_pending_login_b")

        val deleted = housekeeping(boundKey = 1).sweepOrphans()

        assertEquals(setOf(4, 5, 6), deleted)
        assertEquals(listOf(4, 5, 6), erased)
        assertEquals(setOf(1, 2), housekeeping(1).foundKeys())
    }

    @Test
    fun `KO-12 leftover profile picture files of a slot without an entry are swept, also a temporary file`() = runTest {
        state(entry(1), active = 1)
        addSlotData(1)
        inventory.files += listOf("a1_avatar.png", "a1_avatar.json")
        // Slot 4 has nothing but the leftovers of an interrupted avatar write.
        inventory.files += listOf("a4_avatar.png.tmp")
        // Slot 5 has a metadata file only, slot 6 a picture only.
        inventory.files += listOf("a5_avatar.json", "a6_avatar.png")

        val deleted = housekeeping(boundKey = 1).sweepOrphans()

        assertEquals(setOf(4, 5, 6), deleted)
        assertEquals(setOf(1), housekeeping(1).foundKeys())
        assertTrue("a1_avatar.png" in inventory.files && "a1_avatar.json" in inventory.files)
    }

    @Test
    fun `KO-12 the strict sweep of the old data finds the profile picture files of every slot`() = runTest {
        // No registry existed (the keys of the slots are not trustworthy): every slot goes, the bound one too.
        registry = InMemoryAccountRegistryStore(null)
        inventory.files += listOf("a1_avatar.png", "a1_avatar.json.tmp", "a7_avatar.json")

        assertEquals(setOf(1, 7), housekeeping(boundKey = 1).sweepOrphans(includeBound = true))
    }

    @Test
    fun `the slot of this process stays even without an entry, for example an empty slot of the setup`() = runTest {
        state(entry(1), active = null, next = 3)
        addSlotData(1, 3)

        val deleted = housekeeping(boundKey = 3).sweepOrphans()

        assertTrue(deleted.isEmpty())
        assertEquals(setOf(1, 3), housekeeping(3).foundKeys())
    }

    @Test
    fun `KO-08 an abandoned add slot is removed after the cancel`() = runTest {
        // Add mode was cancelled: the registry points back to 1, slot 2 is left over.
        state(entry(1), active = 1, next = 3)
        addSlotData(1, 2)

        assertEquals(setOf(2), housekeeping(boundKey = 1).sweepOrphans())
    }

    @Test
    fun `an entry in teardown is not an orphan, its files stay for the teardown`() = runTest {
        state(entry(1, TeardownKind.LOGOUT), entry(2), active = 2)
        addSlotData(1, 2)

        assertTrue(housekeeping(2).sweepOrphans().isEmpty())
    }

    @Test
    fun `names of the single-account version and other files are never touched`() = runTest {
        state(entry(1), active = 1)
        inventory.files += AccountSlotNames.LEGACY_FILES + listOf("nck_accounts.xml", "nck_settings.xml", "mbgl-offline.db")
        inventory.aliases += AccountSlotNames.LEGACY_ALIASES

        assertTrue(housekeeping(1).sweepOrphans().isEmpty())
        assertTrue(erased.isEmpty())
    }

    @Test
    fun `without a registry everything goes when asked to, also the slot of this process`() = runTest {
        registry = InMemoryAccountRegistryStore(null)
        addSlotData(1, 2, 7)

        val deleted = housekeeping(boundKey = 1).sweepOrphans(includeBound = true)

        assertEquals(setOf(1, 2, 7), deleted)
        assertTrue(housekeeping(1).foundKeys().isEmpty())
    }

    @Test
    fun `every orphan is tried and the first failure is thrown at the end`() = runTest {
        state(entry(1), active = 1)
        addSlotData(1, 2, 3, 4)
        eraseFailsFor = setOf(2, 3)

        val thrown = assertFailsWith<IOException> { housekeeping(1).sweepOrphans() }

        assertEquals("erase 2 failed", thrown.message)
        assertEquals(listOf("erase 3 failed"), thrown.suppressed.map { it.message })
        assertEquals(listOf(2, 3, 4), erased)
        assertEquals(setOf(1, 2, 3), housekeeping(1).foundKeys())
    }

    @Test
    fun `the sweep converges after a failure and is repeatable`() = runTest {
        state(entry(1), active = 1)
        addSlotData(1, 2)
        eraseFailsFor = setOf(2)
        assertFailsWith<IOException> { housekeeping(1).sweepOrphans() }

        eraseFailsFor = emptySet()
        assertEquals(setOf(2), housekeeping(1).sweepOrphans())
        assertTrue(housekeeping(1).sweepOrphans().isEmpty())
    }
}
