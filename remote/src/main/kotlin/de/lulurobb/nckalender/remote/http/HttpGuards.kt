package de.lulurobb.nckalender.remote.http

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Raised by the guards of this module when a request must not be sent: an address that is not https (SE-01)
 * or a host outside the allowed list (SE-03). The message is only the fixed [issue] code, never the address.
 * [FailureClassifier] maps it to [RemoteFailure.Protocol].
 */
internal class RefusedAddressException(val issue: String) : IOException(issue)

/**
 * Decides which hosts a client may talk to (SE-03). Checked before a connection is opened, for the first
 * request and for every redirect hop.
 */
fun interface HostPolicy {
    fun allows(host: String): Boolean

    /** Whether the port of the address is allowed too; the default allows every port (the policies of the public map services say 443 only). */
    fun allowsPort(port: Int): Boolean = true
}

/** Refuses every request whose address is not https, before anything is sent (SE-01). */
internal object HttpsOnlyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!chain.request().url.isHttps) throw RefusedAddressException(ProtocolIssue.INSECURE_URL)
        return chain.proceed(chain.request())
    }
}

/** Sets the same User-Agent on every request (architektur 7.1). */
internal class UserAgentInterceptor(private val userAgent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
}

/**
 * Adds Basic authentication and refuses every request to another origin (scheme, host, port) than the account's server,
 * before a connection is opened (SE-03): the CalDAV client builds addresses from server-supplied hrefs, so this is the last guard.
 */
internal class BasicAuthInterceptor(
    private val origin: HttpUrl,
    credentials: RemoteCredentials,
) : Interceptor {
    // Built once: the interceptor keeps only the finished header value, not the two parts.
    private val header: String =
        Credentials.basic(credentials.loginName, credentials.appPassword, StandardCharsets.UTF_8)

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val sameOrigin = url.scheme == origin.scheme && url.host == origin.host && url.port == origin.port
        if (!sameOrigin) throw RefusedAddressException(ProtocolIssue.FOREIGN_HOST)
        val request = chain.request().newBuilder().header("Authorization", header).build()
        return chain.proceed(request)
    }
}

/** Refuses requests to hosts that the [policy] does not allow, before a connection is opened (SE-03). */
internal class HostPolicyInterceptor(private val policy: HostPolicy) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!policy.allows(url.host) || !policy.allowsPort(url.port)) throw RefusedAddressException(ProtocolIssue.FOREIGN_HOST)
        return chain.proceed(chain.request())
    }
}
