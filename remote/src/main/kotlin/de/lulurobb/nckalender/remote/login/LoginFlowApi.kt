package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import java.time.Duration
import java.time.Instant

/** Constants of Nextcloud Login Flow v2 (prototyp-ergebnisse 1). */
object LoginFlow {
    /** Poll token and login token live 20 minutes from the first POST (server side `lifetime = 1200`). */
    val LIFETIME: Duration = Duration.ofMinutes(20)

    /** Time between two polls while the app is visible (architektur 7.2 step 6). */
    val POLL_INTERVAL: Duration = Duration.ofSeconds(2)
}

/** Nextcloud Login Flow v2 (KO-02, architektur 7.2 steps 3 and 6). Both calls are anonymous. */
interface LoginFlowApi {
    /**
     * `POST {baseUrl}/index.php/login/v2` without a body.
     *
     * Both URLs of the answer must be https, else `Protocol(INSECURE_URL)` (SE-01). The login page address is
     * rewritten onto the checked base when it names another origin ([LoginFlowStart.loginUrl]). The poll address of
     * the answer is checked but never used (see [poll]).
     */
    suspend fun start(baseUrl: String): DavResult<LoginFlowStart>

    /**
     * `POST {baseUrl}/index.php/login/v2/poll` with the form field `token`. The request always goes to the checked
     * [baseUrl], whatever host the server named as poll endpoint, so the poll token never leaves that host.
     *
     * 404 is [LoginPollResult.Pending]. 200 is [LoginPollResult.Approved] and is delivered by the server only once:
     * the caller must store the credentials at once. If a 200 answer cannot be used (not https, unreadable) the
     * credentials are lost and the flow has to be restarted.
     */
    suspend fun poll(baseUrl: String, pollToken: String): DavResult<LoginPollResult>
}

/**
 * Answer of the start call.
 *
 * @property loginUrl what the browser opens: the server's login page on the origin of the checked base address.
 * @property pollToken secret that the poll needs; [toString] hides it (SE-02).
 * @property startedAt time of the answer; the flow ends [LoginFlow.LIFETIME] later.
 */
data class LoginFlowStart(val loginUrl: String, val pollToken: String, val startedAt: Instant) {
    val expiresAt: Instant get() = startedAt.plus(LoginFlow.LIFETIME)

    override fun toString(): String = "LoginFlowStart(startedAt=$startedAt)"
}

/** Answer of one poll. */
sealed interface LoginPollResult {
    /** The user has not finished in the browser yet (HTTP 404). Poll again. */
    data object Pending : LoginPollResult

    data class Approved(val credentials: LoginCredentials) : LoginPollResult
}

/**
 * What the server hands out when the user has agreed. [server] is only checked to be https and is meant for
 * display and comparison, not to become the account's address (architektur 7.2 step 7). [toString] hides all values (SE-02).
 */
data class LoginCredentials(val server: String, val loginName: String, val appPassword: String) {
    override fun toString(): String = "LoginCredentials(redacted)"
}
