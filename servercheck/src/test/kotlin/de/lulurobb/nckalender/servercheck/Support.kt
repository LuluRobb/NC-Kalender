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
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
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

    /** The words these identifiers consist of (lower case): the sanitizer never uses one of them as a name to mask. */
    val words: Set<String> = listOf(DAV, CALDAV, CS, OC, NC, IC, SABRE)
        .flatMap { it.split(Regex("[^A-Za-z0-9]+")) }.filter { it.isNotEmpty() }.map { it.lowercase() }.toSet()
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
    /** Optional name or id of a group in which both test accounts are members (key shareGroup); without it the group colour probe is skipped. */
    val shareGroup: String? = null,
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
                shareGroup = get("shareGroup"),
            )
            return config to null
        }

    }
}

internal fun String.toHttpUrlOrNull(): HttpUrl? = try { toHttpUrl() } catch (_: IllegalArgumentException) { null }

/**
 * Replaces host, user ids, display names, addresses and passwords by fixed placeholders (one pass, longest first), then
 * looks for the same secrets hidden in base64 or percent-encoded tokens. [leaks] is the last check before a file is written.
 */
class Sanitizer {
    private val map = LinkedHashMap<String, String>()
    private var regex: Regex? = null
    private var aliasRegex: Regex? = null

    @Synchronized
    fun add(real: String?, alias: String) {
        val text = real?.trim().orEmpty()
        if (text.length < 2) return
        // The same value as the server may write it: percent encoded, JSON escaped (slash, non-ASCII) or XML escaped (&amp;).
        val variants = setOf(text, URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20"), Scrub.jsonEscape(text), Scrub.xmlEscape(text))
        for (variant in variants) {
            if (map.putIfAbsent(variant.lowercase(), alias) == null) {
                regex = null
                aliasRegex = null
            }
        }
    }

    /** Registers everything of [c] that must never show up: host, accounts, passwords and the subscription address. */
    fun register(c: Config) {
        // The parsed address: scheme in any case, port, user info and an IDN host are all dealt with by the URL parser.
        val url = c.server.toHttpUrlOrNull()
        val host = url?.host
            ?: c.server.replace(Regex("^[A-Za-z][A-Za-z0-9+.-]*://"), "").substringBefore('/').substringAfterLast('@').substringBefore(':')
        add(host, "server.invalid")
        add(java.net.IDN.toUnicode(host), "server.invalid")
        if (url != null) {
            add("$host:${url.port}", "server.invalid")
            add(url.username.takeIf { it.isNotEmpty() }, "user1")
            add(url.password.takeIf { it.isNotEmpty() }, "***")
        }
        // The name part of the host (second level label) is often the name of the instance as well (theming, mail domain).
        // Words of the well-known DAV namespace addresses are left out: masking them would damage every recorded XML body.
        host.split('.').let { labels ->
            if (labels.size >= 2) {
                labels[labels.size - 2]
                    .takeIf { it.length >= 4 && !"server.invalid".contains(it.lowercase()) && it.lowercase() !in Ns.words }
                    ?.let { add(it, "server") }
            }
        }
        add(c.user1.login, "user1")
        add(c.user2.login, "user2")
        add(c.user1.password, "***")
        add(c.user2.password, "***")
        c.subscriptionUrl?.let { u ->
            val masked = "https://subscription.invalid/source"
            add(u, masked)
            add(u.replace(Regex("^[A-Za-z][A-Za-z0-9+.-]*://"), "https://"), masked)
            // A scheme the URL parser refuses (webcal://, webcals://) is read as https: host, path and query are the same.
            (u.toHttpUrlOrNull() ?: u.replace(Regex("^[A-Za-z][A-Za-z0-9+.-]*://"), "https://").toHttpUrlOrNull())?.let { parsed ->
                add(parsed.username.takeIf { it.isNotEmpty() }, "subscription-user")
                add(parsed.password.takeIf { it.isNotEmpty() }, "***")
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
            map.keys.sortedByDescending { it.length }.joinToString("|") { wholeWord(it) },
            RegexOption.IGNORE_CASE,
        ).also { regex = it }
        val plain = rx.replace(text) { map[it.value.lowercase()] ?: "***" }
        return maskEncoded(plain)
    }

    /**
     * True if [text] still holds a registered value, plain or hidden in an encoded token, also in its JSON and XML decoded
     * form (escaped slash, \uXXXX, &amp;). The recorder refuses such a text. Short values count too, without any boundary
     * rule: a false positive only means that the file is not recorded.
     */
    @Synchronized
    fun leaks(text: String): Boolean {
        val decoded = Scrub.unescape(text)
        return holds(text) || (decoded != text && holds(decoded))
    }

    /**
     * The placeholders [clean] writes (user1, server.invalid, query, ***, ...) are replaced by a neutral character before the
     * check, as whole words like in [clean]: a registered value that is a part of a placeholder (a login that is literally
     * "user1") must not make every recorded text a leak. A value inside a longer word is still found.
     */
    private fun withoutAliases(text: String): String {
        val rx = aliasRegex ?: Regex(
            map.values.distinct().sortedByDescending { it.length }.joinToString("|") { wholeWord(it) },
            RegexOption.IGNORE_CASE,
        ).also { aliasRegex = it }
        return rx.replace(text, "\u0000")
    }

    private fun holds(raw: String): Boolean {
        val text = if (map.isEmpty()) raw else withoutAliases(raw)
        val lower = text.lowercase()
        return map.keys.any { lower.contains(it) } || maskEncoded(text) != text
    }

    /** Replaces base64 and percent-encoded tokens whose decoded content holds a registered value. */
    private fun maskEncoded(text: String): String {
        // A short value (a login of three letters) is found in almost every decoded token: only values of 4 and more count here.
        val secrets = map.keys.filter { it.length >= 4 }
        fun hides(decoded: String): Boolean = decoded.lowercase().let { d -> secrets.any { d.contains(it) } }
        val afterBase64 = BASE64_TOKEN.replace(text) { m -> if (base64Variants(m.value).any(::hides)) "<masked>" else m.value }
        return PERCENT_TOKEN.replace(afterBase64) { m ->
            val decoded = try { URLDecoder.decode(m.value, StandardCharsets.UTF_8) } catch (_: IllegalArgumentException) { "" }
            if (hides(decoded)) "<masked>" else m.value
        }
    }

    /** The token decoded from each of the four possible alignments (a token may start inside a longer base64 text). */
    private fun base64Variants(token: String): List<String> {
        val normal = token.trimEnd('=').replace('-', '+').replace('_', '/')
        return (0..3).mapNotNull { skip ->
            var part = normal.drop(skip)
            if (part.length % 4 == 1) part = part.dropLast(1)
            try {
                String(Base64.getDecoder().decode(part + "=".repeat((4 - part.length % 4) % 4)), StandardCharsets.ISO_8859_1)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    private companion object {
        /** [value] as a pattern that does not match inside a longer word; an edge that is an ASCII symbol needs no boundary. */
        fun wholeWord(value: String): String {
            fun symbol(c: Char) = c.code < 128 && !c.isLetterOrDigit()
            val before = if (symbol(value.first())) "" else "(?<![A-Za-z0-9])"
            val after = if (symbol(value.last())) "" else "(?![A-Za-z0-9])"
            return before + Regex.escape(value) + after
        }

        val BASE64_TOKEN = Regex("[A-Za-z0-9+/_-]{10,}={0,2}")
        val PERCENT_TOKEN = Regex("(?:[A-Za-z0-9._~-]|%[0-9A-Fa-f]{2})*%[0-9A-Fa-f]{2}(?:[A-Za-z0-9._~-]|%[0-9A-Fa-f]{2})*")
    }
}

/** Removes parts of recorded JSON that identify the instance or a person. Text based: the suite has no JSON library. */
object Scrub {
    /** Names of JSON objects that are dropped completely (capability blocks with the server name, address, slogan, logos). */
    private val droppedObjects = listOf("theming")

    /** Names of string fields whose value is replaced (links hold hosts, paths with the login, ids). */
    private val maskedFields = listOf("link", "instanceid")

    private val ESCAPE = Regex("""\\\\|\\/|\\"|\\u([0-9a-fA-F]{4})""")
    private val ENTITY = Regex("&(amp|lt|gt|quot|apos|#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6});")

    /**
     * [text] as PHP writes it into JSON: `/`, quote and backslash with a backslash in front, and every non-ASCII character
     * as backslash-u and 4 hex digits.
     */
    fun jsonEscape(text: String): String = buildString {
        for (c in text) {
            when {
                c == '/' -> append("\\/")
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c.code > 127 -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
    }

    /** [text] with the five XML special characters written as entities. */
    fun xmlEscape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    /** The text with JSON escapes (escaped slash, quote, backslash, backslash-u; not control characters) and XML entities decoded. */
    fun unescape(text: String): String {
        val json = ESCAPE.replace(text) { m ->
            when {
                m.value == "\\/" -> "/"
                m.value == "\\\\" -> "\\"
                m.value == "\\\"" -> "\""
                else -> m.groupValues[1].toInt(16).let { code -> if (code < 0x20) m.value else code.toChar().toString() }
            }
        }
        return ENTITY.replace(json) { m ->
            when (val name = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val code = if (name[1] == 'x' || name[1] == 'X') name.substring(2).toInt(16) else name.substring(1).toInt()
                    if (code in 1..0x10FFFF && code !in 0xD800..0xDFFF) String(Character.toChars(code)) else m.value
                }
            }
        }
    }

    fun json(text: String): String {
        var out = text
        for (key in droppedObjects) out = dropObject(out, key)
        for (key in maskedFields) out = out.replace(Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"(?:[^\"\\\\]|\\\\.)*\""), "\"$key\":\"<masked>\"")
        return out
    }

    /** Cuts `"key":{...}` (brace matching, strings respected) together with one neighbouring comma. */
    fun dropObject(text: String, key: String): String {
        var out = text
        while (true) {
            val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\\{").find(out) ?: return out
            var depth = 0
            var i = m.range.last
            var inString = false
            var end = -1
            while (i < out.length) {
                val c = out[i]
                if (inString) {
                    if (c == '\\') i++ else if (c == '"') inString = false
                } else if (c == '"') {
                    inString = true
                } else if (c == '{') {
                    depth++
                } else if (c == '}') {
                    depth--
                    if (depth == 0) { end = i; break }
                }
                i++
            }
            if (end < 0) return out.substring(0, m.range.first) + "<dropped>"
            var from = m.range.first
            var to = end + 1
            if (to < out.length && out[to] == ',') to++ else if (from > 0 && out[from - 1] == ',') from--
            out = out.substring(0, from) + out.substring(to)
        }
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
        val clean = sanitizer.clean(Scrub.json(text.toString())).replace("\r\n", "\n")
        // Last line of defence: a text that still holds a registered value is not written at all.
        val content = if (sanitizer.leaks(clean)) "(not recorded: the sanitizer still found a registered value)\n" else clean
        File(dir, "$id.txt").writeText(content, StandardCharsets.UTF_8)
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
