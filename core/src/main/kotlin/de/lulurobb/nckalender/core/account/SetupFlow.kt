package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.login.AddressCheck
import de.lulurobb.nckalender.remote.login.LoginFlow
import de.lulurobb.nckalender.remote.login.LoginOutcome
import de.lulurobb.nckalender.remote.login.ServerAddress
import de.lulurobb.nckalender.remote.login.awaitApproval
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * The setup and re-login flow (KO-02 to KO-05, 7.2, 7.3 steps 1 and 2). The UI observes [view] and calls the methods;
 * none of them blocks. One flow object serves one setup or re-login at a time.
 *
 * Steps (7.2): normalize the address (HTTPS only, SE-01), check `status.php`, start Login Flow v2, keep the running
 * login in the [PendingLoginStore], poll while the app is visible, store the credentials at once when they arrive,
 * discover the user (principal, calendar home, display name, default calendar, addresses), write the account row,
 * ask for the first sync ([SyncTrigger.SETUP]).
 *
 * Re-login (KO-04, [start] with `relogin`): the address is the stored one and cannot be changed; the user id found by
 * the discovery must equal the stored one, otherwise the flow ends with [SetupError.OTHER_ACCOUNT] without changing any
 * data (the previous credentials are put back and the new app password is revoked on a best effort basis).
 *
 * The scope should use a dispatcher that may block (the stores read files and the keystore). Call the methods from one
 * thread, normally the main thread. No address, token, login URL or credential appears in an exception text or
 * `toString()` (SE-02).
 *
 * @param ticker monotonic nanoseconds for the 20 minute expiry (replaceable in tests).
 * @param pollInterval time between two polls (7.2 step 6).
 */
class SetupFlow(
    private val scope: CoroutineScope,
    private val remote: AccountRemote,
    private val accounts: AccountRepository,
    private val credentialStore: CredentialStore,
    private val pendingLogins: PendingLoginStore,
    private val syncScheduler: SyncScheduler,
    private val syncControl: SyncControl,
    private val time: TimeSource,
    private val ticker: () -> Long = System::nanoTime,
    private val pollInterval: Duration = LoginFlow.POLL_INTERVAL,
) {
    private val viewState = MutableStateFlow<SetupView>(SetupView.EnterServer("", null, false))
    private val answerLostState = MutableStateFlow(false)

    private var job: Job? = null
    private var foreground = true

    /** Credentials of a login that arrived but whose user was not verified yet (retry without a second login). */
    private var unverified: Credentials? = null

    /** Where the flow is (7.2). */
    val view: StateFlow<SetupView> = viewState.asStateFlow()

    /**
     * True when the last login ended because the one-time answer with the app password was received but lost or
     * unusable. The UI then tells the user to start again and that an orphaned device entry may exist in the Nextcloud
     * security settings (the error shown is [SetupError.UNEXPECTED_RESPONSE]). Reset by the next attempt.
     */
    val loginAnswerLost: StateFlow<Boolean> = answerLostState.asStateFlow()

    /**
     * Starts the flow, also after the process was killed (7.2 step 4):
     *
     * - a stored running login that has not expired is continued ([SetupView.WaitingForBrowser]);
     * - an expired one is dropped and the view shows [SetupError.EXPIRED];
     * - with [relogin] (or when an account exists, KO-01) the stored address is checked at once, no input needed;
     * - an account that is ACTIVE needs no setup: the view is [SetupView.Done];
     * - otherwise the address input is shown, prefilled with the server of credentials left by an interrupted setup.
     */
    fun start(relogin: Boolean = false) {
        replaceJob { begin(relogin) }
    }

    /**
     * The user confirmed the address (only in [SetupView.EnterServer]). In re-login mode [input] is ignored and the
     * stored address is used. Errors come back as [SetupView.EnterServer] with the error (KO-05, SE-01).
     */
    fun submitAddress(input: String) {
        val current = viewState.value as? SetupView.EnterServer ?: return
        replaceJob {
            val address = if (current.relogin) accounts.account()?.serverUrl ?: input else input
            checkAddress(address, input, current.relogin)
        }
    }

    /** The app is visible: continue polling a waiting login at once (7.2 step 6). */
    fun onForeground() {
        foreground = true
        if (viewState.value is SetupView.WaitingForBrowser && job?.isActive != true) {
            val pending = pendingLogins.load() ?: return
            replaceJob { pollLoop(pending) }
        }
    }

    /** The app is not visible: stop polling. The login stays stored and continues on [onForeground] or [start]. */
    fun onBackground() {
        foreground = false
        if (viewState.value is SetupView.WaitingForBrowser) job?.cancel()
    }

    /** The user leaves the login: stops everything, drops the running login and shows the address input again. */
    fun cancel() {
        val relogin = (viewState.value as? SetupView.WaitingForBrowser)?.relogin
            ?: (viewState.value as? SetupView.EnterServer)?.relogin
            ?: false
        job?.cancel()
        job = null
        val prefill = pendingLogins.load()?.baseUrl.orEmpty()
        pendingLogins.clear()
        unverified = null
        viewState.value = SetupView.EnterServer(prefill, null, relogin)
    }

    private fun replaceJob(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch { block() }
    }

    private suspend fun begin(requestedRelogin: Boolean) {
        val account = accounts.account()
        val relogin = requestedRelogin || account != null
        if (account != null && !requestedRelogin && account.state == AccountState.ACTIVE) {
            viewState.value = SetupView.Done
            return
        }
        val pending = pendingLogins.load()
        if (pending != null) {
            if (isExpired(pending)) {
                pendingLogins.clear()
                viewState.value = SetupView.EnterServer(pending.baseUrl, SetupError.EXPIRED, pending.relogin)
            } else {
                waitForApproval(pending)
            }
            return
        }
        if (relogin && account != null) {
            checkAddress(account.serverUrl, account.serverUrl, relogin = true)
            return
        }
        viewState.value = SetupView.EnterServer(credentialStore.load()?.server.orEmpty(), null, false)
    }

    private fun isExpired(pending: PendingLogin): Boolean =
        Duration.between(pending.startedAt, time.now()) >= LoginFlow.LIFETIME

    private suspend fun checkAddress(address: String, shown: String, relogin: Boolean) {
        answerLostState.value = false
        val normalized = ServerAddress.normalize(address)
        normalized.toSetupError()?.let {
            viewState.value = SetupView.EnterServer(shown, it, relogin)
            return
        }
        val typedBase = (normalized as AddressCheck.Valid).baseUrl
        viewState.value = SetupView.CheckingServer
        val status = when (val result = remote.status().check(typedBase)) {
            is DavResult.Failed -> {
                viewState.value = SetupView.EnterServer(shown, result.failure.toStatusSetupError(), relogin)
                return
            }
            is DavResult.Ok -> result.value
        }
        if (status.maintenance || status.needsDbUpgrade) {
            viewState.value = SetupView.EnterServer(shown, SetupError.MAINTENANCE, relogin)
            return
        }
        if (status.hostChanged) {
            // A redirect led to another host: the user sees the final address and confirms it by submitting again.
            // The stored address of a re-login cannot be edited, so there it is an error (log out and set up again).
            viewState.value = if (relogin) {
                SetupView.EnterServer(shown, SetupError.UNEXPECTED_RESPONSE, true)
            } else {
                SetupView.EnterServer(status.baseUrl, null, false)
            }
            return
        }
        continueWithServer(status.baseUrl, status.version, shown, relogin)
    }

    private suspend fun continueWithServer(base: String, version: String, shown: String, relogin: Boolean) {
        val stored = credentialStore.load()
        val reusable = stored != null && stored.server == base &&
            ((!relogin && accounts.account() == null) || (relogin && stored == unverified))
        if (reusable) {
            // The app password of an earlier login is already stored: do not create a second device entry.
            viewState.value = SetupView.Discovering
            discover(stored, base, version, relogin, previous = null)
            return
        }
        when (val result = remote.loginFlow().start(base)) {
            is DavResult.Failed ->
                viewState.value = SetupView.EnterServer(shown, result.failure.toSetupError(), relogin)
            is DavResult.Ok -> {
                val started = result.value
                val pending = PendingLogin(base, started.loginUrl, started.pollToken, started.startedAt, version, relogin)
                pendingLogins.save(pending)
                waitForApproval(pending)
            }
        }
    }

    private suspend fun waitForApproval(pending: PendingLogin) {
        viewState.value = SetupView.WaitingForBrowser(
            loginUrl = pending.loginUrl,
            expiresAt = pending.startedAt.plus(LoginFlow.LIFETIME),
            relogin = pending.relogin,
        )
        if (foreground) pollLoop(pending)
    }

    private suspend fun pollLoop(pending: PendingLogin) {
        val outcome = remote.loginFlow().awaitApproval(
            baseUrl = pending.baseUrl,
            pollToken = pending.pollToken,
            startedAt = pending.startedAt,
            interval = pollInterval,
            now = time::now,
            ticker = ticker,
        )
        when (outcome) {
            is LoginOutcome.Approved -> {
                val previous = credentialStore.load()
                // The server's own "server" field is not taken over: the checked base address stays (7.2 step 7).
                val fresh = Credentials(pending.baseUrl, outcome.credentials.loginName, outcome.credentials.appPassword)
                withContext(NonCancellable) {
                    credentialStore.save(fresh)
                    pendingLogins.clear()
                }
                unverified = fresh
                viewState.value = SetupView.Discovering
                discover(fresh, pending.baseUrl, pending.serverVersion, pending.relogin, previous)
            }
            LoginOutcome.Expired -> {
                pendingLogins.clear()
                viewState.value = SetupView.EnterServer(pending.baseUrl, SetupError.EXPIRED, pending.relogin)
            }
            is LoginOutcome.Failed -> {
                pendingLogins.clear()
                answerLostState.value = outcome.failure.isLostLoginAnswer()
                viewState.value = SetupView.EnterServer(pending.baseUrl, outcome.failure.toSetupError(), pending.relogin)
            }
        }
    }

    private suspend fun discover(creds: Credentials, base: String, version: String?, relogin: Boolean, previous: Credentials?) {
        val dav = remote.dav(base, creds)
        val principalHref = when (val result = dav.currentUserPrincipal()) {
            is DavResult.Failed -> return discoveryFailed(base, relogin, result.failure.toSetupError(), result.failure.isAuthRejection())
            is DavResult.Ok -> result.value
        }
        val userId = userIdOfPrincipal(principalHref)
            ?: return discoveryFailed(base, relogin, SetupError.UNEXPECTED_RESPONSE, authRejected = false)
        val info = when (val result = dav.principal(principalHref)) {
            is DavResult.Failed -> return discoveryFailed(base, relogin, result.failure.toSetupError(), result.failure.isAuthRejection())
            is DavResult.Ok -> result.value
        }
        if (relogin) {
            val existing = accounts.account()
            if (existing != null && existing.userId != userId) {
                otherAccount(creds, base, previous)
                return
            }
        }
        val discovery = AccountDiscovery(userId, principalHref, info.homeHref, info.displayName, info.defaultCalendarHref, info.userAddresses)
        accounts.saveDiscovered(base, creds.loginName, discovery, version, time.now())
        unverified = null
        syncControl.unblock()
        syncScheduler.requestSoon(SyncTrigger.SETUP)
        viewState.value = SetupView.Done
    }

    private fun discoveryFailed(base: String, relogin: Boolean, error: SetupError, authRejected: Boolean) {
        if (authRejected) {
            // The fresh app password does not work: forget it so the next attempt logs in again.
            credentialStore.clear()
            unverified = null
        }
        viewState.value = SetupView.EnterServer(base, error, relogin)
    }

    private suspend fun otherAccount(creds: Credentials, base: String, previous: Credentials?) {
        if (previous != null) credentialStore.save(previous) else credentialStore.clear()
        unverified = null
        withTimeoutOrNull(REVOKE_TIMEOUT.toMillis()) {
            try {
                remote.appPassword(base, creds).revoke()
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        viewState.value = SetupView.EnterServer(base, SetupError.OTHER_ACCOUNT, true)
    }

    private fun de.lulurobb.nckalender.remote.http.RemoteFailure.isAuthRejection(): Boolean =
        this == de.lulurobb.nckalender.remote.http.RemoteFailure.AuthInvalid

    private companion object {
        /** Revoking a foreign app password is best effort and must not hold up the message. */
        val REVOKE_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}

/**
 * The user id from a principal path such as `/remote.php/dav/principals/users/alice/`: the last segment, decoded.
 * Null for an empty path. The login name is never used for this (KO-01, 5.2).
 */
internal fun userIdOfPrincipal(href: String): String? {
    val segment = href.trimEnd('/').substringAfterLast('/')
    if (segment.isEmpty()) return null
    return try {
        URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        null
    }
}
