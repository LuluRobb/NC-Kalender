package de.lulurobb.nckalender.remote.http

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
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
 * [handler] runs on the IO dispatcher with the final response and may read its body. The response is closed afterwards.
 */
internal suspend fun <T> OkHttpClient.perform(
    request: Request,
    maxRedirects: Int = 0,
    handler: (Response) -> DavResult<T>,
): DavResult<T> {
    var current = request
    var followed = 0
    while (true) {
        val response = try {
            newCall(current).await()
        } catch (e: IOException) {
            return DavResult.Failed(FailureClassifier.classify(e))
        }
        val target = if (maxRedirects > 0 && request.method == "GET" && response.isRedirect) {
            response.header("Location")?.let { response.request.url.resolve(it) }
        } else {
            null
        }
        if (target == null) {
            return try {
                withContext(Dispatchers.IO) { response.use(handler) }
            } catch (e: IOException) {
                DavResult.Failed(FailureClassifier.classify(e))
            }
        }
        response.close()
        followed++
        if (followed > maxRedirects) return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.TOO_MANY_REDIRECTS))
        current = request.newBuilder().url(target).build()
    }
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
internal fun Response.readJsonObject(limit: Long = MAX_JSON_BYTES): JsonObject? {
    val text = peekBody(limit).string()
    return try {
        Json.parseToJsonElement(text) as? JsonObject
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
