package de.lulurobb.nckalender.remote

import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.OkHttpDavClient
import de.lulurobb.nckalender.remote.dav.ContactSearch
import de.lulurobb.nckalender.remote.dav.ContactSearchClient
import de.lulurobb.nckalender.remote.github.GitHubHostPolicy
import de.lulurobb.nckalender.remote.github.GitHubDownloadApi
import de.lulurobb.nckalender.remote.github.GitHubReleasesApi
import de.lulurobb.nckalender.remote.github.OkHttpGitHubDownloadApi
import de.lulurobb.nckalender.remote.github.OkHttpGitHubReleasesApi
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.OkHttpFactory
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.UserAgent
import de.lulurobb.nckalender.remote.login.AppPasswordApi
import de.lulurobb.nckalender.remote.login.AppPasswordClient
import de.lulurobb.nckalender.remote.login.LoginFlowApi
import de.lulurobb.nckalender.remote.login.LoginFlowClient
import de.lulurobb.nckalender.remote.login.StatusApi
import de.lulurobb.nckalender.remote.login.StatusClient
import de.lulurobb.nckalender.remote.login.WipeApi
import de.lulurobb.nckalender.remote.login.WipeClient
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import de.lulurobb.nckalender.remote.login.parseHttpsBase
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Instant

/**
 * Entry point of the module for the HTTP clients that exist so far (architektur 7.1, 7.12, 3.2). :core and
 * :platform create one factory with the User-Agent and ask it for the clients; OkHttp types do not leave the module.
 *
 * All clients of one factory share a connection pool. The Nextcloud clients send Basic authentication to the account's
 * server only; the GitHub clients send none and may only talk to the hosts of [GitHubHostPolicy]. Certificates are
 * always checked with the platform's trust (SE-01), there is no switch to relax that.
 *
 * Time limits: [HttpTimeouts.INTERACTIVE] unless said otherwise.
 */
class RemoteApiFactory internal constructor(
    base: OkHttpClient,
    userAgent: String,
    private val githubApi: HttpUrl,
    private val githubHosts: HostPolicy,
    private val now: () -> Instant,
) {
    /** @param userAgent from [de.lulurobb.nckalender.remote.http.UserAgent.build], sent with every request. */
    constructor(userAgent: String) : this(OkHttpClient(), userAgent, GITHUB_API, GitHubHostPolicy, Instant::now)

    init {
        require(UserAgent.isValid(userAgent)) { "User-Agent must be printable ASCII" }
    }

    private val http = OkHttpFactory(base, userAgent)

    /** `status.php` check of the entered address (follows https to https redirects, at most five). */
    fun statusApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): StatusApi = StatusClient(http.anonymous(timeouts))

    /** Login Flow v2 start and poll, anonymous. */
    fun loginFlowApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): LoginFlowApi =
        LoginFlowClient(http.anonymous(timeouts), now)

    /** Remote wipe check and report, anonymous (the app password is a form field). */
    fun wipeApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): WipeApi = WipeClient(http.anonymous(timeouts))

    /**
     * Revokes the app password of [credentials] on logout; default time limit 5 s for everything (architektur 7.11).
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address (the caller got it from `StatusApi`).
     */
    fun appPasswordApi(
        baseUrl: String,
        credentials: RemoteCredentials,
        timeouts: HttpTimeouts = HttpTimeouts.LOGOUT,
    ): AppPasswordApi {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return AppPasswordClient(http.nextcloud(base, credentials, timeouts), base)
    }

    /**
     * CalDAV client for the account at [baseUrl] with Basic authentication for that server only (7.1). [xmlParsers] is the
     * platform parser on Android and kxml2 in tests. Default time limits: [HttpTimeouts.BACKGROUND]; pass
     * [HttpTimeouts.INTERACTIVE] for the setup discovery and manual actions.
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address.
     */
    fun davClient(
        baseUrl: String,
        credentials: RemoteCredentials,
        xmlParsers: XmlParserFactory,
        timeouts: HttpTimeouts = HttpTimeouts.BACKGROUND,
    ): DavClient {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return OkHttpDavClient(http.nextcloud(base, credentials, timeouts), base, xmlParsers)
    }

    /**
     * The contact search of the attendee search (TN-01) for the account at [baseUrl], read only. Default time limits
     * [HttpTimeouts.INTERACTIVE] (the user waits for it).
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address.
     */
    fun contactSearch(
        baseUrl: String,
        credentials: RemoteCredentials,
        xmlParsers: XmlParserFactory,
        timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE,
    ): ContactSearch {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return ContactSearchClient(http.nextcloud(base, credentials, timeouts), base, xmlParsers)
    }

    /** Update check at GitHub; redirects only to the hosts of [GitHubHostPolicy]. */
    fun gitHubReleasesApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): GitHubReleasesApi =
        OkHttpGitHubReleasesApi(http.github(timeouts, githubHosts), githubApi, githubHosts, now)

    /** APK download from GitHub (UP-02, UP-05); same host policy as [gitHubReleasesApi], default limits [HttpTimeouts.DOWNLOAD]. */
    fun gitHubDownloadApi(timeouts: HttpTimeouts = HttpTimeouts.DOWNLOAD): GitHubDownloadApi =
        OkHttpGitHubDownloadApi(http.github(timeouts, githubHosts))

    private companion object {
        val GITHUB_API: HttpUrl = "https://api.github.com/".toHttpUrl()
    }
}
