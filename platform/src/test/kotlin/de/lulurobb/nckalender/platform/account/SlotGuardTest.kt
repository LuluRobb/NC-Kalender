package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.platform.db.SlotRefusal
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlotGuardTest {

    private fun entry(key: Int, teardown: TeardownKind? = null) =
        RegisteredAccount(key, "https://cloud.example.org", "anna", "anna", null, false, Instant.ofEpochMilli(1_000), teardown)

    @Test
    fun `KO-01 the slot is refused while the registry is missing`() {
        assertEquals(SlotRefusal.REGISTRY_MISSING, SlotGuard.refusalOf(null, 1, leaving = false))
        assertFalse(SlotGuard(InMemoryAccountRegistryStore(null), 1).available())
    }

    @Test
    fun `KO-06 the slot is refused while its own teardown is pending but not for another slot`() {
        val state = AccountRegistryState(listOf(entry(1, TeardownKind.LOGOUT), entry(2)), activeKey = 2, nextKey = 3)

        assertEquals(SlotRefusal.TEARDOWN_PENDING, SlotGuard.refusalOf(state, 1, leaving = false))
        assertNull(SlotGuard.refusalOf(state, 2, leaving = false))
    }

    @Test
    fun `KO-07 the slot is refused once the process leaves it`() {
        val store = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))
        val guard = SlotGuard(store, 1)

        assertTrue(guard.available())
        guard.leaving = true

        assertEquals(SlotRefusal.LEAVING, guard.refusal())
    }

    @Test
    fun `an empty slot without an entry is available`() {
        val state = AccountRegistryState(emptyList(), activeKey = null, nextKey = 4)

        assertNull(SlotGuard.refusalOf(state, 4, leaving = false))
    }
}
