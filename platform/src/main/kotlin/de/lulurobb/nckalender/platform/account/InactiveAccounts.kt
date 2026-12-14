package de.lulurobb.nckalender.platform.account

import app.cash.sqldelight.db.SqlDriver
import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.AccountRemote
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AccountTeardown
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.DatabaseCloser
import de.lulurobb.nckalender.core.account.LogoutService
import de.lulurobb.nckalender.core.account.TeardownIncompleteException
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectWriteListener
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.platform.db.ClosableSqlDriver
import de.lulurobb.nckalender.store.createDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Warning numbers and logout for an account that is NOT the one of this process (KO-10, architektur 16.9). The active
 * account logs out through `NcPlatform.logoutAndRestart`; both share [lock] with the account switch.
 *
 * For one call a TEMPORARY SQL driver is opened on the database of the slot ([openDriver], wrapped in [ClosableSqlDriver]) with
 * a `LocalStore`, an `AccountRepository` and the existing `LogoutService` on top. The logout uses the teardown of that slot
 * ([teardownOf], `SlotPorts.inertTeardown`): its own stores, marker, wiper, and ports without effect for sync, alarm and
 * notification, so the active account is never touched (its alarm, work and notifications stay). The temporary driver is
 * the `DatabaseCloser` of that teardown and is closed in any case afterwards. No restart.
 *
 * Crash safety: it is the teardown of 16.9 (marker first, credentials and entry last, every step repeatable); a crash leaves an
 * entry with a pending teardown that the next start finishes. A teardown that could not finish all steps leaves the marker in
 * place for the next start as well; the result is still [AccountActionResult.DONE] (as with the active account, whose restart
 * finishes it), the entry is no longer listed. When the marker itself cannot be written nothing is erased and the result is
 * [AccountActionResult.FAILED] (the entry is still listed). The revoke result is handled by `LogoutService` (`revokeFailedNoticePending`).
 * A call for a slot whose teardown is pending (a retry) is accepted.
 *
 * @param boundKey the slot of this process; it is refused here (`logoutAndRestart` handles it).
 * @param openDriver opens the driver of the database of a slot (must not open the bound slot).
 * @param objectsDirectory the folder of the large objects of a slot.
 * @param credentials the credential store of a slot.
 * @param teardownOf the teardown of a slot with inert ports, closing the given database.
 */
internal class InactiveAccounts(
    private val registry: AccountRegistryStore,
    private val boundKey: AccountKey,
    private val lock: Mutex,
    private val time: TimeSource,
    private val settings: SettingsService,
    private val remote: AccountRemote,
    private val openDriver: (AccountKey) -> SqlDriver,
    private val objectsDirectory: (AccountKey) -> File,
    private val credentials: (AccountKey) -> CredentialStore,
    private val teardownOf: (AccountKey, DatabaseCloser) -> AccountTeardown,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * The number of changes of the account [key] that are not on the server (waiting, rejected, conflicts) for the warning before
     * the logout, read through the same query as the logout of the active account. 0 for the account of this process, for an
     * unknown account and when the database cannot be read (there is nothing to keep then). Waits for a running account operation.
     */
    suspend fun pendingChanges(key: AccountKey): Int {
        if (!isInactiveAccount(key)) return 0
        return lock.withLock {
            try {
                withTemporaryDatabase(key) { service -> service.pendingChangesForLogout().total }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                0
            }
        }
    }

    /**
     * Logs the account [key] out without a restart (KO-10): [AccountActionResult.DONE] when the account is gone from the registry
     * or its teardown is under way (see the class comment), [AccountActionResult.BUSY] while another account operation runs,
     * [AccountActionResult.FAILED] for the account of this process, an unknown account, or when the temporary database could not
     * be opened (nothing changed then).
     */
    suspend fun logout(key: AccountKey): AccountActionResult {
        if (!isInactiveAccount(key)) return AccountActionResult.FAILED
        if (!lock.tryLock()) return AccountActionResult.BUSY
        try {
            return withTemporaryDatabase(key) { service ->
                try {
                    service.logout()
                    AccountActionResult.DONE
                } catch (e: TeardownIncompleteException) {
                    // The marker stays; the next start finishes it with the ports of the slot (16.9). A marker that could not be
                    // written ended the teardown before anything was erased: the account is still listed and ready, nothing
                    // changed, the user may try again.
                    if (e.markerFailed) AccountActionResult.FAILED else AccountActionResult.DONE
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The temporary database could not be set up: nothing was changed.
            return AccountActionResult.FAILED
        } finally {
            lock.unlock()
        }
    }

    /** True when the registry knows [key] and it is not the slot of this process. */
    private fun isInactiveAccount(key: AccountKey): Boolean =
        key != boundKey && registry.state.value?.accounts?.any { it.key == key } == true

    /**
     * Builds the services on a temporary driver for the slot [key], runs [block] with the logout service, and closes the driver
     * in any case. Throws when the database cannot be opened; the callers decide what that means.
     */
    private suspend fun <T> withTemporaryDatabase(key: AccountKey, block: suspend (LogoutService) -> T): T {
        val driver = ClosableSqlDriver { openDriver(key) }
        try {
            val store = LocalStore(
                database = createDatabase(driver),
                objectsDirectory = objectsDirectory(key),
                time = time,
                listener = ObjectWriteListener.None,
                ioDispatcher = ioDispatcher,
            )
            val teardown = teardownOf(key, DatabaseCloser { driver.close() })
            val accounts = AccountRepository(store, isDatabaseClosed = { teardown.databaseClosed })
            val service = LogoutService(
                remote = remote,
                store = store,
                accounts = accounts,
                credentials = credentials(key),
                teardown = teardown,
                settings = settings,
                setupFlow = null,
                ioDispatcher = ioDispatcher,
            )
            return block(service)
        } finally {
            driver.close()
        }
    }
}
