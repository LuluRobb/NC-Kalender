package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.boolOrNull
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/** Nextcloud remote wipe (architektur 7.2, prototyp-ergebnisse 1). The calls are anonymous: the app password is the form field `token`. */
interface WipeApi {
    /**
     * `POST {baseUrl}/index.php/core/wipe/check` with `token=<app password>`, asked once after a 401.
     * `{"wipe":true}` gives true. `{"wipe":false}` and 404 (no wipe requested) give false.
     */
    suspend fun check(baseUrl: String, appPassword: String): DavResult<Boolean>

    /** `POST {baseUrl}/index.php/core/wipe/success`, reports that the local data is gone. */
    suspend fun success(baseUrl: String, appPassword: String): DavResult<Unit>
}

/** OkHttp implementation of [WipeApi]. Built by `RemoteApiFactory`. */
internal class WipeClient(private val client: OkHttpClient) : WipeApi {

    override suspend fun check(baseUrl: String, appPassword: String): DavResult<Boolean> {
        val request = build(baseUrl, "index.php/core/wipe/check", appPassword)
            ?: return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL))
        return client.perform(request) { response ->
            when {
                response.code == 404 -> DavResult.Ok(false)
                !response.isSuccessful -> DavResult.Failed(failureOf(response))
                else -> {
                    val wipe = response.readJsonObject()?.boolOrNull("wipe")
                    if (wipe == null) {
                        DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
                    } else {
                        DavResult.Ok(wipe)
                    }
                }
            }
        }
    }

    override suspend fun success(baseUrl: String, appPassword: String): DavResult<Unit> {
        val request = build(baseUrl, "index.php/core/wipe/success", appPassword)
            ?: return DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL))
        return client.perform(request) { response ->
            if (response.isSuccessful) DavResult.Ok(Unit) else DavResult.Failed(failureOf(response))
        }
    }

    private fun build(baseUrl: String, path: String, appPassword: String): Request? {
        val base = parseHttpsBase(baseUrl) ?: return null
        return Request.Builder()
            .url(base.child(path))
            .post(FormBody.Builder().add("token", appPassword).build())
            .header("Accept", "application/json")
            .build()
    }
}
