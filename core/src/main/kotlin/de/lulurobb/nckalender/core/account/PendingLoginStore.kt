package de.lulurobb.nckalender.core.account

import java.time.Instant

/**
 * A running Login Flow v2 (7.2 steps 3 to 6), kept so that a finished app process can continue it.
 *
 * After the server delivered the one-time answer the same record also holds the approved but not yet verified
 * credentials ([candidate]): one write saves them, so the answer is never lost between arrival and saving and the poll
 * token is never used again. The candidate becomes the live credentials only together with the account row
 * (7.2 step 8, KO-04), so a re-login never overwrites working credentials before the user id was verified.
 *
 * @property baseUrl the checked base address of the server (becomes `account.server_url`).
 * @property loginUrl the page opened in the browser.
 * @property pollToken the secret token of the poll request. Never logged, [toString] hides everything.
 * @property startedAt when the flow started; it expires 20 minutes later (7.2 step 6). A candidate does not expire.
 * @property serverVersion version from `status.php`, stored with the account when the login succeeds.
 * @property relogin whether the flow was started for an existing account. Informational: the flow derives it from the
 *   existence of the account row, never from this value.
 * @property candidate the credentials the server delivered, until they were verified and promoted, or null.
 */
class PendingLogin(
    val baseUrl: String,
    val loginUrl: String,
    val pollToken: String,
    val startedAt: Instant,
    val serverVersion: String? = null,
    val relogin: Boolean = false,
    val candidate: Credentials? = null,
) {
    /** The same record with [candidate] set; the poll token is kept but the flow never polls once a candidate exists. */
    fun withCandidate(candidate: Credentials): PendingLogin =
        PendingLogin(baseUrl, loginUrl, pollToken, startedAt, serverVersion, relogin, candidate)

    override fun equals(other: Any?): Boolean =
        other is PendingLogin && baseUrl == other.baseUrl && loginUrl == other.loginUrl &&
            pollToken == other.pollToken && startedAt == other.startedAt &&
            serverVersion == other.serverVersion && relogin == other.relogin && candidate == other.candidate

    override fun hashCode(): Int = listOf(baseUrl, loginUrl, pollToken, startedAt, serverVersion, relogin, candidate).hashCode()

    override fun toString(): String = "PendingLogin(hidden)"
}

/**
 * Port for the running login (7.2 step 4) and its candidate credentials. `:platform` encrypts it like the credentials
 * (the candidate is a secret as well). [save] replaces the whole record in one durable write.
 */
interface PendingLoginStore {
    /**
     * The running login, or null when there is none or it is permanently unreadable. A transient failure throws
     * [CredentialsUnavailableException] (same contract as [CredentialStore.load]); the flow then neither starts a
     * second login nor drops anything.
     */
    fun load(): PendingLogin?

    /** Stores [login], replacing an older one, immediately and durably. */
    fun save(login: PendingLogin)

    /** Deletes the running login with its candidate (after success, expiry, cancel or teardown). Idempotent. */
    fun clear()
}

/** Stores nothing: [load] is always null. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpPendingLoginStore : PendingLoginStore {
    override fun load(): PendingLogin? = null

    override fun save(login: PendingLogin) = Unit

    override fun clear() = Unit
}

/** Keeps the running login in memory only. */
class InMemoryPendingLoginStore(initial: PendingLogin? = null) : PendingLoginStore {
    @Volatile
    private var stored: PendingLogin? = initial

    override fun load(): PendingLogin? = stored

    override fun save(login: PendingLogin) {
        stored = login
    }

    override fun clear() {
        stored = null
    }
}
