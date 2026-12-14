package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.model.account.AccountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RegistryMirrorTest {

    private fun record(state: AccountState = AccountState.ACTIVE, user: String = "anna", createdAt: Long = 5_000) = AccountRecord(
        serverUrl = "https://nextcloud.example.org",
        loginName = user,
        userId = user,
        displayName = "Anna Muster",
        principalHref = "/p",
        calendarHomeHref = "/c",
        userAddresses = emptyList(),
        defaultCalendarHref = null,
        lastUsedCalendarHref = null,
        serverVersion = null,
        state = state,
        createdAt = Instant.ofEpochMilli(createdAt),
    )

    private fun entry(key: Int, teardown: TeardownKind? = null) =
        RegisteredAccount(key, "https://nextcloud.example.org", "u$key", "u$key", null, false, Instant.ofEpochMilli(1_000), teardown)

    @Test
    fun `KO-01 a newly set up account enters the registry through the mirror and the return target is cleared`() = runTest {
        // Add mode: slot 2 is active and empty, returnTo points to slot 1.
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 2, returnToKey = 1, nextKey = 3))
        var row: AccountRecord? = null
        val mirror = RegistryMirror(2, registry, flowOf(Unit), { row })

        mirror.mirrorOnce()
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })

        row = record()
        mirror.mirrorOnce()

        val state = registry.state.value!!
        assertEquals(listOf(1, 2), state.accounts.map { it.key })
        assertEquals(2, state.activeKey)
        assertNull(state.returnToKey)
        assertEquals(3, state.nextKey)
    }

    @Test
    fun `the first account of a fresh install enters the registry`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState())

        RegistryMirror(1, registry, flowOf(Unit), { record() }).mirrorOnce()

        assertEquals(1, registry.state.value!!.activeKey)
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
        assertEquals(2, registry.state.value!!.nextKey)
    }

    @Test
    fun `a change of the account row is copied into the entry`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))
        val changes = MutableSharedFlow<Unit>()
        var row = record(user = "u1")
        RegistryMirror(1, registry, changes, { row }).start(backgroundScope)
        runCurrent()

        changes.emit(Unit)
        runCurrent()
        assertEquals(false, registry.state.value!!.accounts[0].authInvalid)

        row = record(state = AccountState.AUTH_INVALID, user = "u1")
        changes.emit(Unit)
        runCurrent()

        assertEquals(true, registry.state.value!!.accounts[0].authInvalid)
    }

    @Test
    fun `DA-01 the cached server color stays when the row is mirrored again`() = runTest {
        val blue = 0xFF00679E.toInt()
        val withColor = entry(1).copy(serverColor = blue)
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(withColor), activeKey = 1, nextKey = 2))

        // The row changed (login state, display name): everything of the entry follows except the color and the last use.
        RegistryMirror(1, registry, flowOf(Unit), { record(state = AccountState.AUTH_INVALID, user = "u1") }).mirrorOnce()

        val mirrored = registry.state.value!!.accounts.single()
        assertEquals(true, mirrored.authInvalid)
        assertEquals(blue, mirrored.serverColor)
        assertEquals(withColor.lastActiveAt, mirrored.lastActiveAt)
    }

    @Test
    fun `no row means no change, an entry is removed only by the teardown`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))
        val before = registry.state.value

        RegistryMirror(1, registry, flowOf(Unit), { null }).mirrorOnce()

        assertEquals(before, registry.state.value)
        assertEquals(0, registry.writeCount)
    }

    @Test
    fun `an entry in teardown is left alone`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1, TeardownKind.LOGOUT), entry(2)), activeKey = 2, nextKey = 3))
        val before = registry.state.value

        RegistryMirror(1, registry, flowOf(Unit), { record() }).mirrorOnce()

        assertEquals(before, registry.state.value)
    }

    @Test
    fun `a row of a slot that is not the bound one does not create an entry`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))

        RegistryMirror(7, registry, flowOf(Unit), { record() }).mirrorOnce()

        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
    }

    @Test
    fun `an unchanged entry writes nothing again`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState())
        val mirror = RegistryMirror(1, registry, flowOf(Unit), { record() })

        mirror.mirrorOnce()
        val state = registry.state.value
        mirror.mirrorOnce()

        assertEquals(state, registry.state.value)
    }

    @Test
    fun `a failing registry write is tried again after the pause and then succeeds`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState())
        registry.writeFailure = IOException("disk full")
        val mirror = RegistryMirror(1, registry, flowOf(Unit), { record() }, retryDelaysMillis = listOf(1_000, 5_000))

        val job = launch { mirror.mirrorOnce() }
        runCurrent()
        assertTrue(registry.state.value!!.accounts.isEmpty())

        registry.writeFailure = null
        advanceUntilIdle()

        job.join()
        assertEquals(listOf(1), registry.state.value!!.accounts.map { it.key })
    }

    @Test
    fun `a write that keeps failing gives up after the last retry and leaves the registry unchanged`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState())
        registry.writeFailure = IOException("disk full")

        RegistryMirror(1, registry, flowOf(Unit), { record() }, retryDelaysMillis = listOf(10, 10)).mirrorOnce()

        assertEquals(AccountRegistryState(), registry.state.value)
    }

    @Test
    fun `cancellation passes through the mirror`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState())

        assertFailsWith<CancellationException> {
            RegistryMirror(1, registry, flowOf(Unit), { throw CancellationException("stop") }).mirrorOnce()
        }
    }

    @Test
    fun `a second start does nothing`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState())
        var reads = 0
        val mirror = RegistryMirror(1, registry, flowOf(Unit), { reads++; record() })

        mirror.start(backgroundScope)
        mirror.start(backgroundScope)
        runCurrent()

        assertEquals(1, reads)
    }
}
