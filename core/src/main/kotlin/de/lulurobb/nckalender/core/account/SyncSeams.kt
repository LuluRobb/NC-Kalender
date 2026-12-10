package de.lulurobb.nckalender.core.account

/**
 * Seam to the sync coordinator (KO-06, 7.9, 7.11 step 2), implemented by the sync packages. The account code stops background
 * runs through it; it does not know the engine.
 *
 * Which methods may be called from inside a sync run (the remote wipe is found by a run itself, 7.2):
 *
 * - [block] and [unblock] may. They must not suspend and must not take a lock that a running run, [stopAndBlock] or the
 *   scheduler can hold (a flag or an atomic is enough), so that a run that calls the account code can never deadlock
 *   with it.
 * - [stopAndBlock] must not: it waits for the run to end and would wait for itself. The account code calls it only
 *   when no run can be the caller (logout, the wipe re-check at app start) and always inside a timeout, so even a
 *   run that hangs cannot block a logout or the start of the app. After the timeout the account code goes on; a run
 *   that is still alive must treat every exception after [block] as an abort (the database may be closed).
 */
interface SyncControl {
    /**
     * Cancels the running sync run, waits until it has ended and refuses new runs until [unblock] (logout, KO-06).
     * Must not be called from inside a run, use [block] there. May throw; the caller catches everything but cancellation.
     */
    suspend fun stopAndBlock()

    /** Refuses new runs; a running run is not touched (the caller is that run, or none runs). Non-suspending and lock-free. */
    fun block()

    /** Allows runs again; called when a setup or re-login completed. Non-suspending and lock-free. */
    fun unblock()
}

/** Does nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpSyncControl : SyncControl {
    override suspend fun stopAndBlock() = Unit

    override fun block() = Unit

    override fun unblock() = Unit
}

/**
 * What the account code did after the server rejected the credentials (KO-04, KO-06, 7.2).
 *
 * Contract after [WIPED] and [WIPE_INCOMPLETE]: the database is closed and the caller must stop using it at once; the
 * app process must be restarted by the Android side (nothing in `:core` can open a new database). At the next start
 * the pending teardown is finished first ([AccountTeardown.completePendingTeardown]).
 */
enum class AuthRejectionOutcome {
    /** There is no account (setup not done or already logged out): nothing to do. */
    NO_ACCOUNT,

    /** Only from `recheckRemoteWipe`: the account is ACTIVE, nothing was asked. */
    NOT_INVALID,

    /**
     * Another call already handled this failure (the account is AUTH_INVALID already), or the credentials that were
     * rejected are not the stored ones any more (a re-login finished meanwhile; the failure is stale). Nothing was
     * changed and nothing was asked. The run just ends its own work.
     */
    ALREADY_HANDLED,

    /**
     * The account is now AUTH_INVALID (KO-04). Local data and the queue are kept, the sync rests until the re-login
     * completed.
     */
    MARKED_INVALID,

    /**
     * The server asked for a remote wipe and everything local is gone, the database is closed. The caller must stop
     * using the database at once and the app process must be restarted. Also the answer to a late call after a
     * teardown of this process closed the database (logout or wipe): stop and restart.
     */
    WIPED,

    /**
     * The server asked for a remote wipe, the database is closed, but a step failed (for example the files could not
     * be deleted). The marker stays, the work is finished at the next start. Same duty for the caller as for [WIPED].
     */
    WIPE_INCOMPLETE,

    /**
     * The credentials cannot be read right now ([CredentialsUnavailableException]). Nothing was changed, nothing was
     * asked, no wipe was decided. The run ends and the call is repeated later (next run or next start).
     */
    TRY_LATER,
}

/**
 * Seam from the sync engine to the account (KO-04, 7.8, 7.2): the engine calls [authenticationRejected] when a request was
 * answered with 401. [AccountService] implements it. It is called from inside the run, so it never waits for the run to
 * end.
 */
interface AuthRejectionHandler {
    /**
     * The server rejected [rejected], the credentials the failed run used (it must pass exactly what it read from
     * [credentialsForRun]). Idempotent and serialised: parallel failures run the state change and the wipe check once;
     * a failure of credentials that are not the stored ones any more has no effect ([AuthRejectionOutcome.ALREADY_HANDLED]).
     * See [AuthRejectionOutcome] for what the caller must do after a wipe.
     */
    suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome

    /**
     * The credentials a sync run must use, or null when the run must not start with them. An account row without
     * loadable credentials counts as "authentication invalid" (KO-04): the account becomes AUTH_INVALID here and the
     * engine ends the run with the AUTH_INVALID outcome. Also null without an account or after a teardown.
     */
    suspend fun credentialsForRun(): Credentials?
}

/**
 * Closes the database connection so that its files can be deleted (7.11 step 5). `:platform` implements it.
 *
 * Contract (B1): after a completed logout or remote wipe the app process is restarted by the Android side, because
 * nothing can replace a closed database in the objects that hold it ([AccountRepository], the setup flow, the logout
 * service, all UI flows). Therefore [close] must make the database unusable for everyone, including a reminder refresh
 * or a sync run that is still in flight (they fail or become no-ops), and nothing in `:core` touches the database after
 * it: the account code answers "no account" from then on ([AccountRepository] with its closed check). [close] is
 * idempotent: a teardown that is run again calls it again. At app start, when a pending teardown is finished, it is
 * not called at all (no database is open yet).
 */
fun interface DatabaseCloser {
    fun close()
}

/** Closes nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpDatabaseCloser : DatabaseCloser {
    override fun close() = Unit
}
