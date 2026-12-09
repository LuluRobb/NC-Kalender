package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.PrincipalInfo
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import kotlinx.coroutines.runBlocking
import org.kxml2.io.KXmlParser
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Shared state of the suite: configuration, sanitizer, recorder and one session per account. */
object Env {
    private val loaded: Pair<Config?, String?> = Config.load()
    val config: Config? = loaded.first
    val sanitizer = Sanitizer()
    val recorder = Recorder(sanitizer)

    init {
        config?.let { c ->
            val url = c.server.removePrefix("https://")
            sanitizer.add(url.substringBefore('/'), "server.invalid")
            sanitizer.add(url.substringBefore('/').substringBefore(':'), "server.invalid")
            sanitizer.add(c.user1.login, "user1")
            sanitizer.add(c.user2.login, "user2")
            sanitizer.add(c.user1.password, "***")
            sanitizer.add(c.user2.password, "***")
        }
    }

    private val factory by lazy { RemoteApiFactory("NC Kalender/0.1.0 (servercheck)") }
    private val parsers = XmlParserFactory { KXmlParser() }

    val session1: Session by lazy { Session(config!!.user1, "User One") }
    val session2: Session by lazy { Session(config!!.user2, "User Two") }

    /** Skips the current check when there is no configuration. */
    fun requireConfig() {
        if (config == null) skip(loaded.second ?: "keine Konfiguration")
    }

    /** Skips the current check unless writing is allowed. */
    fun requireWrite() {
        requireConfig()
        if (!config!!.allowWrite) skip("Schreibpruefungen aus: allowWrite=true fehlt in server-check.properties")
    }

    class Session(val account: Account, val displayAlias: String) {
        val config: Config = Env.config!!
        val raw = Raw(config, account)
        val dav: DavClient = factory.davClient(config.server, RemoteCredentials(account.login, account.password), parsers)

        /** Principal href from discovery, canonical, with trailing slash. */
        val principalHref: String by lazy { runBlocking { dav.currentUserPrincipal() }.need("current-user-principal") }

        val principal: PrincipalInfo by lazy { runBlocking { dav.principal(principalHref) }.need("principal") }

        /** The user id as the server knows it (last segment of the principal), registered for masking. */
        val userId: String by lazy {
            val id = URLDecoder.decode(principalHref.trimEnd('/').substringAfterLast('/'), StandardCharsets.UTF_8)
            sanitizer.add(id, account.alias)
            sanitizer.add(principal.displayName, displayAlias)
            principal.userAddresses.forEach { sanitizer.add(it.removePrefix("mailto:"), "${account.alias}@server.invalid") }
            id
        }

        val home: String by lazy { principal.homeHref }

        fun calendarPath(slug: String): String = home + URLEncoder.encode(slug, StandardCharsets.UTF_8).replace("+", "%20") + "/"

        fun prepare(): Session {
            userId
            return this
        }
    }
}

/** Unwraps a result or fails the check with the failure class (never with content). */
fun <T> DavResult<T>.need(what: String): T = when (this) {
    is DavResult.Ok -> value
    is DavResult.Failed -> throw ServerCheckError("$what fehlgeschlagen: $failure")
}
