package de.lulurobb.nckalender.core.account

/**
 * Seam to the sync coordinator (7.9, 7.11 step 2), implemented by the sync packages. The account code stops background
 * runs through it; it does not know the engine.
 */
interface SyncControl {
    /**
     * Cancels the running sync run, waits until it has ended and refuses new runs until [unblock] (logout, KO-06).
     * Must not be called from inside a run, use [block] there.
     */
    suspend fun stopAndBlock()

    /** Refuses new runs; a running run is not touched (the caller is that run, or none runs). */
    fun block()

    /** Allows runs again; called when a setup or re-login completed. */
    fun unblock()
}

/** Does nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpSyncControl : SyncControl {
    override suspend fun stopAndBlock() = Unit

    override fun block() = Unit

    override fun unblock() = Unit
}

/** What the account code did after the server rejected the credentials. */
enum class AuthRejectionOutcome {
    /** There is no account (setup not done or already logged out): nothing to do. */
    NO_ACCOUNT,

    /** Only from `recheckRemoteWipe`: the account is ACTIVE, nothing was asked. */
    NOT_INVALID,

    /**
     * The account is now AUTH_INVALID (KO-04). Local data and the queue are kept, the sync rests until the re-login
     * completed.
     */
    MARKED_INVALID,

    /**
     * The server asked for a remote wipe: all local data is gone and the database is closed. The caller must stop
     * using the database at once.
     */
    WIPED,
}

/**
 * Seam from the sync engine to the account (7.8, 7.2): the engine calls it when a request was answered with 401.
 * [AccountService] implements it. It is called from inside the run, so it never waits for the run to end.
 */
interface AuthRejectionHandler {
    suspend fun authenticationRejected(): AuthRejectionOutcome
}

/** Closes the database connection so that its files can be deleted (7.11 step 5). `:platform` implements it. */
fun interface DatabaseCloser {
    fun close()
}

/** Closes nothing. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpDatabaseCloser : DatabaseCloser {
    override fun close() = Unit
}
