package de.lulurobb.nckalender.platform.account

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.AccountTeardown
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.DatabaseCloser
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.InMemoryCredentialStore
import de.lulurobb.nckalender.core.account.InMemoryPendingLoginStore
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.RegistryTeardownMarker
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.core.reminder.NoOpAlarmScheduler
import de.lulurobb.nckalender.core.reminder.NoOpReminderNotifier
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.core.time.SystemTimeSource
import de.lulurobb.nckalender.core.account.NoOpSyncControl
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.platform.FakeKeyValueStore
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.AppPasswordApi
import de.lulurobb.nckalender.store.createDatabase
import de.lulurobb.nckalender.store.db.NcDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The logout of an account that is not the one of the process (KO-10, architektur 16.9) with real SQLite files (JDBC): the
 * temporary driver, the existing `LogoutService`, the teardown of the slot with its own stores, and no effect on the bound slot.
 */
class InactiveAccountsTest {

    @TempDir
    lateinit var dir: File

    private val server = "https://cloud.example.org"
    private val bound = 1
    private val inactive = 2

    private val settings = SettingsService(PrefsSettingsStore(FakeKeyValueStore()), NoOpSyncScheduler)
    private val lock = Mutex()
    private var opened = mutableListOf<Int>()
    private var openFailure: Exception? = null
    private var wipeFailure: IOException? = null
    private var revokeAnswer: DavResult<Unit> = DavResult.Ok(Unit)
    private val revoked = mutableListOf<Pair<String, Credentials>>()

    private class Slot(val key: Int, val dir: File) {
        val credentials = InMemoryCredentialStore(Credentials("https://cloud.example.org", "user$key", "pw-$key"))
        val pendingLogin = InMemoryPendingLoginStore(
            PendingLogin("https://cloud.example.org", "https://cloud.example.org/login/v2/flow/x", "token", Instant.ofEpochMilli(1_000)),
        )
        val db = File(dir, "nckalender_a$key.db")
        val objects = File(dir, "a${key}_objects")
        val marker = File(dir, "a${key}_event_color_backfill.done")
        val syncState = File(dir, "nck_sync_state_a$key.xml")
        val files get() = listOf(db, objects, marker, syncState)
    }

    private lateinit var slot1: Slot
    private lateinit var slot2: Slot
    private lateinit var registry: InMemoryAccountRegistryStore

    private fun entry(key: Int, teardown: TeardownKind? = null) =
        RegisteredAccount(key, server, "user$key", "user$key", null, false, Instant.ofEpochMilli(1_000L * key), teardown)

    private fun setUp() {
        slot1 = Slot(bound, dir)
        slot2 = Slot(inactive, dir)
        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 1, nextKey = 3))
        for (slot in listOf(slot1, slot2)) {
            slot.objects.mkdirs()
            File(slot.objects, "o.ics").writeText("x")
            slot.marker.writeText("done")
            slot.syncState.writeText("x")
            seedDatabase(slot)
        }
    }

    private fun jdbcDriver(slot: Slot) =
        JdbcSqliteDriver("jdbc:sqlite:${slot.db.path}", Properties().apply { put("foreign_keys", "true") })

    /** A real database file with the schema, the account row, and one change that waits for the upload. */
    private fun seedDatabase(slot: Slot) {
        val driver = jdbcDriver(slot)
        NcDatabase.Schema.create(driver)
        val db = createDatabase(driver)
        db.accountQueries.upsertAccount(
            serverUrl = server, loginName = "user${slot.key}", userId = "user${slot.key}", displayName = null,
            principalHref = "/p/", calendarHomeHref = "/c/", userAddresses = "", defaultCalendarHref = null, serverVersion = null,
            state = AccountState.ACTIVE.name, createdAt = 1_000L,
        )
        db.calendarQueries.upsertCalendar("/cal/a/", "A", null, 0, "OWN", "NONE", null, true, true, true, "VEVENT", true)
        val calendar = CalendarId(db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().id)
        val store = LocalStore(db, slot.objects, SystemTimeSource(), ObjectWriteListener.None)
        store.insertLocalObject(calendar, "/cal/a/1.ics", "u1", "t", ObjectDerived(summary = "X"), Instant.ofEpochMilli(1_000))
        driver.close()
    }

    private val remote = object : AccountRemote {
        override fun status() = throw NotImplementedError()
        override fun loginFlow() = throw NotImplementedError()
        override fun wipe() = throw NotImplementedError()
        override fun appPassword(baseUrl: String, credentials: Credentials): AppPasswordApi =
            object : AppPasswordApi {
                override suspend fun revoke(): DavResult<Unit> {
                    revoked += baseUrl to credentials
                    return revokeAnswer
                }
            }

        override fun dav(baseUrl: String, credentials: Credentials) = throw NotImplementedError()
    }

    private fun slotOf(key: Int) = if (key == bound) slot1 else slot2

    private fun inactiveAccounts(): InactiveAccounts =
        InactiveAccounts(
            registry = registry,
            boundKey = bound,
            lock = lock,
            time = SystemTimeSource(),
            settings = settings,
            remote = remote,
            openDriver = { key ->
                opened += key
                openFailure?.let { throw it }
                jdbcDriver(slotOf(key))
            },
            objectsDirectory = { key -> slotOf(key).objects },
            credentials = { key -> slotOf(key).credentials },
            teardownOf = { key, closer -> teardownOf(key, closer) },
            ioDispatcher = Dispatchers.IO,
        )

    /** Like `SlotPorts.inertTeardown`: the slot's own stores and marker, nothing with effect on sync, alarm, notification. */
    private fun teardownOf(key: Int, closer: DatabaseCloser): AccountTeardown {
        val slot = slotOf(key)
        return AccountTeardown(
            syncControl = NoOpSyncControl,
            syncScheduler = NoOpSyncScheduler,
            alarms = NoOpAlarmScheduler,
            notifier = NoOpReminderNotifier,
            credentials = slot.credentials,
            pendingLogins = slot.pendingLogin,
            databaseCloser = closer,
            wiper = object : LocalDataWiper {
                override fun wipeFiles() {
                    wipeFailure?.let { throw it }
                    // Deleting an open database file fails on Windows: the temporary driver must be closed before this runs.
                    for (file in slot.files) {
                        if (file.isDirectory) assertTrue(file.deleteRecursively()) else if (file.exists()) assertTrue(file.delete(), file.name)
                    }
                    for (side in listOf("-wal", "-shm", "-journal")) File(slot.db.path + side).delete()
                }
            },
            settings = settings,
            marker = RegistryTeardownMarker(registry, key) { Instant.ofEpochMilli(5_000) },
            remote = remote,
            ioDispatcher = Dispatchers.IO,
        )
    }

    private fun assertIntact(slot: Slot) {
        for (file in slot.files) assertTrue(file.exists(), "${file.name} of slot ${slot.key} must stay")
        assertNotNull(slot.credentials.load())
        assertNotNull(slot.pendingLogin.load())
    }

    // ---- warning numbers ----

    @Test
    fun `KO-10 the number of waiting changes comes from the database of the inactive slot through a temporary connection`() = runTest {
        setUp()

        assertEquals(1, inactiveAccounts().pendingChanges(inactive))

        assertEquals(listOf(inactive), opened)
        assertIntact(slot2)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `KO-10 no number and no database access for the bound slot, an unknown slot or an unreadable database`() = runTest {
        setUp()
        val accounts = inactiveAccounts()

        assertEquals(0, accounts.pendingChanges(bound))
        assertEquals(0, accounts.pendingChanges(9))
        assertTrue(opened.isEmpty())

        openFailure = IllegalStateException("cannot open")
        assertEquals(0, accounts.pendingChanges(inactive))
        assertFalse(lock.isLocked)
    }

    // ---- logout ----

    @Test
    fun `KO-10 logging out an inactive account removes its files, secrets and entry and leaves the bound slot untouched`() = runTest {
        setUp()

        val result = inactiveAccounts().logout(inactive)

        assertEquals(AccountActionResult.DONE, result)
        for (file in slot2.files) assertFalse(file.exists(), "${file.name} of the logged out slot must be gone")
        assertNull(slot2.credentials.load())
        assertNull(slot2.pendingLogin.load())
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
        assertEquals(1, registry.state.value!!.activeKey)
        assertEquals(3, registry.state.value!!.nextKey, "the key is never reused")
        assertIntact(slot1)
        assertEquals(1, revoked.size)
        assertEquals(server, revoked.single().first)
        assertEquals("pw-2", revoked.single().second.appPassword)
        assertFalse(settings.settings.value.revokeFailedNoticePending)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `KO-06 a revoke that fails sets the notice, the data is gone anyway`() = runTest {
        setUp()
        revokeAnswer = DavResult.Failed(RemoteFailure.Unreachable)

        assertEquals(AccountActionResult.DONE, inactiveAccounts().logout(inactive))

        assertTrue(settings.settings.value.revokeFailedNoticePending)
        assertFalse(slot2.db.exists())
        assertNull(slot2.credentials.load())
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
        assertIntact(slot1)
    }

    @Test
    fun `KO-10 the bound slot and an unknown slot are refused and nothing is opened`() = runTest {
        setUp()

        assertEquals(AccountActionResult.FAILED, inactiveAccounts().logout(bound))
        assertEquals(AccountActionResult.FAILED, inactiveAccounts().logout(9))

        assertTrue(opened.isEmpty())
        assertIntact(slot1)
        assertIntact(slot2)
        assertEquals(listOf(1, 2), registry.state.value!!.accounts.map { it.key })
        assertTrue(revoked.isEmpty())
    }

    @Test
    fun `KO-10 BUSY while another account operation holds the lock, nothing is touched`() = runTest {
        setUp()
        lock.lock()

        assertEquals(AccountActionResult.BUSY, inactiveAccounts().logout(inactive))

        assertTrue(opened.isEmpty())
        assertIntact(slot2)
        assertTrue(revoked.isEmpty())
        assertTrue(lock.isLocked, "the lock of the other operation is not touched")
    }

    @Test
    fun `KO-10 a database that cannot be opened gives FAILED, nothing changes and the lock is given back`() = runTest {
        setUp()
        openFailure = IllegalStateException("cannot open")

        assertEquals(AccountActionResult.FAILED, inactiveAccounts().logout(inactive))

        assertIntact(slot2)
        assertEquals(listOf(1, 2), registry.state.value!!.accounts.map { it.key })
        assertNull(registry.state.value!!.accounts.single { it.key == 2 }.teardown)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `KO-06 a teardown that cannot delete the files keeps its marker, the next try finishes it`() = runTest {
        setUp()
        wipeFailure = IOException("file in use")

        assertEquals(AccountActionResult.DONE, inactiveAccounts().logout(inactive))

        val marked = registry.state.value!!.accounts.single { it.key == 2 }
        assertEquals(TeardownKind.LOGOUT, marked.teardown, "the entry stays marked for the next start")
        assertNotNull(slot2.credentials.load(), "the credentials go last, only after everything else succeeded")
        assertEquals(1, registry.state.value!!.activeKey)
        assertIntact(slot1)
        assertFalse(lock.isLocked)

        wipeFailure = null
        assertEquals(AccountActionResult.DONE, inactiveAccounts().logout(inactive))

        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
        assertNull(slot2.credentials.load())
        assertFalse(slot2.db.exists())
        assertIntact(slot1)
    }

    @Test
    fun `KO-06 a marker that cannot be written gives FAILED, nothing is revoked or erased and the entry stays listed`() = runTest {
        setUp()
        registry.writeFailure = IOException("disk full")

        assertEquals(AccountActionResult.FAILED, inactiveAccounts().logout(inactive))

        assertIntact(slot1)
        assertIntact(slot2)
        assertTrue(revoked.isEmpty(), "no revoke before the marker is durable")
        assertEquals(listOf(1, 2), registry.state.value!!.accounts.map { it.key })
        assertNull(registry.state.value!!.accounts.single { it.key == 2 }.teardown)
        assertFalse(lock.isLocked)

        registry.writeFailure = null
        assertEquals(AccountActionResult.DONE, inactiveAccounts().logout(inactive))
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
        assertFalse(slot2.db.exists())
    }
}
