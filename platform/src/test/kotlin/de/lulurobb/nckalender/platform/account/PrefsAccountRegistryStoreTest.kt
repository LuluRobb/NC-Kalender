package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.platform.FakeKeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrefsAccountRegistryStoreTest {

    private val values = FakeKeyValueStore()

    private fun openStore(v: FakeKeyValueStore = values) = PrefsAccountRegistryStore(v, Dispatchers.Unconfined)

    private fun account(
        key: Int,
        user: String = "anna",
        displayName: String? = "Anna Muster",
        teardown: TeardownKind? = null,
        color: Int? = null,
        lastActive: Instant = Instant.ofEpochMilli(1_797_000_000_000L),
    ) = RegisteredAccount(key, "https://nextcloud.example.org", user, user, displayName, false, lastActive, teardown, color)

    private val full = AccountRegistryState(
        accounts = listOf(
            account(1),
            account(2, user = "ben", displayName = null, teardown = TeardownKind.REMOTE_WIPE, color = -16750690).copy(authInvalid = true),
            account(3, user = "carla", teardown = TeardownKind.LOGOUT, color = 0),
        ),
        activeKey = 1,
        returnToKey = 2,
        nextKey = 4,
    )

    @Test
    fun `KO-01 no value reads as no registry`() {
        assertNull(openStore().state.value)
    }

    @Test
    fun `initialise writes the registry and a new store reads the same state back`() = runTest {
        openStore().initialise(full)

        assertEquals(full, openStore().state.value)
        assertEquals(1, values.writeCount)
    }

    @Test
    fun `the round trip keeps every field including the nullable ones`() = runTest {
        openStore().initialise(full)

        val read = openStore().state.value!!
        assertEquals(null, read.accounts[1].displayName)
        assertEquals(true, read.accounts[1].authInvalid)
        assertEquals(TeardownKind.REMOTE_WIPE, read.accounts[1].teardown)
        assertEquals(-16750690, read.accounts[1].serverColor)
        assertEquals(0, read.accounts[2].serverColor)
        assertNull(read.accounts[0].serverColor)
        assertEquals(1, read.activeKey)
        assertEquals(2, read.returnToKey)
        assertEquals(4, read.nextKey)
    }

    @Test
    fun `an empty registry with no active key round trips`() = runTest {
        val empty = AccountRegistryState(nextKey = 5)
        openStore().initialise(empty)

        assertEquals(empty, openStore().state.value)
    }

    @Test
    fun `the time of the last use is stored in epoch milliseconds and cut to them`() = runTest {
        val store = openStore()
        store.initialise(AccountRegistryState(listOf(account(1, lastActive = Instant.ofEpochSecond(1_797_000_000, 123_456_789))), 1, null, 2))

        val json = values.values["registry"] as String
        assertTrue(json.contains("\"lastActiveAt\":1797000000123"), json)
        assertEquals(Instant.ofEpochMilli(1_797_000_000_123L), store.state.value!!.accounts[0].lastActiveAt)
        assertEquals(store.state.value, openStore().state.value)
    }

    @Test
    fun `the value carries a version and no secret`() = runTest {
        openStore().initialise(full)

        val json = values.values["registry"] as String
        assertTrue(json.contains("\"version\":1"), json)
        assertFalse(json.contains("password", ignoreCase = true))
    }

    @Test
    fun `initialise keeps an existing registry`() = runTest {
        val store = openStore()
        store.initialise(full)

        store.initialise(AccountRegistryState())

        assertEquals(full, store.state.value)
        assertEquals(1, values.writeCount)
    }

    @Test
    fun `update writes the transformed state and publishes it after the write`() = runTest {
        val store = openStore()
        store.initialise(full)

        store.update { it.copy(activeKey = 2, returnToKey = null) }

        assertEquals(2, store.state.value!!.activeKey)
        assertEquals(2, openStore().state.value!!.activeKey)
        assertEquals(2, values.writeCount)
    }

    @Test
    fun `update without a registry throws`() = runTest {
        assertFailsWith<IllegalStateException> { openStore().update { it } }
    }

    @Test
    fun `a transform that changes nothing writes nothing`() = runTest {
        val store = openStore()
        store.initialise(full)

        store.update { it }

        assertEquals(1, values.writeCount)
    }

    @Test
    fun `KO-06 a failing write leaves the state and the stored value unchanged`() = runTest {
        val store = openStore()
        store.initialise(full)
        val stored = values.values["registry"]

        values.writeFailure = IOException("disk full")
        assertFailsWith<IOException> { store.update { it.copy(activeKey = 2) } }

        assertEquals(full, store.state.value)
        assertEquals(stored, values.values["registry"])
        // The next write works and sees the old state.
        values.writeFailure = null
        store.update { it.copy(activeKey = 3) }
        assertEquals(3, store.state.value!!.activeKey)
        assertEquals(full.returnToKey, store.state.value!!.returnToKey)
    }

    @Test
    fun `a failing initialise leaves no registry and the next one works`() = runTest {
        val store = openStore()
        values.writeFailure = IOException("disk full")

        assertFailsWith<IOException> { store.initialise(full) }
        assertNull(store.state.value)
        assertNull(values.values["registry"])

        values.writeFailure = null
        store.initialise(full)
        assertNotNull(store.state.value)
    }

    @Test
    fun `16-12 a damaged value reads as no registry and initialise replaces it`() = runTest {
        val damaged = listOf(
            "", "not json", "[]", "{}", "{\"version\":2,\"activeKey\":null,\"returnToKey\":null,\"nextKey\":1,\"accounts\":[]}",
            "{\"version\":1,\"activeKey\":\"x\",\"returnToKey\":null,\"nextKey\":1,\"accounts\":[]}",
            "{\"version\":1,\"activeKey\":null,\"returnToKey\":null,\"nextKey\":0,\"accounts\":[]}",
            "{\"version\":1,\"activeKey\":null,\"returnToKey\":null,\"nextKey\":1,\"accounts\":{}}",
            "{\"version\":1,\"activeKey\":null,\"returnToKey\":null,\"nextKey\":1,\"accounts\":[{\"key\":1}]}",
            "{\"version\":1,\"activeKey\":0,\"returnToKey\":null,\"nextKey\":1,\"accounts\":[]}",
        )
        for (text in damaged) {
            val v = FakeKeyValueStore(mapOf("registry" to text))
            val store = openStore(v)
            assertNull(store.state.value, text)

            store.initialise(full)

            assertEquals(full, store.state.value, text)
            assertEquals(full, openStore(v).state.value, text)
        }
    }

    @Test
    fun `a value of the wrong type reads as no registry`() {
        assertNull(openStore(FakeKeyValueStore(mapOf("registry" to 5))).state.value)
    }

    @Test
    fun `an entry with the same key twice reads as damaged`() {
        val twice = RegistryJson.encode(AccountRegistryState(listOf(account(1), account(1, user = "ben")), 1, null, 2))

        assertNull(RegistryJson.decode(twice))
    }

    @Test
    fun `an unknown teardown value or a wrong field type reads as damaged`() {
        val good = RegistryJson.encode(AccountRegistryState(listOf(account(1)), 1, null, 2))

        assertNotNull(RegistryJson.decode(good))
        assertNull(RegistryJson.decode(good.replace("\"teardown\":null", "\"teardown\":\"SOMETHING\"")))
        assertNull(RegistryJson.decode(good.replace("\"authInvalid\":false", "\"authInvalid\":\"false\"")))
        assertNull(RegistryJson.decode(good.replace("\"lastActiveAt\":1797000000000", "\"lastActiveAt\":\"x\"")))
    }

    @Test
    fun `an entry without the field serverColor reads as null and a next key that is too low is raised`() {
        val text = "{\"version\":1,\"activeKey\":5,\"returnToKey\":null,\"nextKey\":2,\"accounts\":[" +
            "{\"key\":5,\"server\":\"https://nextcloud.example.org\",\"loginName\":\"a\",\"userId\":\"a\",\"displayName\":null," +
            "\"authInvalid\":false,\"lastActiveAt\":1,\"teardown\":null}]}"

        val state = RegistryJson.decode(text)!!

        assertNull(state.accounts[0].serverColor)
        assertEquals(6, state.nextKey)
    }

    @Test
    fun `the state flow reflects a concurrent reader of the same file`() = runTest {
        openStore().initialise(full)

        val second = openStore()
        second.update { it.copy(activeKey = null) }

        assertNull(second.state.value!!.activeKey)
        assertNull(openStore().state.value!!.activeKey)
    }
}
