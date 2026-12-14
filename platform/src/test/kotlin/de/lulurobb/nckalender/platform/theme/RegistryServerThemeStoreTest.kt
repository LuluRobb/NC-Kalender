package de.lulurobb.nckalender.platform.theme

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.core.account.RegistryTeardownMarker
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.platform.FakeKeyValueStore
import de.lulurobb.nckalender.platform.account.PrefsAccountRegistryStore
import de.lulurobb.nckalender.platform.account.RegistryMirror
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** DA-01, architektur 9.5, 16.3: the server color as a field of the registry entry of the slot. */
@OptIn(ExperimentalCoroutinesApi::class)
class RegistryServerThemeStoreTest {

    private val blue = 0xFF00679E.toInt()
    private val red = 0xFFCC0000.toInt()

    private fun entry(key: Int, color: Int? = null, teardown: TeardownKind? = null) =
        RegisteredAccount(key, "https://nextcloud.example.org", "u$key", "u$key", null, false, Instant.ofEpochMilli(1_000), teardown, color)

    private fun registryOf(vararg entries: RegisteredAccount, active: Int? = entries.firstOrNull()?.key) =
        InMemoryAccountRegistryStore(AccountRegistryState(entries.toList(), activeKey = active, nextKey = (entries.maxOfOrNull { it.key } ?: 0) + 1))

    private fun TestScope.storeOf(registry: InMemoryAccountRegistryStore, key: Int) = RegistryServerThemeStore(registry, key, backgroundScope)

    @Test
    fun `the cached color is known synchronously at construction`() = runTest {
        val registry = registryOf(entry(1, color = blue), entry(2, color = red), active = 2)

        // No collector and no scheduler run: the first read already has the value of the slot.
        assertEquals(red, storeOf(registry, 2).color.value)
        assertEquals(blue, storeOf(registry, 1).color.value)
    }

    @Test
    fun `no registry, no entry, no color and an entry in teardown read as none`() = runTest {
        assertNull(storeOf(InMemoryAccountRegistryStore(null), 1).color.value)
        assertNull(storeOf(registryOf(entry(1, color = blue)), 5).color.value)
        assertNull(storeOf(registryOf(entry(1)), 1).color.value)
        assertNull(storeOf(registryOf(entry(1, color = blue, teardown = TeardownKind.LOGOUT), entry(2), active = 2), 1).color.value)
    }

    @Test
    fun `a write sets the color of the slot only, a null write deletes it`() = runTest {
        val registry = registryOf(entry(1, color = red), entry(2))
        val store = storeOf(registry, 2)

        store.write(blue)
        runCurrent()

        assertEquals(blue, store.color.value)
        assertEquals(blue, registry.state.value!!.accounts.first { it.key == 2 }.serverColor)
        assertEquals(red, registry.state.value!!.accounts.first { it.key == 1 }.serverColor, "the other account is untouched")

        store.write(null)
        runCurrent()

        assertNull(store.color.value)
        assertNull(registry.state.value!!.accounts.first { it.key == 2 }.serverColor)
    }

    @Test
    fun `a write for an entry that does not exist yet or is in teardown changes nothing`() = runTest {
        val registry = registryOf(entry(1), entry(2, teardown = TeardownKind.REMOTE_WIPE), active = 1)
        val before = registry.state.value

        assertFalse(storeOf(registry, 3).write(blue))
        assertFalse(storeOf(registry, 2).write(blue))
        assertFalse(storeOf(registry, 3).write(null), "a none write is no write either: the entry is missing")
        assertFalse(storeOf(registry, 2).write(null))
        runCurrent()

        assertEquals(before, registry.state.value)
    }

    @Test
    fun `a write reports true for a ready entry, also when it holds the color already`() = runTest {
        val registry = registryOf(entry(1), entry(2, color = red), active = 1)

        assertTrue(storeOf(registry, 1).write(blue))
        assertTrue(storeOf(registry, 1).write(blue), "unchanged")
        assertTrue(storeOf(registry, 2).write(red), "unchanged")
        assertTrue(storeOf(registry, 1).write(null))
        runCurrent()

        assertNull(registry.state.value!!.accounts.first { it.key == 1 }.serverColor)
    }

    @Test
    fun `a failing registry write throws and leaves the color as it was`() = runTest {
        val registry = registryOf(entry(1, color = red))
        val store = storeOf(registry, 1)
        registry.writeFailure = IOException("disk")

        assertFailsWith<IOException> { store.write(blue) }
        runCurrent()

        assertEquals(red, store.color.value)
    }

    @Test
    fun `the color goes with the entry when its logout finishes`() = runTest {
        val registry = registryOf(entry(1, color = blue), entry(2, color = red), active = 2)
        val store = storeOf(registry, 1)
        val marker = RegistryTeardownMarker(registry, 1)

        marker.mark(TeardownKind.LOGOUT)
        runCurrent()
        assertNull(store.color.value, "an account in teardown has no color")

        marker.complete()
        runCurrent()
        assertNull(store.color.value)
        assertEquals(listOf(2), registry.state.value!!.accounts.map { it.key })
    }

    @Test
    fun `the color is durable in the registry file and a new process reads it at construction`() = runTest {
        val file = FakeKeyValueStore()
        val registry = PrefsAccountRegistryStore(file, Dispatchers.Unconfined)
        registry.initialise(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))

        RegistryServerThemeStore(registry, 1, backgroundScope).write(blue)

        val reopened = PrefsAccountRegistryStore(file, Dispatchers.Unconfined)
        assertEquals(blue, RegistryServerThemeStore(reopened, 1, backgroundScope).color.value)
        assertEquals(blue, reopened.state.value!!.accounts.single().serverColor)
    }

    @Test
    fun `DA-01 the mirror of the account row keeps the color that the service stored`() = runTest {
        val file = FakeKeyValueStore()
        val registry = PrefsAccountRegistryStore(file, Dispatchers.Unconfined)
        registry.initialise(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))
        val store = RegistryServerThemeStore(registry, 1, backgroundScope)
        store.write(blue)

        RegistryMirror(1, registry, flowOf(Unit), { row(AccountState.AUTH_INVALID) }).mirrorOnce()
        RegistryMirror(1, registry, flowOf(Unit), { row(AccountState.ACTIVE) }).mirrorOnce()

        assertEquals(blue, PrefsAccountRegistryStore(file, Dispatchers.Unconfined).state.value!!.accounts.single().serverColor)
    }

    private fun row(state: AccountState) = AccountRecord(
        serverUrl = "https://nextcloud.example.org",
        loginName = "u1",
        userId = "u1",
        displayName = "Name",
        principalHref = "/p",
        calendarHomeHref = "/c",
        userAddresses = emptyList(),
        defaultCalendarHref = null,
        lastUsedCalendarHref = null,
        serverVersion = null,
        state = state,
        createdAt = Instant.ofEpochMilli(5_000),
    )
}
