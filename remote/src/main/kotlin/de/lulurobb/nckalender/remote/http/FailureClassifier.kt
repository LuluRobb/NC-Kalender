package de.lulurobb.nckalender.remote.http

import java.io.IOException
import java.net.ProtocolException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLKeyException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException

/**
 * Pure mapping from exceptions and HTTP status codes to [RemoteFailure] (SY-07, KO-04, SE-02,
 * architektur 7.8). Nothing of the exception or the response is kept: no message, no address, no body.
 */
object FailureClassifier {

    /**
     * Classifies an exception thrown by a call. Cancellation must be rethrown by the caller before this is
     * used; it is not a failure of the server.
     *
     * - TLS handshake, peer verification and certificate errors (anywhere in the cause chain or among the suppressed errors): [RemoteFailure.Certificate].
     * - Refused hosts and addresses raised by this module's guards: [RemoteFailure.Protocol].
     * - Every other I/O problem (unknown host, connect, timeouts, no route, dropped connection, other SSL
     *   errors such as a connection reset): [RemoteFailure.Unreachable].
     * - Anything unexpected that is not I/O (for example unreadable JSON): [RemoteFailure.Protocol].
     */
    fun classify(error: Throwable): RemoteFailure {
        val chain = related(error)
        chain.firstOrNull { it is RefusedAddressException }?.let { refused ->
            return RemoteFailure.Protocol((refused as RefusedAddressException).issue)
        }
        if (chain.any { isCertificateProblem(it) }) return RemoteFailure.Certificate
        return when (error) {
            is ProtocolException -> RemoteFailure.Protocol(ProtocolIssue.MALFORMED_EXCHANGE)
            is IOException -> RemoteFailure.Unreachable
            else -> RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)
        }
    }

    /**
     * The exception, its causes and its suppressed exceptions, at most [MAX_RELATED] in total. OkHttp tries every
     * address of a host and throws the last error with the earlier ones attached as suppressed: a certificate
     * problem on the first address must not be hidden by a refused connection on the second (for example IPv6).
     */
    private fun related(error: Throwable): List<Throwable> {
        val seen = LinkedHashSet<Throwable>()
        val queue = ArrayDeque<Throwable>().apply { add(error) }
        while (queue.isNotEmpty() && seen.size < MAX_RELATED) {
            val next = queue.removeFirst()
            if (!seen.add(next)) continue
            next.cause?.let { queue.add(it) }
            queue.addAll(next.suppressed)
        }
        return seen.toList()
    }

    /** Any other SSLException (for example "connection closed") is a dropped connection, not a trust problem. */
    private fun isCertificateProblem(error: Throwable): Boolean = when (error) {
        is SSLHandshakeException, is SSLPeerUnverifiedException, is SSLProtocolException,
        is SSLKeyException, is CertificateException -> true
        else -> false
    }

    /**
     * Classifies an HTTP status of a finished exchange. Returns null for success (1xx and 2xx).
     *
     * 403 is returned as [RemoteFailure.Forbidden]: only the CalDAV client can tell the stale sync token
     * (DAV:valid-sync-token in the body) apart. 412 and the 409 with no-uid-conflict are results of PUT and
     * DELETE that the CalDAV client handles itself before it asks here; asked here they count as [RemoteFailure.Rejected].
     *
     * @param retryAfter the raw Retry-After header, used for 429. Only the delay-seconds form is understood.
     */
    fun classifyStatus(status: Int, retryAfter: String? = null): RemoteFailure? = when {
        status < 300 -> null
        status < 400 -> RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT)
        status == 401 -> RemoteFailure.AuthInvalid
        status == 403 -> RemoteFailure.Forbidden
        status == 404 -> RemoteFailure.NotFound
        status == 429 -> RemoteFailure.Throttled(parseRetryAfterSeconds(retryAfter))
        status < 500 -> RemoteFailure.Rejected(status)
        status == 507 -> RemoteFailure.InsufficientStorage
        else -> RemoteFailure.ServerError(status)
    }

    /** Delay-seconds form of Retry-After. A date, a negative or an unreadable value gives null. */
    fun parseRetryAfterSeconds(value: String?): Long? =
        value?.trim()?.toLongOrNull()?.takeIf { it >= 0 }

    private const val MAX_RELATED = 16
}
