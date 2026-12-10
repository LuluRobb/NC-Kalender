package de.lulurobb.nckalender.remote.http

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathBuilderException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLKeyException
import javax.net.ssl.SSLProtocolException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.test.Test
import kotlin.test.assertEquals
import java.util.concurrent.CancellationException
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class FailureClassifierTest {

    @Test
    fun `exceptions map to their class (7_8 table)`() {
        val table: List<Pair<Throwable, RemoteFailure>> = listOf(
            UnknownHostException("h") to RemoteFailure.Unreachable,
            ConnectException("c") to RemoteFailure.Unreachable,
            SocketTimeoutException("t") to RemoteFailure.Unreachable,
            NoRouteToHostException("n") to RemoteFailure.Unreachable,
            InterruptedIOException("timeout") to RemoteFailure.Unreachable,
            SocketException("Connection reset") to RemoteFailure.Unreachable,
            EOFException() to RemoteFailure.Unreachable,
            IOException("other") to RemoteFailure.Unreachable,
            SSLException("connection closed") to RemoteFailure.Unreachable,
            SSLHandshakeException("Remote host terminated the handshake") to RemoteFailure.Unreachable,
            SSLHandshakeException("handshake").apply { initCause(EOFException()) } to RemoteFailure.Unreachable,
            SSLProtocolException("Connection reset") to RemoteFailure.Unreachable,
            SSLKeyException("key") to RemoteFailure.Unreachable,
            SSLPeerUnverifiedException("Hostname example.org not verified") to RemoteFailure.Certificate,
            IOException("wrapped", CertificateException("chain")) to RemoteFailure.Certificate,
            SSLHandshakeException("PKIX path building failed").apply { initCause(CertificateException("chain")) } to RemoteFailure.Certificate,
            SSLHandshakeException("validation").apply { initCause(CertPathValidatorException("expired")) } to RemoteFailure.Certificate,
            SSLException("outer", SSLHandshakeException("inner").apply { initCause(CertPathBuilderException("no path")) }) to RemoteFailure.Certificate,
            ProtocolException("bad") to RemoteFailure.Protocol(ProtocolIssue.MALFORMED_EXCHANGE),
            IllegalStateException("not io") to RemoteFailure.Protocol(ProtocolIssue.UNREADABLE),
            RefusedAddressException(ProtocolIssue.INSECURE_URL) to RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL),
            RefusedAddressException(ProtocolIssue.FOREIGN_HOST) to RemoteFailure.Protocol(ProtocolIssue.FOREIGN_HOST),
        )
        for ((error, expected) in table) {
            assertEquals(expected, FailureClassifier.classify(error), "for ${error.javaClass.simpleName}")
        }
    }

    @Test
    fun `a refused address wins over a wrapped trust problem`() {
        val error = IOException("outer", RefusedAddressException(ProtocolIssue.FOREIGN_HOST))
        assertEquals(RemoteFailure.Protocol(ProtocolIssue.FOREIGN_HOST), FailureClassifier.classify(error))
    }

    @Test
    fun `a certificate problem on one address is not hidden by a refused connection on another`() {
        // OkHttp tries all addresses of a host and attaches the earlier errors as suppressed to the last one.
        val last = ConnectException("refused").apply { addSuppressed(SSLHandshakeException("untrusted").apply { initCause(CertificateException("chain")) }) }
        assertEquals(RemoteFailure.Certificate, FailureClassifier.classify(last))
        val onlyRefused = ConnectException("refused").apply { addSuppressed(ConnectException("also refused")) }
        assertEquals(RemoteFailure.Unreachable, FailureClassifier.classify(onlyRefused))
    }

    @Test
    fun `statuses map to their class (7_8 table)`() {
        val table: List<Pair<Int, RemoteFailure?>> = listOf(
            200 to null, 201 to null, 204 to null, 207 to null,
            301 to RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT),
            302 to RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT),
            308 to RemoteFailure.Protocol(ProtocolIssue.UNEXPECTED_REDIRECT),
            400 to RemoteFailure.Rejected(400),
            401 to RemoteFailure.AuthInvalid,
            403 to RemoteFailure.Forbidden,
            404 to RemoteFailure.NotFound,
            405 to RemoteFailure.Rejected(405),
            409 to RemoteFailure.Rejected(409),
            412 to RemoteFailure.Rejected(412),
            413 to RemoteFailure.Rejected(413),
            415 to RemoteFailure.Rejected(415),
            422 to RemoteFailure.Rejected(422),
            429 to RemoteFailure.Throttled(null),
            500 to RemoteFailure.ServerError(500),
            502 to RemoteFailure.ServerError(502),
            408 to RemoteFailure.ServerError(408),
            503 to RemoteFailure.ServerError(503),
            504 to RemoteFailure.ServerError(504),
            507 to RemoteFailure.InsufficientStorage,
        )
        for ((status, expected) in table) {
            assertEquals(expected, FailureClassifier.classifyStatus(status), "for status $status")
        }
    }

    @Test
    fun `Retry-After seconds are read for 429 and nothing else`() {
        assertEquals(RemoteFailure.Throttled(120), FailureClassifier.classifyStatus(429, "120"))
        assertEquals(RemoteFailure.Throttled(7), FailureClassifier.classifyStatus(429, " 7 "))
        assertEquals(RemoteFailure.Throttled(null), FailureClassifier.classifyStatus(429, "Wed, 21 Oct 2026 07:28:00 GMT"))
        assertEquals(RemoteFailure.Throttled(null), FailureClassifier.classifyStatus(429, "-5"))
        assertEquals(RemoteFailure.ServerError(503, 30), FailureClassifier.classifyStatus(503, "30"))
        assertNull(FailureClassifier.parseRetryAfterSeconds(null))
    }

    @Test
    fun `failure classes never carry the text of the exception`() {
        val text = "secret-host.example.org password=hunter2"
        val failure = FailureClassifier.classify(IOException(text))
        assertFalse(failure.toString().contains("hunter2"))
        assertFalse(failure.toString().contains("secret-host"))
    }

    @Test
    fun `cancellation is rethrown and never classified`() {
        assertFailsWith<CancellationException> { FailureClassifier.classify(CancellationException("job cancelled")) }
    }

    @Test
    fun `a 503 keeps Retry-After and every Retry-After is capped at one hour`() {
        assertEquals(RemoteFailure.ServerError(503, 120), FailureClassifier.classifyStatus(503, "120"))
        assertEquals(RemoteFailure.ServerError(503, 3600), FailureClassifier.classifyStatus(503, "999999999999"))
        assertEquals(RemoteFailure.Throttled(3600), FailureClassifier.classifyStatus(429, "86400"))
        assertEquals(RemoteFailure.ServerError(500, null), FailureClassifier.classifyStatus(500, "tomorrow"))
        assertEquals(3600L, FailureClassifier.parseRetryAfterSeconds("3601"))
        assertEquals(3600L, FailureClassifier.parseRetryAfterSeconds("3600"))
    }

    @Test
    fun `408 is transient like a 5xx and not a permanent rejection`() {
        assertEquals(RemoteFailure.ServerError(408, 5), FailureClassifier.classifyStatus(408, "5"))
    }
}
