package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.AddressCheck
import de.lulurobb.nckalender.remote.login.LoginFlow
import de.lulurobb.nckalender.remote.login.LoginFlowApi
import de.lulurobb.nckalender.remote.login.LoginFlowStart
import de.lulurobb.nckalender.remote.login.LoginOutcome
import de.lulurobb.nckalender.remote.login.LoginPollResult
import de.lulurobb.nckalender.remote.login.ServerAddress
import de.lulurobb.nckalender.remote.login.awaitApproval
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * The setup and re-login flow (KO-02 to KO-05, 7.2, 7.3 steps 1 and 2). The UI observes [view] and [openBrowser] and
 * calls the methods; none of them blocks or does I/O on the caller's thread. One flow object serves one setup or
 * re-login at a time.
 *
 * Steps (7.2): normalize the address (HTTPS only, SE-01), check `status.php`, start Login Flow v2, keep the running
 * login in the [PendingLoginStore], poll while the app is visible; when the one-time answer arrives it is saved at once
 * as a CANDIDATE in the pending-login record (one write, shielded from cancellation). The discovery (user, calendar
 * home, display name, default calendar, addresses) runs with the candidate; only when it succeeded, the candidate
 * becomes the live credentials in the same locked step in which the account row is written, then the running login
 * is deleted and the first sync is asked for ([SyncTrigger.SETUP]). A restart between saving and discovery resumes
 * the discovery from the candidate and never polls the consumed token. Cancelling, or a changed address, revokes the
 * candidate (best effort, short timeout) and deletes it.
 *
 * Re-login (KO-04): whether a flow is a re-login is derived from the existence of the account row, never from the
 * view or from a parameter. It is possible only while the account is AUTH_INVALID (an account row without loadable
 * credentials counts as AUTH_INVALID); `start(relogin = true)` on a working account does nothing and a submitted address
 * is refused then. With an account the stored address is used, the validated base address must equal it exactly
 * ([SetupError.HOST_CHANGED] otherwise) and the user id found by the discovery must equal the stored one, otherwise the
 * flow ends with [SetupError.OTHER_ACCOUNT] without changing any data (the candidate is revoked, the working
 * credentials were never touched). These checks hold whenever an account exists.
 *
 * Duplicate protection (KO-08): when the slot has no account yet, [isDuplicate] is asked with the base address and the user id
 * the discovery found. For an account that is set up in another slot the candidate is not stored, it is revoked (best effort)
 * and deleted, no account row is written, and the flow ends with [SetupError.ACCOUNT_EXISTS]. A re-login (the slot has an
 * account) is never asked: it is the same account by the check above.
 *
 * Failures of the stores (keystore, files, database) end in [SetupError.LOCAL_STORAGE_FAILED], never in a hanging view;
 * after an approved answer [deviceEntryMayRemain] says that a device entry may remain on the server. Credentials that
 * are only temporarily unreadable ([CredentialsUnavailableException]) end the same way and start no second login.
 *
 * Threading contract: [dispatcher] must run one task at a time (a single thread, or `limitedParallelism(1)`). Every
 * mutable field of the flow is touched only on it; the public methods only queue a command on it and return, in the
 * order of the calls. Store calls run on [ioDispatcher] and never on the caller's thread. [view], [openBrowser] and
 * [deviceEntryMayRemain] may be collected from any thread. Call [close] when the flow is no longer needed.
 *
 * After a logout or wipe the process is restarted; [abortForTeardown] stops the flow for good before the teardown.
 * No address, token, login URL or credential appears in an exception text or `toString()` (SE-02).
 *
 * @param ticker monotonic nanoseconds for the 20 minute expiry (replaceable in tests).
 * @param pollInterval time between two polls (7.2 step 6).
 * @param isDuplicate true when another account slot already holds this server and user id (KO-08); called inside the locked
 *   promotion step, only for a slot without an account. The default knows no other account.
 */
class SetupFlow(
    private val dispatcher: CoroutineDispatcher,
    private val remote: AccountRemote,
    private val accounts: AccountRepository,
    private val credentialStore: CredentialStore,
    private val pendingLogins: PendingLoginStore,
    private val syncScheduler: SyncScheduler,
    private val syncControl: SyncControl,
    private val time: TimeSource,
    private val ticker: () -> Long = System::nanoTime,
    private val pollInterval: Duration = LoginFlow.POLL_INTERVAL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val revokeTimeout: Duration = Duration.ofSeconds(5),
    private val isDuplicate: suspend (serverUrl: String, userId: String) -> Boolean = { _, _ -> false },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val viewState = MutableStateFlow<SetupView>(SetupView.EnterServer("", null, false))
    private val deviceEntryState = MutableStateFlow(false)
    private val browserEvents = Channel<String>(Channel.CONFLATED)

    // Touched only on [dispatcher].
    private var job: Job? = null
    private var foreground = true
    private var aborted = false
    private var tornDown = false
    private var restartAfterLeave = false
    private var shownBase = ""
    private var shownRelogin = false

    /** Where the flow is (7.2). */
    val view: StateFlow<SetupView> = viewState.asStateFlow()

    /**
     * True when the last login ended after the server had handed out its one-time answer, but the answer is lost or
     * could not be stored locally and not revoked: an unused device entry may remain in the Nextcloud security
     * settings and the UI says so next to the error ([SetupError.LOGIN_ANSWER_LOST], [SetupError.LOCAL_STORAGE_FAILED]).
     * Reset by the next attempt.
     */
    val deviceEntryMayRemain: StateFlow<Boolean> = deviceEntryState.asStateFlow()

    /**
     * One-shot event: "open this login URL in the browser now". Emitted exactly once, when a new login was started and
     * stored; not by a recomposition, not when a stored login is continued after a restart (the state
     * [SetupView.WaitingForBrowser] still carries the URL for a button). Collect it once (it is conflated: the last
     * undelivered event is kept until a collector takes it).
     */
    val openBrowser: Flow<String> = browserEvents.receiveAsFlow()

    /**
     * Starts the flow, also after the process was killed (7.2 step 4):
     *
     * - a stored candidate (the login was approved before) goes straight to the discovery;
     * - a stored running login that has not expired is continued ([SetupView.WaitingForBrowser]);
     * - an expired one is dropped and the view shows [SetupError.EXPIRED];
     * - with an AUTH_INVALID account (KO-04, an account without credentials counts as such) the stored address is
     *   checked at once, no input needed;
     * - an account that is ACTIVE needs no setup: the view is [SetupView.Done]; with [relogin] nothing happens;
     * - otherwise the address input is shown.
     */
    fun start(relogin: Boolean = false) {
        command { replaceJob { begin(relogin) } }
    }

    /**
     * The user confirmed the address (only in [SetupView.EnterServer]). With an account the typed [input] is ignored
     * and the stored address is used; with a working account the call is refused. Errors come back as
     * [SetupView.EnterServer] with the error (KO-05, SE-01).
     */
    fun submitAddress(input: String) {
        command {
            if (viewState.value !is SetupView.EnterServer) return@command
            replaceJob {
                val account = effectiveAccount()
                if (account != null && account.state == AccountState.ACTIVE) return@replaceJob
                checkAddress(account, account?.serverUrl ?: input, account?.serverUrl ?: input)
            }
        }
    }

    /** The app is visible: continue polling a waiting login, or resume a discovery that was cut off (7.2 step 6). */
    fun onForeground() {
        command {
            foreground = true
            val current = viewState.value
            if (job?.isActive != true && (current is SetupView.WaitingForBrowser || current is SetupView.Discovering)) {
                replaceJob { begin(false) }
            }
        }
    }

    /** The app is not visible: stop polling. The login stays stored and continues on [onForeground] or [start]. */
    fun onBackground() {
        command {
            foreground = false
            if (viewState.value is SetupView.WaitingForBrowser) job?.cancel()
        }
    }

    /**
     * The user leaves the login: stops everything, revokes a candidate (best effort), drops the running login and shows
     * the address input again (with the re-login flag of the account, if there is one). Does nothing in [SetupView.Done].
     */
    fun cancel() {
        command {
            if (viewState.value is SetupView.Done) return@command
            replaceJob { doCancel() }
        }
    }

    /**
     * Stops the flow for good before a logout or wipe: no job can store credentials afterwards. Waits for the running
     * job (its shielded step is short). A candidate is revoked best effort. Safe to call from any thread and from a
     * non-cancellable context; after it the flow ignores every call.
     */
    suspend fun abortForTeardown() {
        withContext(dispatcher) {
            aborted = true
            tornDown = true
            val running = job
            running?.cancel()
            running?.join()
            job = null
            val candidate = try {
                io { pendingLogins.load() }?.takeIf { it.candidate != null }
            } catch (e: Exception) {
                null
            }
            if (candidate != null) revokeBestEffort(candidate.baseUrl, candidate.candidate!!)
            viewState.value = SetupView.EnterServer("", null, false)
        }
    }

    /**
     * Stops the flow before the process leaves its account slot (switch, add, cancel of an add, `AccountSwitcher`): no job can
     * store credentials or write the account row afterwards, and the "setup done" steps (unblock the sync, request a sync)
     * never run in this process after it returned. Waits for the running job; a step that stores the credentials and the
     * account row together is either finished before (the account is complete) or is not started; when the leave began in the
     * middle of it, the credentials are taken back and no account row is written. Unlike [abortForTeardown] nothing is revoked
     * or cleared (the caller decides about the candidate of the running login) and the view stays as it was. A failed leave
     * is taken back with [resumeAfterLeave]. Safe to call from any thread and from a non-cancellable context.
     */
    suspend fun abortForLeave() {
        withContext(dispatcher) {
            aborted = true
            val running = job
            restartAfterLeave = running?.isActive == true
            running?.cancel()
            running?.join()
            job = null
        }
    }

    /**
     * Takes back [abortForLeave] after the leave failed and the process stays in this slot: the flow accepts calls again and
     * a job that was running continues from the stored state (like after a restart of the process). Does nothing after
     * [abortForTeardown] (a logout or wipe never comes back) and when the flow was not stopped.
     */
    suspend fun resumeAfterLeave() {
        withContext(dispatcher) {
            if (!aborted || tornDown) return@withContext
            aborted = false
            if (restartAfterLeave) {
                restartAfterLeave = false
                replaceJob { begin(false) }
            }
        }
    }

    /** Ends the flow's coroutines. */
    fun close() {
        scope.cancel()
        browserEvents.close()
    }

    // ---- plumbing ----

    private fun command(block: suspend () -> Unit) {
        scope.launch { if (!aborted) block() }
    }

    /** Cancels the running job, waits for it (also for its shielded step), then runs [block] as the new job. Call on [dispatcher]. */
    private fun replaceJob(block: suspend () -> Unit) {
        val previous = job
        previous?.cancel()
        job = scope.launch {
            previous?.join()
            if (aborted) return@launch
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A store failed (keystore, files, database) or unreadable secrets: end in a state the user can act on.
                viewState.value = SetupView.EnterServer(shownBase, SetupError.LOCAL_STORAGE_FAILED, shownRelogin)
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(ioDispatcher) { block() }

    // ---- start ----

    private suspend fun begin(requestedRelogin: Boolean) {
        val account = effectiveAccount()
        if (account != null && account.state == AccountState.ACTIVE) {
            if (requestedRelogin) return
            dropStalePending()
            viewState.value = SetupView.Done
            return
        }
        val relogin = account != null
        shownRelogin = relogin
        shownBase = account?.serverUrl.orEmpty()
        var pending = io { pendingLogins.load() }
        if (pending != null && account != null && pending.baseUrl != account.serverUrl) {
            discardPending(pending, revokeCandidate = true)
            pending = null
        }
        if (pending != null) {
            if (pending.candidate != null) {
                discoverFromCandidate(pending, account)
            } else if (isExpired(pending)) {
                clearPendingQuietly()
                viewState.value = SetupView.EnterServer(pending.baseUrl, SetupError.EXPIRED, relogin)
            } else {
                waitForApproval(pending, relogin, openNow = false)
            }
            return
        }
        if (account != null) {
            checkAddress(account, account.serverUrl, account.serverUrl)
            return
        }
        val prefill = try {
            io { credentialStore.load() }?.server.orEmpty()
        } catch (e: CredentialsUnavailableException) {
            ""
        }
        shownBase = prefill
        viewState.value = SetupView.EnterServer(prefill, null, false)
    }

    /**
     * The account as far as the flow is concerned. An ACTIVE account whose credentials are definitely gone (not just
     * temporarily unreadable) is set to AUTH_INVALID first, so that it is treated as a re-login.
     */
    private suspend fun effectiveAccount(): AccountRecord? {
        val account = accounts.account() ?: return null
        if (account.state != AccountState.ACTIVE) return account
        val present = try {
            io { credentialStore.load() } != null
        } catch (e: CredentialsUnavailableException) {
            true
        }
        if (present) return account
        accounts.exclusively {
            if (io { credentialStore.load() } == null) accounts.setState(AccountState.AUTH_INVALID)
        }
        return accounts.account()
    }

    private fun isExpired(pending: PendingLogin): Boolean =
        Duration.between(pending.startedAt, time.now()) >= LoginFlow.LIFETIME

    /** A pending login that outlived a finished login (the account is ACTIVE): drop it, revoke a candidate that is not the live login. */
    private suspend fun dropStalePending() {
        try {
            val pending = io { pendingLogins.load() } ?: return
            val candidate = pending.candidate
            if (candidate != null && candidate != io { credentialStore.load() }) revokeBestEffort(pending.baseUrl, candidate)
            io { pendingLogins.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // best effort: the record is dropped by the next start
        }
    }

    // ---- address and login start ----

    private suspend fun checkAddress(account: AccountRecord?, address: String, shown: String) {
        deviceEntryState.value = false
        val relogin = account != null
        shownBase = shown
        shownRelogin = relogin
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
        if (account != null) {
            // Re-login: the final address must be exactly the stored one, not only the same host.
            if (status.baseUrl != account.serverUrl) {
                viewState.value = SetupView.EnterServer(account.serverUrl, SetupError.HOST_CHANGED, true)
                return
            }
        } else if (status.hostChanged) {
            // A redirect led to another host: the user sees the final address and confirms it by submitting again.
            viewState.value = SetupView.EnterServer(status.baseUrl, SetupError.HOST_CHANGED, false)
            return
        }
        continueWithServer(status.baseUrl, status.version, shown, account)
    }

    private suspend fun continueWithServer(base: String, version: String, shown: String, account: AccountRecord?) {
        val relogin = account != null
        val pending = io { pendingLogins.load() }
        if (pending?.candidate != null) {
            if (pending.baseUrl == base) {
                // The login of an earlier attempt was approved already: no second device entry.
                discoverFromCandidate(pending, account)
                return
            }
            // The address changed: the candidate belongs to another server.
            discardPending(pending, revokeCandidate = true)
        }
        when (val result = remote.loginFlow().start(base)) {
            is DavResult.Failed -> viewState.value = SetupView.EnterServer(shown, result.failure.toSetupError(), relogin)
            is DavResult.Ok -> {
                val started: LoginFlowStart = result.value
                val login = PendingLogin(base, started.loginUrl, started.pollToken, started.startedAt, version, relogin)
                io { pendingLogins.save(login) }
                waitForApproval(login, relogin, openNow = true)
            }
        }
    }

    // ---- waiting and approval ----

    private suspend fun waitForApproval(pending: PendingLogin, relogin: Boolean, openNow: Boolean) {
        shownBase = pending.baseUrl
        shownRelogin = relogin
        viewState.value = SetupView.WaitingForBrowser(
            loginUrl = pending.loginUrl,
            expiresAt = pending.startedAt.plus(LoginFlow.LIFETIME),
            relogin = relogin,
        )
        if (openNow) browserEvents.trySend(pending.loginUrl)
        if (foreground) pollLoop(pending, relogin)
    }

    private suspend fun pollLoop(pending: PendingLogin, relogin: Boolean) {
        val outcome = observing(remote.loginFlow()).awaitApproval(
            baseUrl = pending.baseUrl,
            pollToken = pending.pollToken,
            startedAt = pending.startedAt,
            interval = pollInterval,
            now = time::now,
            ticker = ticker,
        )
        when (outcome) {
            is LoginOutcome.Approved -> onApproved(pending, outcome.credentials.loginName, outcome.credentials.appPassword, relogin)
            LoginOutcome.Expired -> {
                clearPendingQuietly()
                viewState.value = SetupView.EnterServer(pending.baseUrl, SetupError.EXPIRED, relogin)
            }
            is LoginOutcome.Failed -> {
                clearPendingQuietly()
                val lost = outcome.failure.isLostLoginAnswer()
                if (lost) deviceEntryState.value = true
                val error = if (lost) SetupError.LOGIN_ANSWER_LOST else outcome.failure.toSetupError()
                viewState.value = SetupView.EnterServer(pending.baseUrl, error, relogin)
            }
        }
    }

    /** Passes every poll result on, and tells the view while the server cannot be reached (KO-05). */
    private fun observing(api: LoginFlowApi): LoginFlowApi =
        object : LoginFlowApi {
            override suspend fun start(baseUrl: String): DavResult<LoginFlowStart> = api.start(baseUrl)

            override suspend fun poll(baseUrl: String, pollToken: String): DavResult<LoginPollResult> {
                val result = api.poll(baseUrl, pollToken)
                val unreachable = result is DavResult.Failed && result.failure == RemoteFailure.Unreachable
                viewState.update { current ->
                    if (current is SetupView.WaitingForBrowser && current.serverUnreachable != unreachable) {
                        current.copy(serverUnreachable = unreachable)
                    } else {
                        current
                    }
                }
                return result
            }
        }

    /**
     * The one-time answer arrived. FIRST it is saved as the candidate, inside a section that a cancellation cannot
     * interrupt (no store read before it); the credentials are never live before the user id was verified.
     */
    private suspend fun onApproved(pending: PendingLogin, loginName: String, appPassword: String, relogin: Boolean) {
        // The server's own "server" field is not taken over: the checked base address stays (7.2 step 7).
        val fresh = Credentials(pending.baseUrl, loginName, appPassword)
        val withCandidate = pending.withCandidate(fresh)
        val saved = withContext(NonCancellable) {
            try {
                io { pendingLogins.save(withCandidate) }
                true
            } catch (e: Exception) {
                false
            }
        }
        if (!saved) {
            val revoked = revokeBestEffort(pending.baseUrl, fresh)
            deviceEntryState.value = !revoked
            clearPendingQuietly()
            viewState.value = SetupView.EnterServer(pending.baseUrl, SetupError.LOCAL_STORAGE_FAILED, relogin)
            return
        }
        viewState.value = SetupView.Discovering
        discoverFromCandidate(withCandidate, accountHint = null)
    }

    // ---- discovery ----

    private suspend fun discoverFromCandidate(pending: PendingLogin, accountHint: AccountRecord?) {
        val candidate = pending.candidate ?: return
        val base = pending.baseUrl
        val account = accountHint ?: accounts.account()
        val relogin = account != null
        shownBase = base
        shownRelogin = relogin
        viewState.value = SetupView.Discovering
        if (account != null && account.serverUrl != base) {
            otherAccount(pending, account)
            return
        }
        val dav = remote.dav(base, candidate)
        val principalHref = when (val result = dav.currentUserPrincipal()) {
            is DavResult.Failed -> return discoveryFailed(pending, relogin, result.failure)
            is DavResult.Ok -> result.value
        }
        val userId = userIdOfPrincipal(principalHref)
            ?: return run { viewState.value = SetupView.EnterServer(base, SetupError.UNEXPECTED_RESPONSE, relogin) }
        val info = when (val result = dav.principal(principalHref)) {
            is DavResult.Failed -> return discoveryFailed(pending, relogin, result.failure)
            is DavResult.Ok -> result.value
        }
        val discovery = AccountDiscovery(userId, principalHref, info.homeHref, info.displayName, info.defaultCalendarHref, info.userAddresses)
        promote(pending, candidate, discovery)
    }

    /**
     * Checks the user, then makes the candidate the live credentials and writes the account row in one locked step
     * (shielded from cancellation). With an account the check "same server and same user id" is unconditional.
     */
    private suspend fun promote(pending: PendingLogin, candidate: Credentials, discovery: AccountDiscovery) {
        val base = pending.baseUrl
        var conflicting: AccountRecord? = null
        var duplicate = false
        var reloginDone = false
        withContext(NonCancellable) {
            accounts.exclusively {
                // The process is leaving the slot (abortForLeave) or the account is being removed: store nothing.
                if (aborted) return@exclusively
                val existing = accounts.account()
                if (existing != null && (existing.userId != discovery.userId || existing.serverUrl != base)) {
                    conflicting = existing
                } else if (existing == null && isDuplicate(base, discovery.userId)) {
                    duplicate = true
                } else {
                    io { credentialStore.save(candidate) }
                    if (aborted) {
                        // The leave began while the credentials were written: take them back and write no account row.
                        io { credentialStore.clear() }
                    } else {
                        accounts.saveDiscovered(base, candidate.loginName, discovery, pending.serverVersion, time.now(), clearAuthProblem = existing != null)
                        reloginDone = existing != null
                    }
                }
            }
        }
        // From here on nothing of the "setup done" steps may run once the flow was stopped: the stored login stays for the caller.
        if (aborted) return
        conflicting?.let {
            otherAccount(pending, it)
            return
        }
        if (duplicate) {
            discardPending(pending, revokeCandidate = true)
            viewState.value = SetupView.EnterServer(base, SetupError.ACCOUNT_EXISTS, false)
            return
        }
        withContext(NonCancellable) { clearPendingQuietly() }
        if (aborted) return
        syncControl.unblock()
        syncScheduler.requestSoon(SyncTrigger.SETUP)
        shownRelogin = reloginDone
        viewState.value = SetupView.Done
    }

    private suspend fun discoveryFailed(pending: PendingLogin, relogin: Boolean, failure: RemoteFailure) {
        if (failure.isLoginRefusal()) {
            // The server does not accept the fresh login: it is useless, forget it so the next attempt logs in again.
            discardPending(pending, revokeCandidate = false)
        }
        // Any other failure keeps the candidate: the retry resumes the discovery without a second login.
        viewState.value = SetupView.EnterServer(pending.baseUrl, failure.toDiscoverySetupError(), relogin)
    }

    private suspend fun otherAccount(pending: PendingLogin, account: AccountRecord) {
        discardPending(pending, revokeCandidate = true)
        viewState.value = SetupView.EnterServer(account.serverUrl, SetupError.OTHER_ACCOUNT, true)
    }

    // ---- cancel and cleanup ----

    private suspend fun doCancel() {
        val pending = try {
            io { pendingLogins.load() }
        } catch (e: Exception) {
            null
        }
        if (pending != null) discardPending(pending, revokeCandidate = true)
        val account = try {
            accounts.account()
        } catch (e: Exception) {
            null
        }
        val prefill = pending?.baseUrl ?: account?.serverUrl ?: shownBase
        shownBase = prefill
        shownRelogin = account != null
        deviceEntryState.value = false
        viewState.value = SetupView.EnterServer(prefill, null, account != null)
    }

    /** Revokes a candidate if asked to (best effort) and deletes the pending record. */
    private suspend fun discardPending(pending: PendingLogin, revokeCandidate: Boolean) {
        withContext(NonCancellable) {
            val candidate = pending.candidate
            if (revokeCandidate && candidate != null) revokeBestEffort(pending.baseUrl, candidate)
            clearPendingQuietly()
        }
    }

    private suspend fun clearPendingQuietly() {
        try {
            io { pendingLogins.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // best effort: a stale record is dropped by the next start
        }
    }

    /** Revokes an app password that the app will not use (short timeout, never throws). True when the server confirmed. */
    private suspend fun revokeBestEffort(base: String, creds: Credentials): Boolean =
        withContext(NonCancellable) {
            withTimeoutOrNull(revokeTimeout.toMillis()) {
                try {
                    remote.appPassword(base, creds).revoke() is DavResult.Ok
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
            } ?: false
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
