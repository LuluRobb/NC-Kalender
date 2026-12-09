package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.remote.http.DavResult

/**
 * Reaction to credentials that the server no longer accepts (KO-04, 7.2 remote wipe, 7.8 row 401).
 *
 * After a 401 the account becomes AUTH_INVALID; local events and the queue stay (KO-04). Then the app asks the server
 * once whether a remote wipe was requested. Only `{"wipe":true}` deletes: all local data like at logout (7.11, without
 * warning and without revoke), then the server is told (`wipe/success`) and
 * [de.lulurobb.nckalender.model.settings.AppSettings.wipeNoticePending] is set so the setup can say what happened.
 */
class AccountService(
    private val remote: AccountRemote,
    private val accounts: AccountRepository,
    private val credentials: CredentialStore,
    private val settings: SettingsService,
    private val teardown: AccountTeardown,
) : AuthRejectionHandler {

    /**
     * Called by a sync run that got 401. Sets AUTH_INVALID, asks for a wipe. The run is the caller, so it is not waited
     * for; after [AuthRejectionOutcome.WIPED] it must stop using the database at once.
     */
    override suspend fun authenticationRejected(): AuthRejectionOutcome {
        val account = accounts.account() ?: return AuthRejectionOutcome.NO_ACCOUNT
        accounts.setState(AccountState.AUTH_INVALID)
        return if (wipeRequested(account.serverUrl, awaitRun = false)) AuthRejectionOutcome.WIPED else AuthRejectionOutcome.MARKED_INVALID
    }

    /**
     * Asks again for a wipe while the account is AUTH_INVALID, for the app start: the first ask can fail without a
     * network, and the sync rests so nobody else asks again. Does nothing for an ACTIVE account.
     */
    suspend fun recheckRemoteWipe(): AuthRejectionOutcome {
        val account = accounts.account() ?: return AuthRejectionOutcome.NO_ACCOUNT
        if (account.state != AccountState.AUTH_INVALID) return AuthRejectionOutcome.NOT_INVALID
        return if (wipeRequested(account.serverUrl, awaitRun = true)) AuthRejectionOutcome.WIPED else AuthRejectionOutcome.MARKED_INVALID
    }

    private suspend fun wipeRequested(baseUrl: String, awaitRun: Boolean): Boolean {
        val creds = credentials.load() ?: return false
        val answer = remote.wipe().check(baseUrl, creds.appPassword)
        if (answer !is DavResult.Ok || !answer.value) return false

        teardown.stopBackgroundWork(awaitRun)
        var erased = false
        try {
            teardown.eraseLocalData()
            erased = true
        } finally {
            settings.setWipeNoticePending(true)
            if (erased) remote.wipe().success(baseUrl, creds.appPassword)
        }
        return true
    }
}
