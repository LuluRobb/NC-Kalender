package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** KO-01, KO-06 to KO-10, KO-11: every transition of the account registry and the invariants that hold after each of them. */
class AccountRegistryRulesTest {

    private val t0 = Instant.parse("2026-01-01T00:00:00Z")
    private fun at(seconds: Long): Instant = t0.plusSeconds(seconds)

    private fun serverOf(key: Int) = "https://example.org/n$key"

    private fun entry(
        key: Int,
        lastActive: Long = key.toLong(),
        teardown: TeardownKind? = null,
        server: String = serverOf(key),
        userId: String = "user$key",
        authInvalid: Boolean = false,
        serverColor: Int? = null,
    ) = RegisteredAccount(key, server, "login$key", userId, "Name $key", authInvalid, at(lastActive), teardown, serverColor)

    private fun registry(active: Int?, vararg entries: RegisteredAccount, returnTo: Int? = null, next: Int? = null) =
        AccountRegistryState(entries.toList(), active, returnTo, next ?: ((entries.map { it.key } + listOfNotNull(active, returnTo)).maxOrNull() ?: 0) + 1)

    private fun record(
        userId: String = "user",
        server: String = "https://cloud.example.org",
        state: AccountState = AccountState.ACTIVE,
        created: Instant = t0,
    ) = AccountRecord(
        serverUrl = server, loginName = "login", userId = userId, displayName = "Display", principalHref = "/p/", calendarHomeHref = "/c/",
        userAddresses = emptyList(), defaultCalendarHref = null, lastUsedCalendarHref = null, serverVersion = null, state = state, createdAt = created,
    )

    // ---- boundKey ----

    @Test
    fun `KO-01 the bound key is the active key, else the next free key, and 1 while no registry exists`() {
        assertEquals(1, AccountRegistryRules.boundKey(null))
        assertEquals(1, AccountRegistryRules.boundKey(AccountRegistryState()))
        assertEquals(2, AccountRegistryRules.boundKey(registry(2, entry(2))))
        assertEquals(4, AccountRegistryRules.boundKey(registry(null, entry(2), entry(3))))
        assertEquals(7, AccountRegistryRules.boundKey(AccountRegistryState(activeKey = null, nextKey = 7)))
    }

    // ---- beginAdd / cancelAdd ----

    @Test
    fun `KO-08 beginAdd makes the next key active, remembers the account to return to and moves the counter`() {
        val state = registry(1, entry(1), entry(2))
        val added = AccountRegistryRules.beginAdd(state)
        assertEquals(3, added.activeKey)
        assertEquals(1, added.returnToKey)
        assertEquals(4, added.nextKey)
        assertEquals(state.accounts, added.accounts, "no entry for the new slot yet")
        assertEquals(3, AccountRegistryRules.boundKey(added))
    }

    @Test
    fun `KO-08 beginAdd without an active account has nothing to return to`() {
        val added = AccountRegistryRules.beginAdd(AccountRegistryState())
        assertEquals(1, added.activeKey)
        assertNull(added.returnToKey)
        assertEquals(2, added.nextKey)
    }

    @Test
    fun `KO-08 a second add keeps the earlier return target and leaves the abandoned slot to the sweep`() {
        val once = AccountRegistryRules.beginAdd(registry(1, entry(1)))
        val twice = AccountRegistryRules.beginAdd(once)
        assertEquals(3, twice.activeKey)
        assertEquals(1, twice.returnToKey)
        assertEquals(4, twice.nextKey)
        assertEquals(setOf(2), AccountRegistryRules.orphanKeys(twice, AccountRegistryRules.boundKey(twice), setOf(1, 2, 3)))
    }

    @Test
    fun `KO-08 cancelAdd returns to the previous account and never reuses the abandoned key`() {
        val added = AccountRegistryRules.beginAdd(registry(1, entry(1), entry(2)))
        val cancelled = AccountRegistryRules.cancelAdd(added)
        assertEquals(1, cancelled.activeKey)
        assertNull(cancelled.returnToKey)
        assertEquals(4, cancelled.nextKey)
        assertEquals(setOf(3), AccountRegistryRules.orphanKeys(cancelled, 1, setOf(1, 2, 3)))
    }

    @Test
    fun `KO-08 cancelAdd falls back to the most recently used account when the return target is gone, else to none`() {
        val added = AccountRegistryRules.beginAdd(registry(1, entry(1, lastActive = 5), entry(2, lastActive = 9), entry(3, lastActive = 7)))
        val gone = AccountRegistryRules.markTeardown(added, 1, TeardownKind.LOGOUT, at(100))
        assertNull(gone.returnToKey, "a return target in teardown is dropped")
        assertEquals(2, AccountRegistryRules.cancelAdd(gone).activeKey)

        val onlyOne = AccountRegistryRules.beginAdd(registry(1, entry(1)))
        val none = AccountRegistryRules.cancelAdd(AccountRegistryRules.completeTeardown(onlyOne, 1))
        assertNull(none.activeKey)
        assertEquals(3, none.nextKey)
    }

    @Test
    fun `KO-08 cancelAdd does nothing while no add is in progress`() {
        val state = registry(1, entry(1))
        assertSame(state, AccountRegistryRules.cancelAdd(state))
        val empty = AccountRegistryState()
        assertSame(empty, AccountRegistryRules.cancelAdd(empty))
    }

    // ---- switchTo ----

    @Test
    fun `KO-07 switching makes the target active and stamps the last use of both accounts`() {
        val state = registry(1, entry(1, lastActive = 10), entry(2, lastActive = 5), entry(3, lastActive = 1))
        val switched = AccountRegistryRules.switchTo(state, 2, at(500))
        assertEquals(2, switched.activeKey)
        assertNull(switched.returnToKey)
        assertEquals(at(500), switched.accounts.first { it.key == 2 }.lastActiveAt)
        assertEquals(at(500), switched.accounts.first { it.key == 1 }.lastActiveAt)
        assertEquals(at(1), switched.accounts.first { it.key == 3 }.lastActiveAt)
        assertEquals(state.nextKey, switched.nextKey)
    }

    @Test
    fun `KO-07 switching is refused for an unknown account, one in teardown, and the active one`() {
        val state = registry(1, entry(1), entry(2), entry(3, teardown = TeardownKind.LOGOUT))
        assertSame(state, AccountRegistryRules.switchTo(state, 9, at(1)))
        assertSame(state, AccountRegistryRules.switchTo(state, 3, at(1)))
        assertSame(state, AccountRegistryRules.switchTo(state, 1, at(1)))
    }

    @Test
    fun `KO-07 switching away while an add is running ends the add`() {
        val added = AccountRegistryRules.beginAdd(registry(1, entry(1), entry(2)))
        val switched = AccountRegistryRules.switchTo(added, 2, at(50))
        assertEquals(2, switched.activeKey)
        assertNull(switched.returnToKey)
        assertEquals(setOf(3), AccountRegistryRules.orphanKeys(switched, 2, setOf(1, 2, 3)))
    }

    // ---- mirror ----

    @Test
    fun `KO-01 the first account enters the registry through the mirror and becomes active`() {
        val mirrored = AccountRegistryRules.mirror(AccountRegistryState(), 1, record(created = at(42)))
        val account = mirrored.accounts.single()
        assertEquals(1, account.key)
        assertEquals("user", account.userId)
        assertEquals("Display", account.displayName)
        assertFalse(account.authInvalid)
        assertEquals(at(42), account.lastActiveAt)
        assertNull(account.teardown)
        assertNull(account.serverColor)
        assertEquals(1, mirrored.activeKey)
        assertEquals(2, mirrored.nextKey)
    }

    @Test
    fun `KO-08 a finished add creates the entry of the new slot and clears the return target`() {
        val added = AccountRegistryRules.beginAdd(registry(1, entry(1)))
        val mirrored = AccountRegistryRules.mirror(added, 2, record(userId = "other"))
        assertEquals(listOf(1, 2), mirrored.accounts.map { it.key })
        assertEquals(2, mirrored.activeKey)
        assertNull(mirrored.returnToKey)
        assertEquals(3, mirrored.nextKey)
    }

    @Test
    fun `KO-01 a mirror updates a known entry and keeps its last use and server color`() {
        val state = registry(1, entry(1, lastActive = 77, serverColor = 0x112233))
        val mirrored = AccountRegistryRules.mirror(state, 1, record(userId = "user1", server = "https://moved.example.org", state = AccountState.AUTH_INVALID))
        val account = mirrored.accounts.single()
        assertEquals("https://moved.example.org", account.server)
        assertTrue(account.authInvalid)
        assertEquals(at(77), account.lastActiveAt)
        assertEquals(0x112233, account.serverColor)
        assertEquals(1, mirrored.activeKey)
        val back = AccountRegistryRules.mirror(mirrored, 1, record(userId = "user1", state = AccountState.ACTIVE))
        assertFalse(back.accounts.single().authInvalid)
    }

    @Test
    fun `DA-01 the server color is set and deleted on a ready entry only`() {
        val blue = 0xFF00679E.toInt()
        val state = registry(1, entry(1), entry(2, serverColor = 0x112233, teardown = TeardownKind.LOGOUT))

        val set = AccountRegistryRules.setServerColor(state, 1, blue)
        assertEquals(blue, set.accounts.first { it.key == 1 }.serverColor)
        assertEquals(state.accounts.first { it.key == 2 }, set.accounts.first { it.key == 2 })
        assertNull(AccountRegistryRules.setServerColor(set, 1, null).accounts.first { it.key == 1 }.serverColor)

        assertSame(state, AccountRegistryRules.setServerColor(state, 1, null), "nothing to write")
        assertSame(set, AccountRegistryRules.setServerColor(set, 1, blue), "nothing to write")
        assertSame(state, AccountRegistryRules.setServerColor(state, 9, blue), "an unknown account has no place for it")
        assertSame(state, AccountRegistryRules.setServerColor(state, 2, blue), "an account in teardown is left alone")
    }

    @Test
    fun `DA-01 the server color goes with the entry and a re-added slot starts without one`() {
        val state = registry(1, entry(1, serverColor = 0x112233), entry(2))
        val after = AccountRegistryRules.completeTeardown(state, 1)
        assertNull(after.accounts.firstOrNull { it.key == 1 })
        val again = AccountRegistryRules.mirror(AccountRegistryRules.beginAdd(after), 3, record(userId = "new"))
        assertNull(again.accounts.first { it.key == 3 }.serverColor)
    }

    @Test
    fun `KO-01 a mirror of no row, of another slot than the bound one, or of an entry in teardown changes nothing`() {
        val state = registry(1, entry(1), entry(2, teardown = TeardownKind.LOGOUT))
        assertSame(state, AccountRegistryRules.mirror(state, 1, null))
        assertSame(state, AccountRegistryRules.mirror(state, 5, record()), "a slot that is not bound never creates an entry")
        assertSame(state, AccountRegistryRules.mirror(state, 2, record(userId = "x")), "an entry in teardown is left alone")
        val noActive = registry(null, entry(1), next = 3)
        assertSame(noActive, AccountRegistryRules.mirror(noActive, 2, record()), "only the next free key (3) may be created")
    }

    @Test
    fun `KO-08 a stale mirror of an old slot during an add keeps the add running`() {
        val added = AccountRegistryRules.beginAdd(registry(1, entry(1)))
        val mirrored = AccountRegistryRules.mirror(added, 1, record(userId = "user1"))
        assertEquals(added.activeKey, mirrored.activeKey)
        assertEquals(1, mirrored.returnToKey)
    }

    // ---- markTeardown / completeTeardown ----

    @Test
    fun `KO-06 marking the active account makes the most recently used other ready account active in the same state`() {
        val state = registry(1, entry(1, lastActive = 50), entry(2, lastActive = 10), entry(3, lastActive = 30), entry(4, lastActive = 99, teardown = TeardownKind.LOGOUT))
        val marked = AccountRegistryRules.markTeardown(state, 1, TeardownKind.LOGOUT, at(200))
        assertEquals(TeardownKind.LOGOUT, marked.accounts.first { it.key == 1 }.teardown)
        assertEquals(3, marked.activeKey, "the most recently used ready account, not the one in teardown")
        assertEquals(at(200), marked.accounts.first { it.key == 3 }.lastActiveAt)
        assertEquals(at(10), marked.accounts.first { it.key == 2 }.lastActiveAt)
        assertEquals(state.nextKey, marked.nextKey)
    }

    @Test
    fun `KO-06 the most recent use is a tie broken by the higher key`() {
        val state = registry(1, entry(1), entry(2, lastActive = 8), entry(3, lastActive = 8))
        assertEquals(3, AccountRegistryRules.markTeardown(state, 1, TeardownKind.LOGOUT, at(9)).activeKey)
    }

    @Test
    fun `KO-06 marking the only account leaves none active and the next start shows the setup`() {
        val marked = AccountRegistryRules.markTeardown(registry(1, entry(1)), 1, TeardownKind.REMOTE_WIPE, at(5))
        assertNull(marked.activeKey)
        assertEquals(2, AccountRegistryRules.boundKey(marked), "an empty slot for the setup")
        assertEquals(listOf(1), AccountRegistryRules.pendingTeardowns(marked).map { it.key })
    }

    @Test
    fun `KO-10 marking an inactive account changes only that entry`() {
        val state = registry(2, entry(1), entry(2))
        val marked = AccountRegistryRules.markTeardown(state, 1, TeardownKind.LOGOUT, at(5))
        assertEquals(2, marked.activeKey)
        assertEquals(TeardownKind.LOGOUT, marked.accounts.first { it.key == 1 }.teardown)
        assertNull(marked.accounts.first { it.key == 2 }.teardown)
        assertEquals(state.accounts.first { it.key == 2 }, marked.accounts.first { it.key == 2 })
    }

    @Test
    fun `KO-09 a remote wipe is never downgraded to a logout, a logout is upgraded`() {
        val wiped = AccountRegistryRules.markTeardown(registry(2, entry(1), entry(2)), 1, TeardownKind.REMOTE_WIPE, at(1))
        assertEquals(TeardownKind.REMOTE_WIPE, AccountRegistryRules.markTeardown(wiped, 1, TeardownKind.LOGOUT, at(2)).accounts.first { it.key == 1 }.teardown)
        val loggedOut = AccountRegistryRules.markTeardown(registry(2, entry(1), entry(2)), 1, TeardownKind.LOGOUT, at(1))
        assertEquals(TeardownKind.REMOTE_WIPE, AccountRegistryRules.markTeardown(loggedOut, 1, TeardownKind.REMOTE_WIPE, at(2)).accounts.first { it.key == 1 }.teardown)
    }

    @Test
    fun `KO-06 marking is idempotent for the active account and an unknown key changes nothing`() {
        val state = registry(1, entry(1, lastActive = 3), entry(2, lastActive = 4))
        val once = AccountRegistryRules.markTeardown(state, 1, TeardownKind.LOGOUT, at(10))
        val twice = AccountRegistryRules.markTeardown(once, 1, TeardownKind.LOGOUT, at(20))
        assertEquals(once, twice)
        assertSame(state, AccountRegistryRules.markTeardown(state, 9, TeardownKind.LOGOUT, at(10)))
    }

    @Test
    fun `KO-06 completing a teardown removes the entry and never frees its key`() {
        val state = registry(2, entry(1, teardown = TeardownKind.LOGOUT), entry(2))
        val done = AccountRegistryRules.completeTeardown(state, 1)
        assertEquals(listOf(2), done.accounts.map { it.key })
        assertEquals(2, done.activeKey)
        assertEquals(3, done.nextKey)
        assertEquals(emptyList(), AccountRegistryRules.pendingTeardowns(done))
        assertSame(done, AccountRegistryRules.completeTeardown(done, 1), "a second completion changes nothing")
    }

    @Test
    fun `KO-06 completing an entry that was never marked removes it too, and an active one hands over`() {
        val state = registry(1, entry(1, lastActive = 1), entry(2, lastActive = 2))
        val done = AccountRegistryRules.completeTeardown(state, 1)
        assertEquals(listOf(2), done.accounts.map { it.key })
        assertEquals(2, done.activeKey)
    }

    // ---- isDuplicate ----

    @Test
    fun `KO-08 the same server and user id in another slot is a duplicate`() {
        val state = registry(1, entry(1, server = "https://cloud.example.org", userId = "alice"))
        assertTrue(AccountRegistryRules.isDuplicate(state, boundKey = 2, serverUrl = "https://cloud.example.org", userId = "alice"))
        assertTrue(AccountRegistryRules.isDuplicate(state, 2, "https://CLOUD.example.org/", "alice"), "case and trailing slash do not matter")
        assertFalse(AccountRegistryRules.isDuplicate(state, 2, "https://cloud.example.org", "bob"))
        assertFalse(AccountRegistryRules.isDuplicate(state, 2, "https://other.example.org", "alice"))
        assertFalse(AccountRegistryRules.isDuplicate(state, 2, "https://cloud.example.org", "Alice"), "the user id is compared exactly")
    }

    @Test
    fun `KO-08 the slot being set up and accounts in teardown are never duplicates`() {
        val state = registry(1, entry(1, server = "https://cloud.example.org", userId = "alice"), entry(2, server = "https://cloud.example.org", userId = "bob", teardown = TeardownKind.LOGOUT))
        assertFalse(AccountRegistryRules.isDuplicate(state, boundKey = 1, serverUrl = "https://cloud.example.org", userId = "alice"))
        assertFalse(AccountRegistryRules.isDuplicate(state, 3, "https://cloud.example.org", "bob"))
        assertFalse(AccountRegistryRules.isDuplicate(AccountRegistryState(), 1, "https://cloud.example.org", "alice"))
    }

    // ---- pending teardowns, orphans, list ----

    @Test
    fun `KO-06 the pending teardowns are listed by key with their kind`() {
        val state = registry(1, entry(3, teardown = TeardownKind.REMOTE_WIPE), entry(1), entry(2, teardown = TeardownKind.LOGOUT))
        val pending = AccountRegistryRules.pendingTeardowns(state)
        assertEquals(listOf(2 to TeardownKind.LOGOUT, 3 to TeardownKind.REMOTE_WIPE), pending.map { it.key to it.teardown })
    }

    @Test
    fun `KO-08 and KO-11 orphans are slots without an entry other than the bound one`() {
        val state = registry(1, entry(1), entry(2, teardown = TeardownKind.LOGOUT), next = 5)
        assertEquals(setOf(3, 4), AccountRegistryRules.orphanKeys(state, boundKey = 1, found = setOf(1, 2, 3, 4)))
        assertEquals(setOf(3), AccountRegistryRules.orphanKeys(state, boundKey = 4, found = setOf(1, 2, 3, 4)), "the bound slot may be empty")
        assertEquals(emptySet(), AccountRegistryRules.orphanKeys(state, 1, emptySet()))
        assertEquals(setOf(1, 2), AccountRegistryRules.orphanKeys(AccountRegistryState(), 3, setOf(1, 2, 3)))
    }

    @Test
    fun `KO-07 the list has the ready accounts by key with the bound one active`() {
        val state = registry(
            2, entry(3, authInvalid = true), entry(1), entry(2), entry(4, teardown = TeardownKind.LOGOUT),
        )
        val items = AccountRegistryRules.listItems(state, boundKey = 2)
        assertEquals(listOf(1, 2, 3), items.map { it.key })
        assertEquals(listOf(false, true, false), items.map { it.active })
        assertEquals(listOf(false, false, true), items.map { it.authInvalid })
        assertEquals(AccountListItem(1, serverOf(1), "login1", "Name 1", active = false, authInvalid = false, userId = "user1"), items.first())
        assertEquals(listOf("user1", "user2", "user3"), items.map { it.userId }, "the user id comes from the entry, not from the login name")
        assertFalse("user1" in items.first().toString())
        assertEquals(emptyList(), AccountRegistryRules.listItems(AccountRegistryState(), 1))
    }

    // ---- SE-02 ----

    @Test
    fun `SE-02 the private values stay out of toString`() {
        val text = entry(1).toString() + registry(1, entry(1)).toString()
        for (secret in listOf("example.org", "login1", "user1", "Name 1")) assertFalse(secret in text, secret)
        assertTrue("key=1" in entry(1).toString())
        assertEquals("AccountListItem(key=1, active=true, authInvalid=false)", AccountListItem(1, "https://cloud.example.org", "login", "Name", true, false, "uid-secret").toString())
    }

    // ---- invariants over random sequences ----

    @Test
    fun `KO-01 the invariants hold after every step of long random sequences`() {
        for (seed in 1..200) {
            val random = Random(seed)
            var state = AccountRegistryState()
            var clock = 0L
            var users = 0
            repeat(120) { step ->
                clock += 1
                val keys = state.accounts.map { it.key }
                val before = state
                val label = "seed=$seed step=$step"
                state = when (random.nextInt(7)) {
                    0 -> AccountRegistryRules.beginAdd(state)
                    1 -> AccountRegistryRules.cancelAdd(state)
                    2 -> AccountRegistryRules.switchTo(state, (keys + 99).random(random), at(clock))
                    3 -> AccountRegistryRules.mirror(state, AccountRegistryRules.boundKey(state), record(userId = "u${users++}", created = at(clock)))
                    4 -> AccountRegistryRules.markTeardown(state, (keys + 99).random(random), TeardownKind.entries.random(random), at(clock)).also {
                        val bound = AccountRegistryRules.boundKey(it)
                        assertNull(it.accounts.firstOrNull { e -> e.key == bound }?.teardown, "$label: the bound key has no pending teardown")
                    }
                    5 -> AccountRegistryRules.completeTeardown(state, (keys + 99).random(random))
                    else -> AccountRegistryRules.mirror(state, keys.randomOrNull(random) ?: 1, record(userId = "x", state = AccountState.entries.random(random)))
                }
                assertInvariants(state, label)
                assertTrue(state.nextKey >= before.nextKey, "$label: the counter never goes back")
            }
        }
    }

    private fun assertInvariants(state: AccountRegistryState, label: String) {
        val keys = state.accounts.map { it.key }
        assertEquals(keys.size, keys.toSet().size, "$label: keys are unique")
        val highest = (keys + listOfNotNull(state.activeKey, state.returnToKey)).maxOrNull() ?: 0
        assertTrue(state.nextKey > highest, "$label: nextKey ${state.nextKey} must be above every key (highest $highest)")
        val active = state.activeKey?.let { key -> state.accounts.firstOrNull { it.key == key } }
        if (active != null) assertNull(active.teardown, "$label: the active entry is ready")
        state.returnToKey?.let { key ->
            val target = state.accounts.firstOrNull { it.key == key }
            assertNotNull(target, "$label: the return target exists")
            assertNull(target.teardown, "$label: the return target is ready")
            assertNotNull(state.activeKey, "$label: a return target needs an add in progress")
            assertNull(active, "$label: a return target only while the active slot has no entry")
        }
        val bound = AccountRegistryRules.boundKey(state)
        assertNull(state.accounts.firstOrNull { it.key == bound }?.teardown, "$label: the bound slot is not in teardown")
    }
}
