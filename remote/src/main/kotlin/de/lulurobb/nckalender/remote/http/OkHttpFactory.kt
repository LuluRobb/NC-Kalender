package de.lulurobb.nckalender.remote.http

import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/**
 * Builds the OkHttp clients of this module from one base, so that they share one connection pool and one
 * dispatcher (architektur 7.1, 7.12).
 *
 * All clients: no automatic redirects (see [perform]), https only, one User-Agent, no cookies, no cache.
 * The Nextcloud client adds Basic authentication for the account's server only. The GitHub client has no
 * authentication and a host allow list.
 *
 * Nothing here relaxes certificate checks: the default trust of the platform is used. Tests hand in a base
 * client that trusts their own test certificate (internal constructor only).
 */
internal class OkHttpFactory(base: OkHttpClient, userAgent: String) {

    private val shared: OkHttpClient = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(HttpsOnlyInterceptor)
        .addInterceptor(UserAgentInterceptor(userAgent))
        .build()

    /** Client without authentication: Login Flow, status.php, wipe check. */
    fun anonymous(timeouts: HttpTimeouts): OkHttpClient = shared.withTimeouts(timeouts)

    /** Client with Basic authentication for [origin] only. */
    fun nextcloud(origin: HttpUrl, credentials: RemoteCredentials, timeouts: HttpTimeouts): OkHttpClient =
        shared.newBuilder().addInterceptor(BasicAuthInterceptor(origin, credentials)).build().withTimeouts(timeouts)

    /** Client without authentication that refuses every host outside [hostPolicy]. */
    fun github(timeouts: HttpTimeouts, hostPolicy: HostPolicy): OkHttpClient =
        shared.newBuilder().addInterceptor(HostPolicyInterceptor(hostPolicy)).build().withTimeouts(timeouts)

    private fun OkHttpClient.withTimeouts(timeouts: HttpTimeouts): OkHttpClient = newBuilder()
        .connectTimeout(timeouts.connect)
        .readTimeout(timeouts.read)
        .writeTimeout(timeouts.write)
        .callTimeout(timeouts.call)
        .build()
}
