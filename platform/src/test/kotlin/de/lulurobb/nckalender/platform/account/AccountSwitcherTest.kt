package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountRegistryRules
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.InMemoryCredentialStore
import de.lulurobb.nckalender.core.account.InMemoryPendingLoginStore
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.core.account.PendingLoginStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.SyncControl
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.model.account.AccountActionResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AccountSwitcherTest {

    private val events = mutableListOf<String>()
    private val now = Instant.ofEpochMilli(9_000)
    private val lock = Mutex()
    private var restarts = 0
    private var restartFailure: Exception? = null
    private var updateCheck: Long? = 1_234L
    private var revokeResult = true
    private var revokeDelayMillis = 0L
    private var noticeSet = 0

    /** Which step throws: the name of the event. */
    private var failing: String? = null
    private var stopDelay: CompletableDeferred<Unit>? = null
    private var stopFailure: Exception? = null
    private var blockFailure: Exception? = null

    /** Runs inside the stop of the sync, e.g. to let a remote wipe of the slot happen during the leave. */
    private var onStop: suspend () -> Unit = {}

    /** The active key of the registry at the moment the reminder notifications were removed. */
    private var activeKeyAtCancel: Int? = null

    /** The credentials of the slot of this process (read by a cancelled add only). */
    private var slotCredentials: CredentialStore = InMemoryCredentialStore()

    private fun entry(key: Int, teardown: TeardownKind? = null, lastActive: Long = 1_000L * key) =
        RegisteredAccount(key, "https://cloud.example.org", "user$key", "user$key", null, false, Instant.ofEpochMilli(lastActive), teardown)

    private var registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 1, nextKey = 3))
    private var pendingLogin: PendingLoginStore = InMemoryPendingLoginStore()

    private val control = object : SyncControl {
        override suspend fun stopAndBlock() {
            events += "stopAndBlock"
            onStop()
            stopDelay?.await()
            stopFailure?.let { throw it }
        }

        override fun block() {
            events += "block"
            blockFailure?.let { throw it }
        }

        override fun unblock() {
            events += "unblock"
        }
    }

    private var leavingFlag = false

    private fun step(name: String) {
        events += name
        if (failing == name) throw IOException("$name failed")
    }

    private fun TestScope.switcher(boundKey: Int = 1) = AccountSwitcher(
        registry = registry,
        boundKey = boundKey,
        lock = lock,
        leaving = { leavingFlag = it; events += "leaving=$it" },
        syncControl = control,
        cancelWork = { step("cancelWork") },
        cancelAlarm = { step("cancelAlarm") },
        cancelReminderNotifications = { activeKeyAtCancel = registry.state.value?.activeKey; step("cancelReminders") },
        cancelChangeNotifications = { step("cancelChanges") },
        readLastUpdateCheck = { updateCheck },
        writeLastUpdateCheck = { value ->
            events += "updateCheck=$value"
            if (failing == "writeUpdateCheck" && value == null) throw IOException("write failed")
            updateCheck = value
        },
        rescheduleReminders = { events += "reschedule" },
        applySyncInterval = { events += "interval" },
        pendingLogin = pendingLogin,
        revokeCandidate = { _, _ ->
            events += "revoke"
            if (revokeDelayMillis > 0) delay(revokeDelayMillis)
            revokeResult
        },
        onRevokeFailed = { noticeSet++ },
        restart = {
            events += "restart:active=${registry.state.value?.activeKey}"
            restarts++
            restartFailure?.let { throw it }
        },
        credentials = slotCredentials,
        abortSetup = { step("abortSetup") },
        resumeSetup = { events += "resumeSetup" },
        now = { now },
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        stopTimeout = Duration.ofSeconds(10),
        revokeTimeout = Duration.ofSeconds(5),
    )

    private val undoEvents = listOf("leaving=false", "unblock", "reschedule", "interval", "resumeSetup")

    // ---- switch (16.6) ----

    @Test
    fun `KO-07 the switch runs the steps in the agreed order, writes the registry before the restart and restarts once`() = runTest {
        val result = switcher().switchTo(2)

        assertEquals(AccountActionResult.RESTARTING, result)
        assertEquals(
            listOf(
                "abortSetup", "leaving=true", "stopAndBlock", "cancelWork", "cancelAlarm",
                "updateCheck=null", "cancelReminders", "cancelChanges", "restart:active=2",
            ),
            events,
        )
        assertEquals(1, restarts)
        val state = registry.state.value!!
        assertEquals(2, state.activeKey)
        assertEquals(now, state.accounts.single { it.key == 1 }.lastActiveAt)
        assertEquals(now, state.accounts.single { it.key == 2 }.lastActiveAt)
        assertNull(updateCheck)
        assertTrue(leavingFlag)
    }

    @Test
    fun `KO-07 after a successful switch the lock stays taken and no second operation restarts again`() = runTest {
        val s = switcher()
        assertEquals(AccountActionResult.RESTARTING, s.switchTo(2))

        assertEquals(AccountActionResult.BUSY, s.switchTo(2))
        assertEquals(AccountActionResult.BUSY, s.beginAdd())
        assertEquals(AccountActionResult.BUSY, s.cancelAdd())

        assertEquals(1, restarts)
        assertTrue(lock.isLocked)
    }

    @Test
    fun `KO-07 a failure of any step before the registry write is undone, nothing restarts and the registry is unchanged`() {
        for (failingStep in listOf("abortSetup", "cancelWork", "cancelAlarm", "writeUpdateCheck")) {
            events.clear()
            failing = failingStep
            registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 1, nextKey = 3))
            updateCheck = 1_234L
            restarts = 0
            leavingFlag = false
            val before = registry.state.value

            runTest {
                assertEquals(AccountActionResult.FAILED, switcher().switchTo(2), failingStep)
            }

            assertEquals(0, restarts, failingStep)
            assertEquals(0, registry.writeCount, failingStep)
            assertEquals(before, registry.state.value, failingStep)
            assertEquals(undoEvents, events.filter { it in undoEvents }, failingStep)
            assertTrue(events.indexOf("leaving=false") > events.indexOf(failingStep), failingStep)
            assertFalse(leavingFlag, failingStep)
            assertEquals(1_234L, updateCheck, "the time of the last update check is restored: $failingStep")
            assertFalse(lock.isLocked, "the lock is given back: $failingStep")
        }
    }

    @Test
    fun `KO-07 a failing registry write is undone as well and a later try works`() = runTest {
        registry.writeFailure = IOException("disk full")

        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))

        assertEquals(0, restarts)
        assertEquals(1, registry.state.value!!.activeKey)
        assertEquals(undoEvents, events.filter { it in undoEvents })
        assertFalse(leavingFlag)
        assertEquals(1_234L, updateCheck)
        assertFalse(lock.isLocked)

        registry.writeFailure = null
        events.clear()
        assertEquals(AccountActionResult.RESTARTING, switcher().switchTo(2))
        assertEquals(1, restarts)
    }

    @Test
    fun `KO-07 a running sync that does not stop within 10 seconds is blocked and the switch goes on`() = runTest {
        stopDelay = CompletableDeferred()

        val result = switcher().switchTo(2)

        assertEquals(AccountActionResult.RESTARTING, result)
        assertEquals(listOf("leaving=true", "stopAndBlock", "block"), events.drop(1).take(3))
        assertEquals(1, restarts)
    }

    @Test
    fun `KO-07 a failing stop falls back to block and the switch goes on, when block fails too the switch is undone`() = runTest {
        stopFailure = IOException("stop failed")

        assertEquals(AccountActionResult.RESTARTING, switcher().switchTo(2))
        assertEquals(listOf("leaving=true", "stopAndBlock", "block"), events.drop(1).take(3))

        events.clear()
        restarts = 0
        lock.unlock()
        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 1, nextKey = 3))
        blockFailure = IOException("block failed")

        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))
        assertEquals(0, restarts)
        assertEquals(undoEvents, events.filter { it in undoEvents })
        assertEquals(1, registry.state.value!!.activeKey)
    }

    @Test
    fun `KO-07 BUSY while another account operation holds the lock, nothing is touched`() = runTest {
        lock.lock()

        assertEquals(AccountActionResult.BUSY, switcher().switchTo(2))
        assertEquals(AccountActionResult.BUSY, switcher().beginAdd())

        assertTrue(events.isEmpty())
        assertFalse(leavingFlag)
        assertEquals(0, restarts)
        assertEquals(0, registry.writeCount)
    }

    @Test
    fun `KO-07 the same account, an unknown one, one in teardown and a switch while adding change nothing`() = runTest {
        assertEquals(AccountActionResult.DONE, switcher().switchTo(1))
        assertEquals(AccountActionResult.FAILED, switcher().switchTo(7))

        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2, TeardownKind.LOGOUT)), activeKey = 1, nextKey = 3))
        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))

        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 3, returnToKey = 1, nextKey = 4))
        assertEquals(AccountActionResult.FAILED, switcher(boundKey = 3).switchTo(2))

        assertTrue(events.isEmpty())
        assertEquals(0, restarts)
        assertEquals(0, registry.writeCount)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `KO-07 the caller cancelling the call does not interrupt the leave, the registry is written and the restart runs once`() = runTest {
        stopDelay = CompletableDeferred()
        val s = switcher()
        val job = launch { s.switchTo(2) }
        runCurrent()
        assertEquals(listOf("abortSetup", "leaving=true", "stopAndBlock"), events)

        job.cancel()
        stopDelay!!.complete(Unit)
        job.join()

        assertEquals(1, restarts)
        assertEquals(2, registry.state.value!!.activeKey)
        assertTrue(lock.isLocked, "the lock of a leave that restarts is never given back")
    }

    @Test
    fun `a restart that throws still gives RESTARTING, the registry is written`() = runTest {
        restartFailure = IllegalStateException("not startable")

        assertEquals(AccountActionResult.RESTARTING, switcher().switchTo(2))

        assertEquals(2, registry.state.value!!.activeKey)
    }

    // ---- add (16.7) ----

    @Test
    fun `KO-08 begin add makes the next free slot active, remembers the return target and restarts once`() = runTest {
        val result = switcher().beginAdd()

        assertEquals(AccountActionResult.RESTARTING, result)
        val state = registry.state.value!!
        assertEquals(3, state.activeKey)
        assertEquals(1, state.returnToKey)
        assertEquals(4, state.nextKey)
        assertEquals(listOf(1, 2), state.accounts.map { it.key })
        assertEquals("restart:active=3", events.last())
        assertEquals(1, restarts)
        assertEquals(
            listOf("abortSetup", "leaving=true", "stopAndBlock", "cancelWork", "cancelAlarm", "updateCheck=null", "cancelReminders", "cancelChanges"),
            events.dropLast(1),
        )
    }

    @Test
    fun `KO-08 begin add is refused while the slot has no account yet and a failing step is undone`() = runTest {
        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 2, returnToKey = 1, nextKey = 3))
        assertEquals(AccountActionResult.FAILED, switcher(boundKey = 2).beginAdd())
        assertTrue(events.isEmpty())

        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))
        failing = "cancelAlarm"
        assertEquals(AccountActionResult.FAILED, switcher().beginAdd())
        assertEquals(1, registry.state.value!!.activeKey)
        assertEquals(2, registry.state.value!!.nextKey)
        assertEquals(0, restarts)
    }

    // ---- cancel add (16.7) ----

    private fun addMode() {
        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 3, returnToKey = 2, nextKey = 4))
    }

    private fun pendingWithCandidate() {
        pendingLogin = InMemoryPendingLoginStore(
            PendingLogin(
                baseUrl = "https://cloud.example.org",
                loginUrl = "https://cloud.example.org/login/v2/flow/abc",
                pollToken = "token",
                startedAt = now,
                candidate = Credentials("https://cloud.example.org", "ben", "abcde-fghij"),
            ),
        )
    }

    @Test
    fun `KO-08 cancel add revokes the candidate before the registry write, goes back to the return target and restarts once`() = runTest {
        addMode()
        pendingWithCandidate()

        val result = switcher(boundKey = 3).cancelAdd()

        assertEquals(AccountActionResult.RESTARTING, result)
        assertEquals(
            listOf(
                "abortSetup", "leaving=true", "stopAndBlock", "cancelWork", "cancelAlarm",
                "updateCheck=null", "revoke", "cancelReminders", "cancelChanges", "restart:active=2",
            ),
            events,
        )
        val state = registry.state.value!!
        assertEquals(2, state.activeKey)
        assertNull(state.returnToKey)
        assertEquals(4, state.nextKey, "the key of the abandoned slot is never reused")
        assertEquals(listOf(1, 2), state.accounts.map { it.key })
        assertEquals(1, restarts)
        assertEquals(0, noticeSet)
    }

    @Test
    fun `KO-08 cancel add without a candidate or with an unreadable running login does not revoke and still cancels`() = runTest {
        addMode()
        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())
        assertFalse("revoke" in events)

        events.clear()
        lock.unlock()
        addMode()
        pendingLogin = object : PendingLoginStore {
            override fun load(): PendingLogin? = throw CredentialsUnavailableException()
            override fun save(login: PendingLogin) = Unit
            override fun clear() = Unit
        }
        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())
        assertFalse("revoke" in events)
        assertEquals(2, registry.state.value!!.activeKey)
        assertEquals(0, noticeSet)
    }

    @Test
    fun `KO-06 a candidate that could not be revoked, also by a timeout, sets the notice but does not stop the cancel`() = runTest {
        addMode()
        pendingWithCandidate()
        revokeResult = false
        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())
        assertEquals(1, noticeSet)
        assertEquals(2, registry.state.value!!.activeKey)

        lock.unlock()
        addMode()
        revokeResult = true
        revokeDelayMillis = 60_000
        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())
        assertEquals(2, noticeSet)
        assertEquals(2, restarts)
    }

    @Test
    fun `KO-08 cancel add is refused unless an add is running`() = runTest {
        assertEquals(AccountActionResult.FAILED, switcher().cancelAdd())

        registry = InMemoryAccountRegistryStore(AccountRegistryState(emptyList(), activeKey = null, nextKey = 4))
        assertEquals(AccountActionResult.FAILED, switcher(boundKey = 4).cancelAdd())

        assertTrue(events.isEmpty())
        assertEquals(0, restarts)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `KO-08 a failing registry write on cancel is undone and the running login stays usable`() = runTest {
        addMode()
        pendingWithCandidate()
        registry.writeFailure = IOException("disk full")

        assertEquals(AccountActionResult.FAILED, switcher(boundKey = 3).cancelAdd())

        assertEquals(0, restarts)
        assertEquals(3, registry.state.value!!.activeKey)
        assertEquals(2, registry.state.value!!.returnToKey)
        assertFalse(leavingFlag)
        assertFalse(lock.isLocked)
    }

    // ---- the setup flow is stopped first (16.6) ----

    @Test
    fun `KO-08 the setup flow is stopped first by switch, add and cancel, before any revoke and before the registry write`() = runTest {
        // Switch.
        assertEquals(AccountActionResult.RESTARTING, switcher().switchTo(2))
        assertEquals("abortSetup", events.first())
        assertFalse("resumeSetup" in events)

        // Begin add.
        events.clear()
        lock.unlock()
        registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1), entry(2)), activeKey = 1, nextKey = 3))
        assertEquals(AccountActionResult.RESTARTING, switcher().beginAdd())
        assertEquals("abortSetup", events.first())

        // Cancel add: the stop comes before the revoke of the candidate.
        events.clear()
        lock.unlock()
        addMode()
        pendingWithCandidate()
        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())
        assertEquals("abortSetup", events.first())
        assertTrue(events.indexOf("abortSetup") < events.indexOf("revoke"))
        assertTrue(events.indexOf("abortSetup") < events.indexOf("leaving=true"))
    }

    @Test
    fun `KO-08 a setup flow that cannot be stopped ends the leave before anything else is touched, and nothing is revoked`() = runTest {
        addMode()
        pendingWithCandidate()
        failing = "abortSetup"

        assertEquals(AccountActionResult.FAILED, switcher(boundKey = 3).cancelAdd())

        assertFalse("revoke" in events)
        assertFalse("leaving=true" in events)
        assertFalse("cancelWork" in events)
        assertEquals(listOf("abortSetup", "leaving=false", "unblock", "reschedule", "interval", "resumeSetup"), events.filter { it in undoEvents || it == "abortSetup" })
        assertEquals(3, registry.state.value!!.activeKey)
        assertEquals(0, restarts)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `KO-08 a failed leave takes the setup flow back`() = runTest {
        registry.writeFailure = IOException("disk full")

        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))

        assertEquals(listOf("abortSetup"), events.filter { it == "abortSetup" })
        assertEquals("resumeSetup", events.last { it in undoEvents })
    }

    @Test
    fun `KO-08 cancel add while a login was finished in the meantime revokes the credentials of the abandoned slot`() = runTest {
        addMode()
        // The promotion finished before the leave: no running login any more, the candidate is the credentials of the slot.
        slotCredentials = InMemoryCredentialStore(Credentials("https://cloud.example.org", "ben", "live-password"))

        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())

        assertEquals(1, events.count { it == "revoke" })
        assertTrue(events.indexOf("abortSetup") < events.indexOf("revoke"))
        assertEquals(2, registry.state.value!!.activeKey)
        assertEquals(0, noticeSet)
    }

    @Test
    fun `KO-08 a running login wins over the credentials of the slot, only one app password is revoked`() = runTest {
        addMode()
        pendingWithCandidate()
        slotCredentials = InMemoryCredentialStore(Credentials("https://cloud.example.org", "ben", "other"))

        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())

        assertEquals(1, events.count { it == "revoke" })
    }

    @Test
    fun `KO-08 credentials that cannot be read at the cancel are not revoked and do not stop it`() = runTest {
        addMode()
        slotCredentials = object : CredentialStore {
            override fun load(): Credentials? = throw CredentialsUnavailableException()
            override fun save(credentials: Credentials) = Unit
            override fun clear() = Unit
        }

        assertEquals(AccountActionResult.RESTARTING, switcher(boundKey = 3).cancelAdd())

        assertFalse("revoke" in events)
        assertEquals(2, registry.state.value!!.activeKey)
    }

    // ---- notifications go after the write (undo cannot bring them back) ----

    @Test
    fun `KO-07 the reminder and change notifications are removed after the registry write, before the restart`() = runTest {
        assertEquals(AccountActionResult.RESTARTING, switcher().switchTo(2))

        assertEquals(2, activeKeyAtCancel, "the registry was written when the notifications were removed")
        assertTrue(events.indexOf("cancelAlarm") < events.indexOf("cancelReminders"))
        assertTrue(events.indexOf("cancelChanges") < events.indexOf("restart:active=2"))
        assertTrue(events.indexOf("updateCheck=null") < events.indexOf("cancelReminders"))
    }

    @Test
    fun `KO-07 a failed leave does not remove any notification, so nothing is lost that the undo cannot bring back`() = runTest {
        registry.writeFailure = IOException("disk full")
        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))
        assertFalse("cancelReminders" in events)
        assertFalse("cancelChanges" in events)

        events.clear()
        registry.writeFailure = null
        failing = "cancelAlarm"
        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))
        assertFalse("cancelReminders" in events)
        assertFalse("cancelChanges" in events)
    }

    @Test
    fun `KO-07 a failing removal of the notifications after the write changes nothing, the other one and the restart still run`() = runTest {
        failing = "cancelReminders"

        assertEquals(AccountActionResult.RESTARTING, switcher().switchTo(2))

        assertEquals(1, restarts)
        assertEquals(2, registry.state.value!!.activeKey)
        assertTrue("cancelChanges" in events)
        assertTrue(lock.isLocked)
    }

    // ---- a remote wipe of the slot during the leave (16.6, 16.9) ----

    @Test
    fun `KO-07 a switch that fails while the slot is being wiped does not unblock the sync or plan reminders again`() = runTest {
        // The sync run that found the remote wipe marked the slot meanwhile: it is not active any more and has a teardown.
        onStop = {
            registry.update { AccountRegistryRules.markTeardown(it, 1, TeardownKind.REMOTE_WIPE, now) }
        }

        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))

        assertEquals(0, restarts)
        assertFalse("unblock" in events)
        assertFalse("reschedule" in events)
        assertFalse("interval" in events)
        assertFalse("resumeSetup" in events)
        assertTrue("leaving=false" in events, "the flag is cleared, the slot guard refuses the slot by the teardown")
        assertEquals(1_234L, updateCheck)
        assertFalse(lock.isLocked)
        assertEquals(TeardownKind.REMOTE_WIPE, registry.state.value!!.accounts.single { it.key == 1 }.teardown)
    }

    @Test
    fun `a failed leave of a slot without a teardown unblocks and plans again as before`() = runTest {
        registry.writeFailure = IOException("disk full")

        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))

        assertEquals(listOf("leaving=false", "unblock", "reschedule", "interval", "resumeSetup"), events.filter { it in undoEvents })
    }

    @Test
    fun `the teardown of another slot during the leave does not keep this slot blocked`() = runTest {
        // The target is logged out meanwhile: the switch finds nothing to write and fails.
        onStop = { registry.update { AccountRegistryRules.markTeardown(it, 2, TeardownKind.LOGOUT, now) } }

        assertEquals(AccountActionResult.FAILED, switcher().switchTo(2))

        // Slot 1 (this process) has no teardown: it comes back to life.
        assertEquals(listOf("leaving=false", "unblock", "reschedule", "interval", "resumeSetup"), events.filter { it in undoEvents })
    }
}
