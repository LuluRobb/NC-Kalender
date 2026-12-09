package de.lulurobb.nckalender.servercheck

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.opentest4j.TestAbortedException
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Properties
import java.util.concurrent.TimeUnit
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** Namespaces of the DAV dialects (same identifiers the app uses). */
object Ns {
    const val DAV = "DAV:"
    const val CALDAV = "urn:ietf:params:xml:ns:caldav"
    const val CS = "http://calendarserver.org/ns/"
    const val OC = "http://owncloud.org/ns"
    const val NC = "http://nextcloud.com/ns"
    const val IC = "http://apple.com/ns/ical/"
    const val SABRE = "http://sabredav.org/ns"
}

/** One test account. [alias] is what logs and recorded files show instead of the real login. */
class Account(val login: String, val password: String, val alias: String) {
    override fun toString(): String = alias
}

/** The content of server-check.properties. Never printed. */
class Config(
    val server: String,
    val user1: Account,
    val user2: Account,
    val allowWrite: Boolean,
    val subscriptionUrl: String?,
    val allowScheduling: Boolean = false,
) {
    override fun toString(): String = "Config(redacted)"

    companion object {
        fun file(): File = File(System.getenv("USERPROFILE") ?: System.getProperty("user.home"), ".nck/server-check.properties")

        /** Config or the reason why there is none (a clear skip message, never a secret). */
        fun load(file: File = file()): Pair<Config?, String?> {
            if (!file.isFile) return null to "Keine Konfiguration gefunden: ${file.path} fehlt (Anleitung: docs/servertest-plan.md)"
            val p = Properties()
            try {
                file.inputStream().use { p.load(it) }
            } catch (e: IOException) {
                return null to "Konfigurationsdatei nicht lesbar (${e.javaClass.simpleName})"
            }
            fun get(key: String): String? = p.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
            val missing = listOf("server", "user1", "password1", "user2", "password2").filter { get(it) == null }
            if (missing.isNotEmpty()) return null to "Konfiguration unvollstaendig, es fehlen die Schluessel: ${missing.joinToString()}"
            val server = get("server")!!
            val url = server.toHttpUrlOrNull()
            if (url == null || url.scheme != "https") return null to "Schluessel server muss eine https-Adresse sein"
            val sub = get("subscriptionUrl")
            val config = Config(
                server = server,
                user1 = Account(get("user1")!!, get("password1")!!, "user1"),
                user2 = Account(get("user2")!!, get("password2")!!, "user2"),
                allowWrite = get("allowWrite")?.equals("true", ignoreCase = true) == true,
                subscriptionUrl = sub,
                allowScheduling = get("allowScheduling")?.equals("true", ignoreCase = true) == true,
            )
            return config to null
        }

    }
}

internal fun String.toHttpUrlOrNull(): HttpUrl? = try { toHttpUrl() } catch (_: IllegalArgumentException) { null }

/** Replaces host, user ids, display names, addresses and passwords by fixed placeholders (one pass, longest first). */
class Sanitizer {
    private val map = LinkedHashMap<String, String>()
    private var regex: Regex? = null

    @Synchronized
    fun add(real: String?, alias: String) {
        val text = real?.trim().orEmpty()
        if (text.length < 2) return
        for (variant in setOf(text, URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20"))) {
            if (map.putIfAbsent(variant.lowercase(), alias) == null) regex = null
        }
    }

    /** Registers everything of [c] that must never show up: host, accounts, passwords and the subscription address. */
    fun register(c: Config) {
        val url = c.server.removePrefix("https://")
        add(url.substringBefore('/'), "server.invalid")
        add(url.substringBefore('/').substringBefore(':'), "server.invalid")
        add(c.user1.login, "user1")
        add(c.user2.login, "user2")
        add(c.user1.password, "***")
        add(c.user2.password, "***")
        c.subscriptionUrl?.let { u ->
            val masked = "https://subscription.invalid/source"
            add(u, masked)
            add(u.replace("&", "&amp;"), masked)
            u.toHttpUrlOrNull()?.let { parsed ->
                add(parsed.host, "subscription.invalid")
                if (parsed.encodedPath.length > 1) add(parsed.encodedPath, "/path")
                parsed.encodedQuery?.let { q ->
                    add(q, "query")
                    q.split('&').map { it.substringAfter('=', "") }.filter { it.length >= 4 }.forEach { add(it, "token") }
                }
            }
        }
    }

    @Synchronized
    fun clean(text: String): String {
        if (map.isEmpty()) return text
        val rx = regex ?: Regex(
            map.keys.sortedByDescending { it.length }.joinToString("|") { "(?<![A-Za-z0-9])" + Regex.escape(it) + "(?![A-Za-z0-9])" },
            RegexOption.IGNORE_CASE,
        ).also { regex = it }
        return rx.replace(text) { map[it.value.lowercase()] ?: "***" }
    }
}

/** A failed expectation with a message that is safe to print. */
class ServerCheckError(message: String) : AssertionError(message)

class Resp(val status: Int, val headers: Map<String, String>, val body: String) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/** Small raw HTTP helper (candidate for :remote where the app needs the same call). Basic auth, https only, no redirects. */
class Raw(config: Config, account: Account) {
    private val base: HttpUrl = config.server.toHttpUrl()
    private val origin: HttpUrl = base.newBuilder().encodedPath("/").query(null).fragment(null).build()

    /** The sub path of the server without trailing slash (empty for a server at the root). */
    val basePath: String = base.encodedPath.trimEnd('/')

    private val authorization = Credentials.basic(account.login, account.password, StandardCharsets.UTF_8)
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host != base.host || request.url.scheme != "https") throw IOException("foreign target")
            chain.proceed(request.newBuilder().header("Authorization", authorization).header("User-Agent", USER_AGENT).build())
        }
        .build()

    /** [path] is an encoded absolute path, with an optional query. */
    fun call(
        method: String,
        path: String,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        contentType: String = XML,
    ): Resp {
        val url = origin.resolve(path) ?: throw ServerCheckError("Ungueltiger Pfad")
        val requestBody = if (method == "GET" || method == "HEAD" || method == "DELETE") null else (body ?: "").toRequestBody(contentType.toMediaType())
        val builder = Request.Builder().url(url).method(method, requestBody)
        headers.forEach { (k, v) -> builder.header(k, v) }
        try {
            client.newCall(builder.build()).execute().use { response ->
                val map = HashMap<String, String>()
                for (name in response.headers.names()) map[name.lowercase()] = response.headers.values(name).joinToString(", ")
                return Resp(response.code, map, response.body.string())
            }
        } catch (e: IOException) {
            throw ServerCheckError("Netzwerkfehler (${e.javaClass.simpleName}) bei $method")
        }
    }

    companion object {
        const val XML = "application/xml; charset=utf-8"
        const val ICS = "text/calendar; charset=utf-8"
        const val USER_AGENT = "NC Kalender servercheck"
    }
}

/** DOM helpers for the answers (JDK parser, namespace aware, secure processing). */
object Xml {
    fun parse(text: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        return factory.newDocumentBuilder().parse(text.byteInputStream(StandardCharsets.UTF_8))
    }

    fun Document.all(ns: String, local: String): List<Element> = nodes(getElementsByTagNameNS(ns, local))

    fun Element.all(ns: String, local: String): List<Element> = nodes(getElementsByTagNameNS(ns, local))

    fun Element.first(ns: String, local: String): Element? = all(ns, local).firstOrNull()

    fun Element.kids(): List<Element> {
        val result = ArrayList<Element>()
        var n = firstChild
        while (n != null) {
            if (n is Element) result += n
            n = n.nextSibling
        }
        return result
    }

    private fun nodes(list: org.w3c.dom.NodeList): List<Element> = (0 until list.length).mapNotNull { list.item(it) as? Element }
}

/** Writes sanitized raw answers to servercheck/recorded/ (git-ignored until reviewed). */
class Recorder(private val sanitizer: Sanitizer) {
    private val dir = File(System.getProperty("nck.servercheck.recorded") ?: "recorded")
    private val shown = listOf("etag", "content-type", "x-sabre-status", "link", "x-activity-last-given", "dav", "location")

    /**
     * Stores one exchange as [id].txt. [includeBody] false keeps only the length of the answer (answers that may hold
     * content of pre-existing calendars). Own request bodies are stored, they are made by the suite.
     */
    fun record(id: String, method: String, path: String, requestBody: String?, response: Resp, includeBody: Boolean = true, bodyFilter: ((String) -> String)? = null) {
        val text = StringBuilder()
        text.append(method).append(' ').append(path).append('\n')
        if (!requestBody.isNullOrEmpty()) text.append("\n--- request body\n").append(requestBody).append('\n')
        text.append("\n--- status ").append(response.status).append('\n')
        for (name in shown) response.header(name)?.let { text.append(name).append(": ").append(it).append('\n') }
        text.append("\n--- response body\n")
        text.append(
            when {
                !includeBody -> "(not recorded, ${response.body.length} chars)"
                bodyFilter != null -> bodyFilter(response.body)
                else -> response.body
            },
        ).append('\n')
        dir.mkdirs()
        File(dir, "$id.txt").writeText(sanitizer.clean(text.toString()).replace("\r\n", "\n"), StandardCharsets.UTF_8)
    }
}

/** Result lines on stdout, always sanitized. */
object Report {
    fun line(id: String, state: String, text: String) {
        println(Env.sanitizer.clean("[$id] $state - $text"))
    }
}

/** Collects the facts of one check for its result line. */
class Facts {
    private val parts = ArrayList<String>()
    fun add(text: String) { parts += text }
    fun text(): String = parts.joinToString("; ")
}

/** Runs one check: prints the result line, turns every failure into a sanitized [ServerCheckError], passes skips through. */
fun step(id: String, title: String, block: Facts.() -> Unit) {
    val facts = Facts()
    try {
        Env.requireConfig()
        facts.block()
    } catch (skip: TestAbortedException) {
        Report.line(id, "UEBERSPRUNGEN", "$title: ${skip.message}")
        throw skip
    } catch (e: Throwable) {
        val text = Env.sanitizer.clean(if (e is ServerCheckError) e.message.orEmpty() else "${e.javaClass.simpleName}: ${e.message}")
        Report.line(id, "FEHLER", "$title: $text")
        throw ServerCheckError("[$id] $title: $text")
    }
    Report.line(id, "OK", "$title: ${facts.text()}")
}

/** Skips the current check with a message. */
fun skip(message: String): Nothing {
    throw TestAbortedException(message)
}

/** Skips the current check when there is no usable configuration. */
fun skipUnless(config: Config?, reason: String?) {
    if (config == null) skip(reason ?: "keine Konfiguration")
}

fun expect(condition: Boolean, message: String) {
    if (!condition) throw ServerCheckError(message)
}
