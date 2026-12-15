package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.dav.CalendarListing
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.login.StatusApi
import de.lulurobb.nckalender.servercheck.Xml.all
import de.lulurobb.nckalender.servercheck.Xml.first
import de.lulurobb.nckalender.servercheck.Xml.kids
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import java.time.ZoneId

/**
 * Part a: read-only checks. They touch nothing on the server and read no event content into logs or recordings
 * (only counts and parse success). Pre-existing calendars are never recorded with event data.
 */
@Tag("live")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class ReadChecks {

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val reader = EventReader(TimeZoneResolver(WindowsZoneMapper.NONE))

    @Test
    @Order(1)
    fun `a1 status php`() = step("a1", "status.php") {
        Env.requireConfig()
        val s = Env.session1
        val answer = s.raw.call("GET", s.raw.basePath + "/status.php")
        Env.recorder.record("a1-status", "GET", "/status.php", null, answer)
        expect(answer.status == 200, "HTTP ${answer.status}")
        val version = Regex("\"versionstring\"\\s*:\\s*\"([^\"]*)\"").find(answer.body)?.groupValues?.get(1)
        expect(version != null, "keine Version in status.php")
        add("Version $version")
        add("Wartung: " + Regex("\"maintenance\"\\s*:\\s*(true|false)").find(answer.body)?.groupValues?.get(1))
    }

    @Test
    @Order(2)
    fun `a2 capabilities ocs`() = step("a2", "Capabilities (OCS)") {
        Env.requireConfig()
        val s = Env.session1.prepare()
        val path = s.raw.basePath + "/ocs/v1.php/cloud/capabilities?format=json"
        val answer = s.raw.call("GET", path, headers = mapOf("OCS-APIRequest" to "true", "Accept" to "application/json"))
        Env.recorder.record("a2-capabilities", "GET", "/ocs/v1.php/cloud/capabilities?format=json", null, answer)
        expect(answer.status == 200, "HTTP ${answer.status}")
        add("dav: " + ("\"dav\"" in answer.body))
        add("activity: " + ("\"activity\"" in answer.body))
        add("calendar-Federation/Teilen sichtbar: " + ("\"files_sharing\"" in answer.body))
    }

    @Test
    @Order(3)
    fun `a2b capabilities theming color`() = step("a2b", "Capabilities (OCS), Themenfarbe") {
        Env.requireConfig()
        val s = Env.session1
        // The app's own client and parser; read only. Only presence and validity are printed, never the value or other theming fields.
        val api = RemoteApiFactory("NC Kalender/0.1.0 (servercheck)")
            .serverThemingApi(s.config.server, RemoteCredentials(s.account.login, s.account.password))
        val result = runBlocking { api.theming() }
        expect(ThemeSummary.reachable(result), ThemeSummary.describe(result))
        add("ERGEBNIS Akzentfarbe a2b: " + ThemeSummary.describe(result))
    }

    @Test
    @Order(4)
    fun `a2c avatar`() = step("a2c", "Profilbild (Avatar), ETag und 304") {
        Env.requireConfig()
        val s = Env.session1.prepare()
        // The app's own client; read only. Only kind, type and the 304 outcome are printed, never bytes, ETag or user id.
        val api = RemoteApiFactory("NC Kalender/0.1.0 (servercheck)")
            .avatarApi(s.config.server, RemoteCredentials(s.account.login, s.account.password))
        val first = runBlocking { api.avatar(s.userId, null) }
        expect(AvatarSummary.reachable(first), AvatarSummary.kind(first))
        val etag = AvatarSummary.etagOf(first)
        val second = etag?.let { runBlocking { api.avatar(s.userId, it) } }
        add("ETag vorhanden: " + AvatarSummary.hasEtag(first))
        add("ERGEBNIS Avatar a2c: " + AvatarSummary.describe(first, second))
    }

    @Test
    @Order(5)
    fun `a3 principal und calendar home`() = step("a3", "current-user-principal und calendar-home-set") {
        Env.requireConfig()
        for (s in listOf(Env.session1, Env.session2)) {
            s.prepare()
            val answer = s.raw.call("PROPFIND", s.principalHref, PRINCIPAL_BODY, mapOf("Depth" to "0"))
            Env.recorder.record("a3-principal-${s.account.alias}", "PROPFIND", s.principalHref, PRINCIPAL_BODY, answer)
            expect(answer.status == 207, "${s.account.alias}: HTTP ${answer.status}")
            add("${s.account.alias}: Home gefunden, ${s.principal.userAddresses.size} Mailadresse(n), Standardkalender " +
                (if (s.principal.defaultCalendarHref != null) "ja" else "nein"))
            add("${s.account.alias}: Kennung weicht vom Login ab: " + (s.userId != s.account.login))
        }
    }

    @Test
    @Order(6)
    fun `a4 calendar list`() = step("a4", "Kalenderliste (PROPFIND, Parser der App)") {
        Env.requireConfig()
        val s = Env.session1.prepare()
        val answer = s.raw.call("PROPFIND", s.home, LIST_BODY, mapOf("Depth" to "1"))
        // Only kinds, privileges and counts are recorded: no calendar names, no owner names.
        Env.recorder.record("a4-calendar-list", "PROPFIND", s.home, LIST_BODY, answer, bodyFilter = { listSummary(it) })
        expect(answer.status == 207, "HTTP ${answer.status}")
        val kinds = kindsOf(answer.body)
        add("Roh-Eintraege: ${kinds.size}")
        add("Arten: " + kinds.groupingBy { it.kind }.eachCount().entries.joinToString { "${it.key}=${it.value}" })
        val listing: CalendarListing = runBlocking { s.dav.calendars(s.home) }.need("calendars")
        add("App-Parser: ${listing.calendars.size} Kalender, plausibel=${listing.isPlausible}")
        var n = 0
        for (c in listing.calendars) {
            n++
            val colour = c.colorRgb?.let { "#%06X".format(it and 0xFFFFFF) } ?: "-"
            val rights = (if (c.rights.canCreate) "C" else "-") + (if (c.rights.canModify) "M" else "-") + (if (c.rights.canDelete) "D" else "-")
            val own = c.isOwnedBy(s.principalHref)
            println("    #$n | $colour | $rights | ${if (own) "eigen" else "fremd/geteilt"} | ${c.components.joinToString("/")} | sync=${c.supportsSyncCollection}")
        }
        // Colour change (FR colour): own calendars without write rights (system calendars) and whether the server grants them write-properties.
        val rawPrivileges = Xml.parse(answer.body).all(Ns.DAV, "response").associate { r ->
            r.first(Ns.DAV, "href")?.textContent?.trim().orEmpty().trimEnd('/') to
                r.all(Ns.DAV, "privilege").map { it.kids().firstOrNull()?.localName.orEmpty() }.toSet()
        }
        val ownReadOnly = listing.calendars.filter { c -> c.isOwnedBy(s.principalHref) && !c.rights.canCreate && !c.rights.canModify }
        val withProps = ownReadOnly.count { c ->
            val p = rawPrivileges[c.href.trimEnd('/')].orEmpty()
            "write-properties" in p || "write" in p || "all" in p
        }
        add("ERGEBNIS Farbe a4: eigene Kalender ohne Schreibrechte: ${ownReadOnly.size}, davon mit write-properties: $withProps")
        // Everything the raw list shows as calendar-like but the app parser dropped is worth a look (inbox, trashbin, ...).
        add("vom Parser nicht als Kalender uebernommen (ohne Home): ${kinds.size - listing.calendars.size - 1}")
    }

    /** One line per response without names: kind, shared flag, privileges, components, read-only flag. */
    private fun listSummary(xml: String): String {
        val responses = Xml.parse(xml).all(Ns.DAV, "response")
        val lines = responses.mapIndexed { i, r ->
            val href = r.first(Ns.DAV, "href")?.textContent?.trim().orEmpty()
            val types = r.first(Ns.DAV, "resourcetype")?.kids()?.joinToString("+") { it.localName }.orEmpty()
            val special = listOf("inbox", "outbox", "trashbin", "contact_birthdays").firstOrNull { href.trimEnd('/').endsWith("/$it") }
            val privileges = r.all(Ns.DAV, "privilege").joinToString(",") { it.kids().firstOrNull()?.localName.orEmpty() }
            val components = r.all(Ns.CALDAV, "comp").joinToString(",") { it.getAttribute("name") }
            "#$i | kind=${special ?: types.ifEmpty { "collection" }} | shared=${"_shared_by_" in href} | privileges=[$privileges] | components=[$components] | " +
                "read-only=${r.first(Ns.OC, "read-only")?.textContent} | sync-token=${r.first(Ns.SABRE, "sync-token") != null}"
        }
        return lines.joinToString("\n") + "\ncount=${responses.size}"
    }

    @Test
    @Order(7)
    fun `a5 sync collection initial`() = step("a5", "sync-collection Erstabgleich je Kalender (nur Anzahl)") {
        Env.requireConfig()
        val s = Env.session1.prepare()
        val listing = runBlocking { s.dav.calendars(s.home) }.need("calendars")
        val syncable = listing.calendars.filter { it.supportsSyncCollection }
        expect(syncable.isNotEmpty(), "Kein Kalender in der Liste hat ein sync-token (${listing.calendars.size} Kalender gelesen): sync-collection wird nicht angeboten oder die Liste ist leer")
        var index = 0
        for (c in listing.calendars) {
            index++
            if (!c.supportsSyncCollection) {
                add("#$index ohne sync-token (z.B. Abo)")
                continue
            }
            val delta = runBlocking { s.dav.syncCollection(c.href, null) }.need("sync-collection #$index")
            add("#$index: ${delta.changed.size} Objekte, Token ${if (delta.newToken.isNotEmpty()) "ja" else "leer"}")
        }
        val first = syncable.first()
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:sync-collection xmlns:d=\"DAV:\"><d:sync-token/><d:sync-level>1</d:sync-level><d:prop><d:getetag/></d:prop></d:sync-collection>"
        val raw = s.raw.call("REPORT", first.href, body, mapOf("Depth" to "1"))
        // Calendar path and object names of a foreign calendar are replaced: only the structure and status codes matter.
        Env.recorder.record("a5-sync-collection-initial", "REPORT", "/<calendar>/", body, raw, bodyFilter = {
            it.replace(first.href, "/<calendar>/").replace(Regex("/[^/<\"]*\\.ics"), "/object.ics")
        })
    }

    @Test
    @Order(8)
    fun `a6 multiget parses with EventReader`() = step("a6", "calendar-multiget und EventReader (nur Anzahl)") {
        Env.requireConfig()
        val s = Env.session1.prepare()
        val listing = runBlocking { s.dav.calendars(s.home) }.need("calendars")
        var total = 0
        var parsed = 0
        var noEvent = 0
        val errors = LinkedHashMap<String, Int>()
        for (c in listing.calendars.filter { it.supportsSyncCollection }) {
            val delta = runBlocking { s.dav.syncCollection(c.href, null) }.need("sync-collection")
            val hrefs = delta.changed.take(5).map { it.href }
            if (hrefs.isEmpty()) continue
            val entries = runBlocking { s.dav.multiget(c.href, hrefs) }.need("multiget")
            for (e in entries) {
                total++
                when (e) {
                    is MultigetEntry.Found -> try {
                        val document = IcsParser.parse(e.value.ics)
                        if (reader.parse(document, zone) != null) parsed++ else noEvent++
                    } catch (t: Throwable) {
                        errors.merge(t.javaClass.simpleName, 1, Int::plus)
                    }
                    is MultigetEntry.Failed -> errors.merge("Failed(${e.failure})", 1, Int::plus)
                    else -> errors.merge(e.javaClass.simpleName, 1, Int::plus)
                }
            }
        }
        add("Objekte: $total, als Termin gelesen: $parsed, kein VEVENT: $noEvent")
        add("Fehler: " + (if (errors.isEmpty()) "keine" else errors.entries.joinToString { "${it.key}=${it.value}" }))
        expect(errors.isEmpty(), "Lesefehler: " + errors.entries.joinToString { "${it.key}=${it.value}" })
    }

    private class Kind(val href: String, val kind: String)

    /** Kind of every response of the home listing: the resource type names plus special names of the path. */
    private fun kindsOf(body: String): List<Kind> {
        val doc = Xml.parse(body)
        return doc.all(Ns.DAV, "response").map { r ->
            val href = r.first(Ns.DAV, "href")?.textContent?.trim().orEmpty()
            val types = r.first(Ns.DAV, "resourcetype")?.kids()?.joinToString("+") { it.localName }.orEmpty()
            val shared = if ("_shared_by_" in href) "+geteilt" else ""
            val special = listOf("inbox", "outbox", "trashbin", "contact_birthdays").firstOrNull { href.trimEnd('/').endsWith("/$it") }
            Kind(href, special ?: ((types.ifEmpty { "collection" }) + shared))
        }
    }

    private companion object {
        const val PRINCIPAL_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><c:calendar-home-set/><d:displayname/><c:schedule-default-calendar-URL/><c:calendar-user-address-set/></d:prop></d:propfind>"

        const val LIST_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\" xmlns:cs=\"http://calendarserver.org/ns/\" xmlns:oc=\"http://owncloud.org/ns\" xmlns:nc=\"http://nextcloud.com/ns\" xmlns:ic=\"http://apple.com/ns/ical/\" xmlns:sb=\"http://sabredav.org/ns\"><d:prop>" +
            "<d:resourcetype/><d:displayname/><cs:getctag/><sb:sync-token/><c:supported-calendar-component-set/><ic:calendar-color/><ic:calendar-order/><d:current-user-privilege-set/><oc:owner-principal/><nc:owner-displayname/><oc:read-only/><nc:deleted-at/></d:prop></d:propfind>"
    }
}
