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
     * the caller must store the credentials at once. The 2xx answer is handled shielded from cancellation, so the
     * credentials are not dropped between arrival and handling. If it cannot be read to the end (I/O error after the
     * headers) the result is `Protocol(ANSWER_LOST)`; if it is unreadable or lacks login name or password it is
     * `Protocol(UNREADABLE)` or `Protocol(MISSING_FIELD)`. All three are terminal: the app tells the user to start
     * again and to remove the orphaned device entry in the Nextcloud security settings. A missing or non-https `server`
     * field is not fatal ([LoginCredentials.server] is null then).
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
 * What the server hands out when the user has agreed. [server] is display-only: it is null when the answer had none or a
 * non-https one (that is not fatal, the validated base address is what the app stores). It is meant for
 * display and comparison, not to become the account's address (architektur 7.2 step 7). [toString] hides all values (SE-02).
 */
data class LoginCredentials(val server: String?, val loginName: String, val appPassword: String) {
    override fun toString(): String = "LoginCredentials(redacted)"
}
