package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Revokes the app password of this device in Nextcloud on logout (KO-06, architektur 7.11 step 3). */
interface AppPasswordApi {
    /**
     * `DELETE {base}/ocs/v2.php/core/apppassword` with Basic authentication and `OCS-APIRequest: true`.
     * Success is HTTP 200. The caller does not care about the result: the local account is removed in any case.
     */
    suspend fun revoke(): DavResult<Unit>
}

/** OkHttp implementation of [AppPasswordApi]. [client] carries the Basic authentication for [base]. */
internal class AppPasswordClient(
    private val client: OkHttpClient,
    private val base: HttpUrl,
) : AppPasswordApi {

    override suspend fun revoke(): DavResult<Unit> {
        val request = Request.Builder()
            .url(base.child("ocs/v2.php/core/apppassword"))
            .delete()
            .header("OCS-APIRequest", "true")
            .header("Accept", "application/json")
            .build()
        return client.perform(request) { response ->
            if (response.isSuccessful) DavResult.Ok(Unit) else DavResult.Failed(failureOf(response))
        }
    }
}
