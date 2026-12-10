package de.lulurobb.nckalender.remote.http

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Runs one request and turns every failure into a [RemoteFailure] (SE-02: nothing of the exception survives).
 *
 * Redirects are never followed by OkHttp itself (the clients are built with followRedirects(false), see
 * [OkHttpFactory]). With [maxRedirects] greater than zero, a GET follows up to that many redirects here, so that
 * every hop passes the https and host guards of the client before a connection is opened. Without it a redirect
 * is a [ProtocolIssue.UNEXPECTED_REDIRECT] (architektur 7.12, m8).
 *
 * [handler] runs on the IO dispatcher with the final response and may read its body. Cancelling the coroutine
 * cancels the OkHttp call for the whole duration, including the body read, and the response is closed on every path.
 * With [protectSuccess] the handler of a 2xx answer runs shielded from cancellation: use it for an answer that the
 * server delivers only once, so that the data is not dropped between arrival and handling.
 */
internal suspend fun <T> OkHttpClient.perform(
    request: Request,
    maxRedirects: Int = 0,
    protectSuccess: Boolean = false,
    handler: (Response) -> DavResult<T>,
): DavResult<T> {
    var current = request
    var followed = 0
    while (true) {
        val call = newCall(current)
        val response = try {
            call.await()
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            return DavResult.Failed(FailureClassifier.classify(e))
        }
        val target = if (maxRedirects > 0 && request.method == "GET" && response.isRedirect) {
            response.header("Location")?.let { response.request.url.resolve(it) }
        } else {
            null
        }
        if (target == null) {
            return try {
                runHandler(call, response, protectSuccess && response.isSuccessful, handler)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                DavResult.Failed(FailureClassifier.classify(e))
            } finally {
                response.close()
            }
        }
        response.close()
        followed++
        if (followed > maxRedirects) return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.TOO_MANY_REDIRECTS))
        current = request.newBuilder().url(target).build()
    }
}

/**
 * Runs [handler] on the IO dispatcher. A watchdog child cancels the call when the coroutine is cancelled, which makes a
 * blocking body read fail at once. With [shielded] the work is not cancellable and, because the outer NonCancellable
 * block keeps the caller's dispatcher, its result is still returned when the caller was cancelled meanwhile (it is not
 * discarded by a re-dispatch). The caller must use that result before its next suspension point.
 */
private suspend fun <T> runHandler(
    call: Call,
    response: Response,
    shielded: Boolean,
    handler: (Response) -> DavResult<T>,
): DavResult<T> {
    suspend fun work(): DavResult<T> = withContext(Dispatchers.IO) {
        coroutineScope {
            val watchdog = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    call.cancel()
                }
            }
            try {
                response.use(handler)
            } finally {
                watchdog.cancel()
            }
        }
    }
    return if (shielded) withContext(NonCancellable) { work() } else work()
}

/** Result for a status outside 2xx: the class from [FailureClassifier], or the fallback for a status that is not an error. */
internal fun failureOf(response: Response): RemoteFailure =
    FailureClassifier.classifyStatus(response.code, response.header("Retry-After"))
        ?: RemoteFailure.Protocol(ProtocolIssue.UNREADABLE)

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, _, _ -> response.close() }
        }
    })
}
/** Largest JSON body that is read. Larger bodies are cut, which makes them unreadable. */
internal const val MAX_JSON_BYTES = 2L * 1024 * 1024

/** The body as a JSON object, or null when it is not JSON, not an object or longer than [limit]. */
internal fun Response.readJsonObject(limit: Long = MAX_JSON_BYTES): JsonObject? = readJsonElement(limit) as? JsonObject

/** The body as a JSON value of any kind (for an answer that is an array), or null when it is not JSON or longer than [limit] (a cut body does not parse). */
internal fun Response.readJsonElement(limit: Long = MAX_JSON_BYTES): JsonElement? {
    val text = peekBody(limit).string()
    return try {
        Json.parseToJsonElement(text)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** A non-empty string value, or null when the key is missing, not a string or empty. */
internal fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }

/** A boolean value (JSON true or false, not a string), or null. */
internal fun JsonObject.boolOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

/** A nested object, or null. */
internal fun JsonObject.objectOrNull(key: String): JsonObject? = this[key] as? JsonObject
