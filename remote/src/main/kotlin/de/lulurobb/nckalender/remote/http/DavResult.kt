package de.lulurobb.nckalender.remote.http

/**
 * Result of one remote call (architektur 7.4). Shared by all clients of this module: the CalDAV client,
 * the login clients and the GitHub client. A failure carries only a [RemoteFailure] class, never an
 * exception text, an address or a response body (SE-02).
 */
sealed interface DavResult<out T> {
    data class Ok<T>(val value: T) : DavResult<T>
    data class Failed(val failure: RemoteFailure) : DavResult<Nothing>
}

/** Maps the value of a successful result, passes a failure through. */
inline fun <T, R> DavResult<T>.map(transform: (T) -> R): DavResult<R> = when (this) {
    is DavResult.Ok -> DavResult.Ok(transform(value))
    is DavResult.Failed -> this
}

/**
 * Error classes of a remote call (SY-07, KO-04, architektur 7.8). Fixed set, no free text: the classes are
 * safe to show, store and compare.
 */
sealed interface RemoteFailure {
    /** DNS, connect, timeout, no route, connection dropped. The normal case on the road (SY-07, KO-05). */
    data object Unreachable : RemoteFailure

    /** TLS handshake or peer verification failed. Never bypassed (SE-01). */
    data object Certificate : RemoteFailure

    /** 401: the credentials are not valid (any more) (KO-04). */
    data object AuthInvalid : RemoteFailure

    /** 403 other than a stale sync token. */
    data object Forbidden : RemoteFailure

    /** 404 on a collection or resource. */
    data object NotFound : RemoteFailure

    /** 403 with DAV:valid-sync-token (set by the CalDAV client, not by [FailureClassifier.classifyStatus]). */
    data object InvalidSyncToken : RemoteFailure

    /** 400, 405, 409 (other), 413, 415, 422 and further client errors on PUT/DELETE (M6). */
    data class Rejected(val status: Int) : RemoteFailure

    /** 429 (also GitHub rate limit): try again later. */
    data class Throttled(val retryAfterSeconds: Long?) : RemoteFailure

    /** 5xx including 503 maintenance, and 408 (a transient timeout). [retryAfterSeconds] is Retry-After if sent, capped at one hour. */
    data class ServerError(val status: Int, val retryAfterSeconds: Long? = null) : RemoteFailure

    /** 507 quota exhausted. */
    data object InsufficientStorage : RemoteFailure

    /** Unparsable answer, unexpected redirect, refused address. [issue] is one of the [ProtocolIssue] codes. */
    data class Protocol(val issue: String) : RemoteFailure
}

/** Fixed codes for [RemoteFailure.Protocol]. They contain no content of the answer. */
object ProtocolIssue {
    /** The body is not the expected JSON or XML, or is too large. */
    const val UNREADABLE = "unreadable"

    /** The server answered, but it is not a Nextcloud (no status.php JSON with installed=true). */
    const val NOT_NEXTCLOUD = "not-nextcloud"

    /** A required field is missing or has the wrong type. */
    const val MISSING_FIELD = "missing-field"

    /** An address is not https (SE-01). */
    const val INSECURE_URL = "insecure-url"

    /** A redirect where none is expected, or without a usable target. */
    const val UNEXPECTED_REDIRECT = "unexpected-redirect"

    /** More redirects than allowed. */
    const val TOO_MANY_REDIRECTS = "too-many-redirects"

    /** A host that is not on the list of allowed hosts (SE-03). */
    const val FOREIGN_HOST = "foreign-host"

    /** The HTTP exchange itself was malformed (java.net.ProtocolException and similar). */
    const val MALFORMED_EXCHANGE = "malformed-exchange"

    /** A sync-collection answer that is cut short (a 507 entry for the collection): it must not be applied. */
    const val TRUNCATED = "truncated"

    /** The server does not support the report for this collection (501, 405, or `supported-report` in an error). */
    const val UNSUPPORTED_REPORT = "unsupported-report"

    /** The data of one object is not valid UTF-8 (the decoder substituted U+FFFD); fetch it with GET. */
    const val ENCODING = "encoding"

    /** An href has a `.` or `..` segment. */
    const val INVALID_HREF = "invalid-href"

    /** An answer names an href that was not asked for or lies outside the collection. */
    const val FOREIGN_HREF = "foreign-href"

    /** An answer exceeds the limits of this module (text, elements, bytes). */
    const val TOO_LARGE = "too-large"

    /** A successful answer that the server delivers only once (Login Flow poll) could not be read to the end: it is lost. */
    const val ANSWER_LOST = "answer-lost"

    /** The request could not be built from the given input (for example an invalid repository name). */
    const val INVALID_REQUEST = "invalid-request"

    /** A download whose size differs from the announced or the expected size (too long, too short, other Content-Length) (UP-05). */
    const val SIZE_MISMATCH = "size-mismatch"

    /** The local target file or its folder could not be written (not a network problem). */
    const val LOCAL_IO = "local-io"
}
