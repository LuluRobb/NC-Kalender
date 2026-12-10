package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reaction to credentials that the server no longer accepts (KO-04, 7.2 remote wipe, 7.8 row 401).
 *
 * After a 401 the account becomes AUTH_INVALID; local events and the queue stay (KO-04). Then the app asks the server
 * once whether a remote wipe was requested. Only `{"wipe":true}` deletes: all local data like at logout (7.11, without
 * warning and without revoke) through [AccountTeardown], then the server is told (`wipe/success`, best effort) and
 * [de.lulurobb.nckalender.model.settings.AppSettings.wipeNoticePending] is set (first, see the teardown) so the setup can
 * say what happened.
 *
 * Contract: after [AuthRejectionOutcome.WIPED] and [AuthRejectionOutcome.WIPE_INCOMPLETE] the database is closed and the
 * caller must stop using it at once; the Android side must restart the app process. Credentials that cannot be read
 * right now ([CredentialsUnavailableException]) change nothing: [AuthRejectionOutcome.TRY_LATER].
 *
 * All calls are serialised by one mutex and run on [ioDispatcher] (keystore and file work).
 */
class AccountService(
    private val remote: AccountRemote,
    private val accounts: AccountRepository,
    private val credentials: CredentialStore,
    private val teardown: AccountTeardown,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AuthRejectionHandler {
    private val handling = Mutex()

    /**
     * Called by a sync run that got 401 with [rejected]. Idempotent: only the first call for the stored credentials
     * sets AUTH_INVALID and asks for a wipe; later or stale calls give [AuthRejectionOutcome.ALREADY_HANDLED]. The run
     * is the caller, so it is not waited for.
     */
    override suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome =
        withContext(ioDispatcher) {
            handling.withLock {
                if (teardown.databaseClosed) return@withLock AuthRejectionOutcome.WIPED
                try {
                    handleRejected(rejected)
                } catch (e: CredentialsUnavailableException) {
                    AuthRejectionOutcome.TRY_LATER
                }
            }
        }

    private suspend fun handleRejected(rejected: Credentials): AuthRejectionOutcome {
        val account = accounts.account() ?: return AuthRejectionOutcome.NO_ACCOUNT
        val stored = credentials.load()
        if (stored != null && stored != rejected) return AuthRejectionOutcome.ALREADY_HANDLED
        if (account.state == AccountState.AUTH_INVALID) return AuthRejectionOutcome.ALREADY_HANDLED
        if (!markInvalidIf(stored)) return AuthRejectionOutcome.ALREADY_HANDLED
        if (stored == null) return AuthRejectionOutcome.MARKED_INVALID
        return askForWipe(account.serverUrl, stored, awaitRun = false)
    }

    /**
     * Asks again for a wipe while the account is AUTH_INVALID, for the app start: the first ask can fail without a
     * network, and the sync rests so nobody else asks again. Does nothing for an ACTIVE account. Nothing runs inside a
     * sync run here, so a running run is stopped and waited for (inside a timeout, see [SyncControl]).
     */
    suspend fun recheckRemoteWipe(): AuthRejectionOutcome =
        withContext(ioDispatcher) {
            handling.withLock {
                if (teardown.databaseClosed) return@withLock AuthRejectionOutcome.WIPED
                try {
                    val account = accounts.account() ?: return@withLock AuthRejectionOutcome.NO_ACCOUNT
                    if (account.state != AccountState.AUTH_INVALID) return@withLock AuthRejectionOutcome.NOT_INVALID
                    val stored = credentials.load() ?: return@withLock AuthRejectionOutcome.MARKED_INVALID
                    askForWipe(account.serverUrl, stored, awaitRun = true)
                } catch (e: CredentialsUnavailableException) {
                    AuthRejectionOutcome.TRY_LATER
                }
            }
        }

    /**
     * The credentials a run uses. An account row without loadable credentials (or with credentials of another server)
     * is AUTH_INVALID from now on and the answer is null; so is an account that already is AUTH_INVALID (the sync rests
     * until the re-login). Without an account the answer is null as well.
     * @throws CredentialsUnavailableException when the credentials cannot be read right now; the run ends and tries again later.
     */
    override suspend fun credentialsForRun(): Credentials? =
        withContext(ioDispatcher) {
            if (teardown.databaseClosed) return@withContext null
            val account = accounts.account() ?: return@withContext null
            val stored = credentials.load()
            if (stored == null || stored.server != account.serverUrl) {
                if (account.state == AccountState.ACTIVE) markInvalidIf(stored)
                return@withContext null
            }
            if (account.state == AccountState.AUTH_INVALID) null else stored
        }

    /** Sets AUTH_INVALID only while the stored credentials are still [expected] (a re-login may have replaced them). */
    private suspend fun markInvalidIf(expected: Credentials?): Boolean =
        accounts.exclusively {
            if (credentials.load() != expected) {
                false
            } else {
                accounts.setState(AccountState.AUTH_INVALID)
                true
            }
        }

    private suspend fun askForWipe(baseUrl: String, creds: Credentials, awaitRun: Boolean): AuthRejectionOutcome {
        // The app password goes only to the server it belongs to (7.12).
        if (creds.server != baseUrl) return AuthRejectionOutcome.MARKED_INVALID
        val answer = try {
            remote.wipe().check(baseUrl, creds.appPassword)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return AuthRejectionOutcome.MARKED_INVALID
        }
        if (answer !is DavResult.Ok || !answer.value) return AuthRejectionOutcome.MARKED_INVALID
        // A re-login may have finished while the server was asked: its new credentials must not be wiped for the old ones.
        if (credentials.load() != creds) return AuthRejectionOutcome.ALREADY_HANDLED
        val report = teardown.run(TeardownKind.REMOTE_WIPE, awaitSyncRun = awaitRun, wipeCredentials = creds)
        return if (report.complete) AuthRejectionOutcome.WIPED else AuthRejectionOutcome.WIPE_INCOMPLETE
    }
}
