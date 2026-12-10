package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.login.AppPasswordApi
import de.lulurobb.nckalender.remote.login.LoginFlowApi
import de.lulurobb.nckalender.remote.login.StatusApi
import de.lulurobb.nckalender.remote.login.WipeApi
import de.lulurobb.nckalender.remote.xml.XmlParserFactory

/**
 * The server side of the account code (KO-02 to KO-06, 7.2, 7.3, 7.11): the `:remote` interfaces it needs, behind one seam
 * so that tests plug in fakes. Addresses and app passwords go only to the server they belong to (SE-01, SE-02). Interactive time limits everywhere except where [appPassword] says otherwise.
 */
interface AccountRemote {
    /** `status.php` check of an entered address (7.2 step 2). */
    fun status(): StatusApi

    /** Login Flow v2 start and poll (7.2 steps 3 and 6). */
    fun loginFlow(): LoginFlowApi

    /** Remote wipe check and report (7.2). */
    fun wipe(): WipeApi

    /** Revokes the app password of [credentials] with the short logout time limit (7.11 step 3). */
    fun appPassword(baseUrl: String, credentials: Credentials): AppPasswordApi

    /** CalDAV client of the account for the discovery (7.3 steps 1 and 2), interactive time limits. */
    fun dav(baseUrl: String, credentials: Credentials): DavClient
}

/** The production [AccountRemote] over the `:remote` factory. [xmlParsers] is the platform parser on Android. */
class RemoteApiAccountRemote(
    private val factory: RemoteApiFactory,
    private val xmlParsers: XmlParserFactory,
) : AccountRemote {
    override fun status(): StatusApi = factory.statusApi()

    override fun loginFlow(): LoginFlowApi = factory.loginFlowApi()

    override fun wipe(): WipeApi = factory.wipeApi()

    override fun appPassword(baseUrl: String, credentials: Credentials): AppPasswordApi =
        factory.appPasswordApi(baseUrl, credentials.toRemote())

    override fun dav(baseUrl: String, credentials: Credentials): DavClient =
        factory.davClient(baseUrl, credentials.toRemote(), xmlParsers, HttpTimeouts.INTERACTIVE)

    private fun Credentials.toRemote(): RemoteCredentials = RemoteCredentials(loginName, appPassword)
}
