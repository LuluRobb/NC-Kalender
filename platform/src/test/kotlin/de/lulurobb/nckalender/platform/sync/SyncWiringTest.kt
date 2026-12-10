package de.lulurobb.nckalender.platform.sync

import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.SyncControl
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.platform.FakeKeyValueStore
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncWiringTest {

    private val calls = mutableListOf<String>()

    private val delegate = object : SyncScheduler {
        override fun requestSoon(trigger: SyncTrigger) {
            calls += "work:${trigger.name}"
        }

        override fun setInterval(interval: SyncInterval) {
            calls += "interval:${interval.name}"
        }

        override fun cancelAll() {
            calls += "cancel"
        }
    }

    @Test
    fun `7-9 sync soon sets the coordinator flag first and then queues the work`() {
        val scheduler = CoordinatedSyncScheduler(delegate) { calls += "run:${it.name}" }

        scheduler.requestSoon(SyncTrigger.LOCAL_CHANGE)

        assertEquals(listOf("run:LOCAL_CHANGE", "work:LOCAL_CHANGE"), calls)
    }

    @Test
    fun `interval and cancel go to the work scheduler only`() {
        val scheduler = CoordinatedSyncScheduler(delegate) { calls += "run" }

        scheduler.setInterval(SyncInterval.MIN_15)
        scheduler.cancelAll()

        assertEquals(listOf("interval:MIN_15", "cancel"), calls)
    }

    @Test
    fun `the sync control proxy asks its target only when called`() = runTest {
        var asked = 0
        val target = object : SyncControl {
            override suspend fun stopAndBlock() {
                calls += "stop"
            }

            override fun block() {
                calls += "block"
            }

            override fun unblock() {
                calls += "unblock"
            }
        }
        val proxy = LazySyncControl(initialised = { true }) { asked++; target }
        assertEquals(0, asked)

        proxy.block()
        proxy.stopAndBlock()
        proxy.unblock()

        assertEquals(listOf("block", "stop", "unblock"), calls)
        assertEquals(3, asked)
    }

    private class Inner(val outcome: AuthRejectionOutcome) : AuthRejectionHandler {
        override suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome = outcome

        override suspend fun credentialsForRun(): Credentials? = null
    }

    private val credentials = Credentials("https://cloud.example.org", "anna", "pw")

    @Test
    fun `B1 a wipe found by a run asks for the restart`() = runTest {
        for (outcome in listOf(AuthRejectionOutcome.WIPED, AuthRejectionOutcome.WIPE_INCOMPLETE)) {
            var restarts = 0
            val handler = RestartingAuthHandler(Inner(outcome)) { restarts++ }

            assertEquals(outcome, handler.authenticationRejected(credentials))
            assertEquals(1, restarts)
        }
    }

    @Test
    fun `other outcomes do not restart and the credentials pass through`() = runTest {
        var restarts = 0
        for (outcome in listOf(AuthRejectionOutcome.MARKED_INVALID, AuthRejectionOutcome.ALREADY_HANDLED, AuthRejectionOutcome.TRY_LATER)) {
            assertEquals(outcome, RestartingAuthHandler(Inner(outcome)) { restarts++ }.authenticationRejected(credentials))
        }

        assertEquals(0, restarts)
        assertNull(RestartingAuthHandler(Inner(AuthRejectionOutcome.NO_ACCOUNT)) { restarts++ }.credentialsForRun())
    }

    // ---- version store (M5) ----

    @Test
    fun `M5 the version store remembers the version in the preferences file`() {
        val values = FakeKeyValueStore()
        val store = PrefsSyncVersionStore(values)
        assertNull(store.lastSeen())

        store.remember("0.1.0-dev")

        assertEquals("0.1.0-dev", store.lastSeen())
        assertEquals("0.1.0-dev", PrefsSyncVersionStore(values).lastSeen())
        assertEquals("nck_sync_state", PrefsSyncVersionStore.FILE_NAME)
        assertEquals("last_seen_version", PrefsSyncVersionStore.KEY_LAST_SEEN)
    }

    @Test
    fun `a newer version replaces the older one`() {
        val store = PrefsSyncVersionStore(FakeKeyValueStore(mapOf(PrefsSyncVersionStore.KEY_LAST_SEEN to "0.1.0")))
        store.remember("0.2.0")

        assertEquals("0.2.0", store.lastSeen())
    }

    @Test
    fun `a stored value of the wrong type reads as none`() {
        assertNull(PrefsSyncVersionStore(FakeKeyValueStore(mapOf(PrefsSyncVersionStore.KEY_LAST_SEEN to 5))).lastSeen())
    }

    @Test
    fun `m3 the sync control proxy does nothing while the coordinator does not exist`() = runTest {
        var asked = 0
        val proxy = LazySyncControl(initialised = { false }) {
            asked++
            error("must not be asked")
        }

        proxy.block()
        proxy.unblock()
        proxy.stopAndBlock()

        assertEquals(0, asked)
    }
}
