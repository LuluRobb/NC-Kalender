package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult

/** Checks the entered server address through `status.php` (KO-02, KO-05, architektur 7.2 step 2). */
interface StatusApi {
    /**
     * `GET {address}/status.php` with the interactive time limits. [address] is the normalized address from [ServerAddress.normalize].
     *
     * Redirects from https to https are followed (at most [StatusClient.MAX_REDIRECTS]); a redirect to http is never
     * followed (result `Protocol(INSECURE_URL)`). The base address of the result is the final address without `/status.php`.
     *
     * Failures for the core to map (`SetupError`): `Unreachable` = UNREACHABLE, `Certificate` = CERTIFICATE,
     * `NotFound` or `Protocol(NOT_NEXTCLOUD)` or `Protocol(UNREADABLE)` = NOT_NEXTCLOUD, `ServerError(503)` = MAINTENANCE,
     * other `ServerError` = SERVER_ERROR, other `Protocol` = UNEXPECTED_RESPONSE. A reachable server with
     * `maintenance=true` is a successful result, see [ServerStatus.maintenance].
     */
    suspend fun check(address: String): DavResult<ServerStatus>
}

/**
 * What `status.php` says about a Nextcloud server. Only reachable servers with `installed=true` get here.
 *
 * @property baseUrl final https address without `/status.php` and without trailing slash; becomes the account's server URL.
 * @property version the server version such as `30.0.2.2` (required: an answer without one is not taken for a Nextcloud).
 * @property maintenance the server is in maintenance mode (SetupError.MAINTENANCE).
 * @property needsDbUpgrade the server wants a database upgrade (treat like maintenance).
 * @property hostChanged the final address has another host or port than the typed one (a redirect led elsewhere); the app
 *   should show the final address to the user before it goes on.
 */
data class ServerStatus(
    val baseUrl: String,
    val version: String,
    val maintenance: Boolean,
    val needsDbUpgrade: Boolean,
    val hostChanged: Boolean,
)
