package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.SyncGate
import de.lulurobb.nckalender.core.sync.SyncGateBusyException
import de.lulurobb.nckalender.core.sync.SyncGateClosedException
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.withContext

/**
 * The online-only frame of the sharing and subscription actions (FR-01, FR-02, FR-05, KA-06), the same rules as
 * [CalendarAdminService]: no connection, no account or no credentials end the action with a result before any request;
 * failures map to [CalendarActionResult] (offline or unreachable OFFLINE, 403 NO_PERMISSION, 404 NOT_FOUND, 401 FAILED plus a
 * sync request so the engine handles the sign-in, KO-04, everything else FAILED). Nothing is ever queued.
 */
internal class OnlineActions(
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val auth: AuthRejectionHandler,
    private val davFactory: DavClientFactory,
    private val connectivity: ConnectivityMonitor,
    private val scheduler: SyncScheduler,
    private val gate: SyncGate,
) {
    /** Ends an action early with its result. */
    class Stop(val result: CalendarActionResult) : RuntimeException(null, null, false, false)

    /** The account and a client with the interactive time limits, or a [Stop]. */
    suspend fun connect(): Pair<AccountRecord, DavClient> {
        if (!connectivity.online.value) throw Stop(CalendarActionResult.OFFLINE)
        val account = accounts.account() ?: throw Stop(CalendarActionResult.FAILED)
        if (account.state != AccountState.ACTIVE) throw Stop(CalendarActionResult.FAILED)
        val credentials = try {
            auth.credentialsForRun()
        } catch (_: CredentialsUnavailableException) {
            null
        } ?: throw Stop(CalendarActionResult.FAILED)
        val dav = try {
            davFactory.create(account.serverUrl, credentials, interactive = true)
        } catch (_: IllegalArgumentException) {
            throw Stop(CalendarActionResult.FAILED)
        }
        return account to dav
    }

    /**
     * Runs [action] on the IO dispatcher and turns a [Stop] into [onStop]. With [exclusive] it runs inside the sync gate (for
     * actions that change the calendar list, 7.1); reads and share changes do not wait for a sync run.
     */
    suspend fun <T> run(exclusive: Boolean, onStop: (CalendarActionResult) -> T, action: suspend () -> T): T =
        withContext(store.ioDispatcher) {
            try {
                if (exclusive) gate.exclusive { action() } else action()
            } catch (stop: Stop) {
                onStop(stop.result)
            } catch (_: SyncGateBusyException) {
                onStop(CalendarActionResult.BUSY)
            } catch (_: SyncGateClosedException) {
                onStop(CalendarActionResult.FAILED)
            }
        }

    fun failureResult(failure: RemoteFailure): CalendarActionResult = when (failure) {
        RemoteFailure.Unreachable -> CalendarActionResult.OFFLINE
        RemoteFailure.Forbidden -> CalendarActionResult.NO_PERMISSION
        RemoteFailure.NotFound -> CalendarActionResult.NOT_FOUND
        RemoteFailure.AuthInvalid -> {
            scheduler.requestSoon(SyncTrigger.MANUAL)
            CalendarActionResult.FAILED
        }
        else -> CalendarActionResult.FAILED
    }
}
