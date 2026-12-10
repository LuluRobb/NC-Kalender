@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** KO-01, KO-04: the account row and what the UI observes. */
class AccountRepositoryTest {

    @Test
    fun `the observed account view is emitted again only when the view really changed`() = runTest {
        AccountHarness().use { h ->
            val seen = mutableListOf<AccountView?>()
            val job = h.accounts.observe().onEach { seen += it }.launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
            h.existingAccount()
            val afterCreate = seen.size
            // a refresh of data the view does not show writes the table, but the view is the same
            h.accounts.updateDiscovery(AccountDiscovery("alice", "/p/", "/remote.php/dav/calendars/other/", "Alice Example", null, emptyList()))
            assertEquals(afterCreate, seen.size, "no duplicate emission: ${seen.size}")
            h.accounts.setState(AccountState.AUTH_INVALID)
            assertEquals(AccountState.AUTH_INVALID, seen.last()!!.state)
            job.cancel()
        }
    }

    @Test
    fun `after the database was closed the account reads as none and writes are refused`() = runBlocking {
        AccountHarness().use { h ->
            h.existingAccount()
            var closed = false
            val accounts = AccountRepository(h.store) { closed }
            assertEquals("alice-login", accounts.account()!!.loginName)
            closed = true
            assertNull(accounts.account())
            assertFailsWith<IllegalStateException> { accounts.setState(AccountState.AUTH_INVALID) }
            Unit
        }
    }
}
