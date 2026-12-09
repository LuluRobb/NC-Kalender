package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.objectOrNull
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import de.lulurobb.nckalender.remote.http.stringOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant

/** OkHttp implementation of [LoginFlowApi]. Built by `RemoteApiFactory`. */
internal class LoginFlowClient(
    private val client: OkHttpClient,
    private val now: () -> Instant = Instant::now,
) : LoginFlowApi {

    override suspend fun start(baseUrl: String): DavResult<LoginFlowStart> {
        val base = parseHttpsBase(baseUrl) ?: return refused()
        val request = Request.Builder()
            .url(base.child("index.php/login/v2"))
            .post(ByteArray(0).toRequestBody())
            .header("Accept", "application/json")
            .build()
        return client.perform(request) { response ->
            if (!response.isSuccessful) return@perform DavResult.Failed(failureOf(response))
            val body = response.readJsonObject() ?: return@perform protocol(ProtocolIssue.UNREADABLE)
            val poll = body.objectOrNull("poll") ?: return@perform protocol(ProtocolIssue.MISSING_FIELD)
            val token = poll.stringOrNull("token") ?: return@perform protocol(ProtocolIssue.MISSING_FIELD)
            val endpoint = poll.stringOrNull("endpoint") ?: return@perform protocol(ProtocolIssue.MISSING_FIELD)
            val login = body.stringOrNull("login") ?: return@perform protocol(ProtocolIssue.MISSING_FIELD)

            // The poll endpoint is only checked, never used: polls go to the checked base (architektur 7.2, m9).
            val endpointUrl = endpoint.toHttpUrlOrNull() ?: return@perform protocol(ProtocolIssue.UNREADABLE)
            if (!endpointUrl.isHttps) return@perform protocol(ProtocolIssue.INSECURE_URL)
            val loginUrl = login.toHttpUrlOrNull() ?: return@perform protocol(ProtocolIssue.UNREADABLE)
            if (!loginUrl.isHttps) return@perform protocol(ProtocolIssue.INSECURE_URL)
            if (loginUrl.username.isNotEmpty() || loginUrl.password.isNotEmpty()) {
                return@perform protocol(ProtocolIssue.UNREADABLE)
            }
            DavResult.Ok(LoginFlowStart(onBaseOrigin(loginUrl, base).toString(), token, now()))
        }
    }

    override suspend fun poll(baseUrl: String, pollToken: String): DavResult<LoginPollResult> {
        val base = parseHttpsBase(baseUrl) ?: return refused()
        if (pollToken.isEmpty()) return protocol(ProtocolIssue.INVALID_REQUEST)
        val request = Request.Builder()
            .url(base.child("index.php/login/v2/poll"))
            .post(FormBody.Builder().add("token", pollToken).build())
            .header("Accept", "application/json")
            .build()
        // protectSuccess: the 2xx handler runs inside a NonCancellable block that keeps the caller's dispatcher (see runHandler in
        // RemoteCall.kt). That is what stops a cancellation from discarding the one-time answer between its arrival and
        // this code, and it relies on how kotlinx.coroutines treats withContext(NonCancellable): keep the test
        // "a shielded success handler finishes and delivers its result although the caller is cancelled".
        return client.perform(request, protectSuccess = true) { response ->
            if (response.code == 404) return@perform DavResult.Ok(LoginPollResult.Pending)
            if (!response.isSuccessful) return@perform DavResult.Failed(failureOf(response))
            // From here on the answer is the one-time delivery: every problem is terminal, nothing is retried.
            val body = try {
                response.readJsonObject()
            } catch (_: IOException) {
                return@perform protocol(ProtocolIssue.ANSWER_LOST)
            } ?: return@perform protocol(ProtocolIssue.UNREADABLE)
            val loginName = body.stringOrNull("loginName") ?: return@perform protocol(ProtocolIssue.MISSING_FIELD)
            val appPassword = body.stringOrNull("appPassword") ?: return@perform protocol(ProtocolIssue.MISSING_FIELD)
            // The server field is display-only: an unusable value does not throw the credentials away.
            val server = body.stringOrNull("server")?.takeIf { it.toHttpUrlOrNull()?.isHttps == true }
            DavResult.Ok(LoginPollResult.Approved(LoginCredentials(server, loginName, appPassword)))
        }
    }

    /**
     * Same origin (host and port): the login address is opened as it is. Another origin (a misconfigured proxy often
     * reports an internal host name): scheme, host and port become those of the base, path and token stay.
     */
    private fun onBaseOrigin(login: HttpUrl, base: HttpUrl): HttpUrl =
        if (login.host.equals(base.host, ignoreCase = true) && login.port == base.port) {
            login
        } else {
            login.newBuilder().scheme(base.scheme).host(base.host).port(base.port).build()
        }

    private fun refused(): DavResult.Failed = protocol(ProtocolIssue.INSECURE_URL)

    private fun protocol(issue: String): DavResult.Failed = DavResult.Failed(RemoteFailure.Protocol(issue))
}
