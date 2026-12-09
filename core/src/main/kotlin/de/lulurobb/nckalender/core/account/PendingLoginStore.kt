package de.lulurobb.nckalender.core.account

import java.time.Instant

/**
 * A running Login Flow v2 (7.2 steps 3 to 6), kept so that a finished app process can continue it.
 *
 * @property baseUrl the checked base address of the server (becomes `account.server_url`).
 * @property loginUrl the page opened in the browser.
 * @property pollToken the secret token of the poll request. Never logged, [toString] hides everything.
 * @property startedAt when the flow started; it expires 20 minutes later (7.2 step 6).
 * @property serverVersion version from `status.php`, stored with the account when the login succeeds.
 * @property relogin the flow replaces the invalid app password of the existing account (KO-04).
 */
class PendingLogin(
    val baseUrl: String,
    val loginUrl: String,
    val pollToken: String,
    val startedAt: Instant,
    val serverVersion: String? = null,
    val relogin: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        other is PendingLogin && baseUrl == other.baseUrl && loginUrl == other.loginUrl &&
            pollToken == other.pollToken && startedAt == other.startedAt &&
            serverVersion == other.serverVersion && relogin == other.relogin

    override fun hashCode(): Int = listOf(baseUrl, loginUrl, pollToken, startedAt, serverVersion, relogin).hashCode()

    override fun toString(): String = "PendingLogin(hidden)"
}

/** Port for the running login (7.2 step 4). `:platform` encrypts it like the credentials. */
interface PendingLoginStore {
    /** The running login, or null. */
    fun load(): PendingLogin?

    /** Stores [login], replacing an older one. */
    fun save(login: PendingLogin)

    /** Deletes the running login (after success, expiry or cancel). */
    fun clear()
}

/** Stores nothing: [load] is always null. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpPendingLoginStore : PendingLoginStore {
    override fun load(): PendingLogin? = null

    override fun save(login: PendingLogin) = Unit

    override fun clear() = Unit
}

/** Keeps the running login in memory only. */
class InMemoryPendingLoginStore(private var stored: PendingLogin? = null) : PendingLoginStore {
    override fun load(): PendingLogin? = stored

    override fun save(login: PendingLogin) {
        stored = login
    }

    override fun clear() {
        stored = null
    }
}
