package de.lulurobb.nckalender.remote.dav

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.xml.DavNs
import de.lulurobb.nckalender.remote.xml.DavResponse
import de.lulurobb.nckalender.remote.xml.MultistatusReader
import de.lulurobb.nckalender.remote.xml.TooLargeException
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParserException

/**
 * OkHttp implementation of [ContactSearch] (TN-01). Built by `RemoteApiFactory.contactSearch` with a client that carries Basic
 * authentication for the account's server; redirects are not followed. Answers are read with the limits of [MultistatusReader]; nothing of
 * an answer ends up in a failure (SE-02).
 */
internal class ContactSearchClient(
    private val client: OkHttpClient,
    base: HttpUrl,
    private val xml: XmlParserFactory,
) : ContactSearch {

    private val origin: HttpUrl = base.newBuilder().encodedPath("/").query(null).fragment(null).build()

    override suspend fun addressBooks(principalHref: String): DavResult<List<String>> {
        val principal = HrefNormalizer.normalizeOrNull(principalHref) ?: return invalidHref()
        val home = when (val found = multistatus(urlOf(principal), "PROPFIND", 0, Bodies.ADDRESSBOOK_HOME) { responses ->
            DavResult.Ok(responses.firstNotNullOfOrNull { it.property(CARDDAV, "addressbook-home-set")?.hrefText })
        }) {
            is DavResult.Failed -> return found
            is DavResult.Ok -> found.value ?: return DavResult.Ok(emptyList())
        }
        val homeHref = HrefNormalizer.normalizeOrNull(home)?.let(HrefNormalizer::asCollection) ?: return invalidHref()
        return multistatus(urlOf(homeHref), "PROPFIND", 1, Bodies.ADDRESSBOOKS) { responses ->
            val books = responses.filter { response ->
                response.propstats.any { it.ok } && response.property(DavNs.DAV, "resourcetype")?.has(CARDDAV, "addressbook") == true
            }.mapNotNull { HrefNormalizer.normalizeOrNull(it.href)?.let(HrefNormalizer::asCollection) }
            DavResult.Ok(books.distinct())
        }
    }

    override suspend fun searchContacts(addressBookHref: String, query: String, limit: Int): DavResult<List<DirectoryEntry>> {
        if (query.isBlank()) return DavResult.Ok(emptyList())
        val book = HrefNormalizer.normalizeOrNull(addressBookHref) ?: return invalidHref()
        return multistatus(urlOf(book), "REPORT", 1, Bodies.contacts(query.trim(), limit)) { responses ->
            val entries = responses.asSequence()
                .filter { it.propstats.any { p -> p.ok } }
                .mapNotNull { it.property(CARDDAV, "address-data")?.text }
                .flatMap { VCardFields.entries(it).asSequence() }
                .distinctBy { it.address.lowercase() }
                .toList()
            DavResult.Ok(entries)
        }
    }

    // ---- helpers ----

    private fun urlOf(href: String): HttpUrl = origin.newBuilder().encodedPath(href).build()

    private fun invalidHref(): DavResult.Failed = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.INVALID_HREF))

    private suspend fun <T> multistatus(url: HttpUrl, method: String, depth: Int, body: String, onOk: (List<DavResponse>) -> DavResult<T>): DavResult<T> {
        val request = Request.Builder().url(url).method(method, body.toRequestBody(XML)).header("Depth", depth.toString())
            .header("Accept", "application/xml").build()
        return client.perform(request) { response ->
            if (response.code != 207) {
                DavResult.Failed(if (response.isSuccessful) RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) else failureOf(response))
            } else {
                val all = ArrayList<DavResponse>()
                try {
                    MultistatusReader.read(xml.newParser(), LimitedInputStream(response.body.byteStream(), MAX_XML_BYTES)) { all += it }
                    onOk(all)
                } catch (_: AnswerTooLargeException) {
                    DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE))
                } catch (_: TooLargeException) {
                    DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE))
                } catch (_: XmlPullParserException) {
                    DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
                } catch (_: RuntimeException) {
                    DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
                }
            }
        }
    }

    /** Request bodies. */
    internal object Bodies {
        private const val DECL = """<?xml version="1.0" encoding="utf-8"?>"""
        private val ns = """xmlns:d="${DavNs.DAV}" xmlns:card="$CARDDAV""""

        val ADDRESSBOOK_HOME: String = """$DECL
<d:propfind $ns><d:prop><card:addressbook-home-set/></d:prop></d:propfind>"""

        val ADDRESSBOOKS: String = """$DECL
<d:propfind $ns><d:prop><d:resourcetype/><d:displayname/></d:prop></d:propfind>"""

        fun contacts(query: String, limit: Int): String {
            val match = escape(query)
            fun filter(name: String) =
                """<card:prop-filter name="$name"><card:text-match collation="i;unicode-casemap" match-type="contains">$match</card:text-match></card:prop-filter>"""
            return """$DECL
<card:addressbook-query $ns>
<d:prop><d:getetag/><card:address-data><card:prop name="FN"/><card:prop name="EMAIL"/></card:address-data></d:prop>
<card:filter test="anyof">${filter("FN")}${filter("EMAIL")}</card:filter>
<card:limit><card:nresults>$limit</card:nresults></card:limit>
</card:addressbook-query>"""
        }

        private fun escape(text: String): String =
            text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }

    private companion object {
        const val CARDDAV = "urn:ietf:params:xml:ns:carddav"
        val XML = "application/xml; charset=utf-8".toMediaType()
        const val MAX_XML_BYTES = 4L * 1024 * 1024
    }
}

/** The few vCard fields the attendee search reads (`FN`, `EMAIL`), from the text of `card:address-data`. */
internal object VCardFields {

    /** One entry per `EMAIL` of the card, named by its `FN` (null if missing). Lines are unfolded; values unescaped. */
    fun entries(card: String): List<DirectoryEntry> {
        val lines = unfold(card)
        var name: String? = null
        val mails = ArrayList<String>()
        for (line in lines) {
            val colon = valueStart(line)
            if (colon <= 0) continue
            val head = line.substring(0, colon)
            val property = head.substringBefore(';').substringAfterLast('.').uppercase()
            val value = unescape(line.substring(colon + 1)).trim()
            when (property) {
                "FN" -> if (name == null) name = value.takeIf { it.isNotEmpty() }
                "EMAIL" -> value.removePrefix("mailto:").removePrefix("MAILTO:").trim().takeIf { it.contains('@') }?.let { mails += it }
            }
        }
        return mails.distinctBy { it.lowercase() }.map { DirectoryEntry(it, name) }
    }

    private fun unfold(text: String): List<String> {
        val result = ArrayList<String>()
        for (raw in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && result.isNotEmpty()) {
                result[result.size - 1] = result.last() + raw.substring(1)
            } else {
                result += raw
            }
        }
        return result
    }

    /** The index of the colon that ends the name and the parameters: the first one outside a quoted parameter value; -1 if none. */
    private fun valueStart(line: String): Int {
        var quoted = false
        for ((index, char) in line.withIndex()) {
            when {
                char == '"' -> quoted = !quoted
                char == ':' && !quoted -> return index
            }
        }
        return -1
    }

    /** One pass over the value, so an escaped backslash is never read as the start of `\n` (RFC 6350 3.4). */
    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char == '\\' && index + 1 < value.length) {
                when (val next = value[index + 1]) {
                    'n', 'N' -> out.append('\n')
                    else -> out.append(next)
                }
                index += 2
            } else {
                out.append(char)
                index++
            }
        }
        return out.toString()
    }
}
