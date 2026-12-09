package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.ical.event.EditResult
import de.lulurobb.nckalender.ical.event.EventEditor
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.NewEventBuilder
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsEquivalence
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.remote.dav.DeleteOutcome
import de.lulurobb.nckalender.remote.dav.FetchedObject
import de.lulurobb.nckalender.remote.dav.MkcalendarOutcome
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.dav.PrincipalType
import de.lulurobb.nckalender.remote.dav.ShareSet
import de.lulurobb.nckalender.remote.dav.Precondition
import de.lulurobb.nckalender.remote.dav.PutOutcome
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.servercheck.Xml.all
import de.lulurobb.nckalender.servercheck.Xml.first
import de.lulurobb.nckalender.servercheck.Xml.kids
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Part b: write checks, only with allowWrite=true. Everything happens inside one calendar the suite creates itself
 * (nck-check-<timestamp>); it is deleted at the end and, as a safety net, after the last test even when checks failed.
 * Requests the app does not have yet are small helpers in this file (candidate for :remote).
 */
@Tag("live")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class WriteChecks {

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val resolver = TimeZoneResolver(WindowsZoneMapper.NONE)
    private val reader = EventReader(resolver)
    private val editor = EventEditor(resolver)
    private val builder = NewEventBuilder()
    private val now: Instant = Instant.now()

    private val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
    private val slug = "nck-check-$stamp"
    private var calName = slug
    private lateinit var calHref: String
    private var calCreated = false
    private var calDeleted = false
    private var calMaybeCreated = false
    private var purged = false
    private var purgeNote = "Papierkorb: nicht geprueft"
    private val warnings = LinkedHashSet<String>()

    private var subHref: String? = null
    private var token0: String = ""
    private var token1: String = ""

    private var eventHref = ""
    private var eventEtag = ""
    private var eventIcs = ""

    private var recurringHref = ""
    private var schedulingUid: String? = null
    private var storedSeries = ""

    private var shareStage = "ro"
    private var lastInviteAnswer: Resp? = null
    private var lastInviteBody: String = ""

    private fun s1() = Env.session1.prepare()
    private fun s2() = Env.session2.prepare()

    private fun begin() {
        Env.requireWrite()
        s2()
        s1()
    }

    private fun needCalendar() {
        if (!calCreated || calDeleted) skip("Testkalender fehlt (Schritt b1 nicht erfolgreich)")
    }

    private fun record(id: String, method: String, path: String, body: String?, answer: Resp, bodyFilter: ((String) -> String)? = null) =
        Env.recorder.record(id, method, path, body, answer, bodyFilter = bodyFilter)

    // ---------------------------------------------------------------- b1 to b8: calendar, events, sync

    @Test
    @Order(1)
    fun `b1 mkcalendar`() = step("b1", "MKCALENDAR") {
        begin()
        val body = mkcalendarBody()
        calHref = s1().calendarPath(slug)
        calMaybeCreated = true
        val a = s1().raw.call("MKCALENDAR", calHref, body)
        record("b1-mkcalendar", "MKCALENDAR", calHref, body, a)
        expect(a.status == 201, "HTTP ${a.status}")
        calCreated = true
        add("Kalender $slug angelegt")
    }

    @Test
    @Order(2)
    fun `b2 proppatch name and colour`() = step("b2", "PROPPATCH Name und Farbe") {
        begin(); needCalendar()
        val newName = "$slug (umbenannt)"
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propertyupdate xmlns:d=\"DAV:\" xmlns:ic=\"http://apple.com/ns/ical/\"><d:set><d:prop>" +
            "<d:displayname>$newName</d:displayname><ic:calendar-color>#FF8800</ic:calendar-color></d:prop></d:set></d:propertyupdate>"
        val a = s1().raw.call("PROPPATCH", calHref, body)
        record("b2-proppatch", "PROPPATCH", calHref, body, a)
        expect(a.status == 207, "HTTP ${a.status}")
        val bad = Xml.parse(a.body).all(Ns.DAV, "status").filter { !it.textContent.contains("200") }
        expect(bad.isEmpty(), "PROPPATCH nicht ueberall 200")
        calName = newName
        val cal = ownCalendar()
        expect(cal.displayName == newName, "Name nach PROPPATCH nicht wie gesetzt")
        expect(cal.colorRgb?.and(0xFFFFFF) == 0xFF8800, "Farbe nach PROPPATCH nicht wie gesetzt")
        add("Name und Farbe gesetzt und mit dem App-Parser zurueckgelesen")
        val delta = runBlocking { s1().dav.syncCollection(calHref, null) }.need("sync-collection")
        token0 = delta.newToken
        add("Ausgangs-Sync-Token (leerer Kalender, ${delta.changed.size} Objekte)")
    }

    private fun ownCalendar(): RemoteCalendar {
        val listing = runBlocking { s1().dav.calendars(s1().home) }.need("calendars")
        return listing.calendars.firstOrNull { it.href.trimEnd('/') == calHref.trimEnd('/') }
            ?: throw ServerCheckError("Testkalender nicht in der Kalenderliste")
    }

    /**
     * The ETag of a fetched object: the GET header if the app's client found it usable (since the Accept-Encoding: identity fix
     * it normally is), else the ETag list of the calendar like the app's reload path does. Never null.
     */
    private fun etagOf(href: String, fetched: FetchedObject): String =
        fetched.etag
            ?: runBlocking { s1().dav.objectEtags(calHref) }.need("objectEtags").firstOrNull { it.href.trimEnd('/') == href.trimEnd('/') }?.etag
            ?: throw ServerCheckError("kein ETag fuer das Objekt (weder GET-Header noch ETag-Liste)")

    private fun singleFields(title: String, start: Instant) = EventFields(
        title, EventTime.Timed(start, start.plus(1, ChronoUnit.HOURS), zone.id), CalendarId(1), "Pruefung $stamp", null,
        emptyList(), RecurrenceChoice.Unchanged,
    )

    private fun tomorrowTen(): Instant = ZonedDateTime.now(zone).plusDays(1).withHour(10).withMinute(0).withSecond(0).withNano(0).toInstant()

    @Test
    @Order(3)
    fun `b3 put new event`() = step("b3", "PUT neuer Termin (If-None-Match *)") {
        begin(); needCalendar()
        val event = builder.build(singleFields("$slug Termin", tomorrowTen()), now, zone)
        eventHref = calHref + event.fileName
        eventIcs = event.text
        val a = s1().raw.call("PUT", eventHref, eventIcs, mapOf("If-None-Match" to "*"), Raw.ICS)
        record("b3-put-create", "PUT", eventHref, eventIcs, a)
        expect(a.status in 200..299, "HTTP ${a.status}")
        add("HTTP ${a.status}, ETag-Header " + (if (a.header("etag") != null) "ja" else "nein (App holt ihn per GET)"))
        // A second create on the same address must be refused.
        val again = runBlocking { s1().dav.put(eventHref, eventIcs, Precondition.CreateOnly, false) }.need("zweites PUT")
        expect(again == PutOutcome.PreconditionFailed || again is PutOutcome.UidConflict, "zweites Anlegen nicht abgelehnt: $again")
        add("zweites Anlegen abgelehnt: ${again.javaClass.simpleName}")
    }

    @Test
    @Order(4)
    fun `b4 get and etag`() = step("b4", "GET und ETag") {
        begin(); needCalendar()
        val a = s1().raw.call("GET", eventHref)
        record("b4-get", "GET", eventHref, null, a)
        expect(a.status == 200, "HTTP ${a.status}")
        val got = runBlocking { s1().dav.get(eventHref) }.need("get") ?: throw ServerCheckError("Termin nicht gefunden")
        eventEtag = etagOf(eventHref, got)
        add("ETag-Header des GET brauchbar: ${got.etag != null}" + (if (got.etag == null) " (ETag aus der Liste gelesen)" else ""))
        add("ETag strong=" + !eventEtag.startsWith("W/"))
        add("Inhalt unveraendert gespeichert: " + IcsEquivalence.sameContent(eventIcs.toByteArray(), got.ics))
    }

    @Test
    @Order(5)
    fun `b5 put update with if-match`() = step("b5", "PUT Aenderung mit If-Match") {
        begin(); needCalendar()
        val stored = String(runBlocking { s1().dav.get(eventHref) }.need("get")!!.ics, StandardCharsets.UTF_8)
        val parsed = reader.parse(IcsParser.parse(stored), zone) ?: throw ServerCheckError("Termin nicht lesbar")
        val spec = reader.occurrence(parsed, "", zone) ?: throw ServerCheckError("Termin ohne Vorkommen")
        val c = reader.content(parsed, spec.source, spec.time, zone, emptyList())
        val fields = EventFields("$slug Termin geaendert", c.time, CalendarId(1), c.description, c.location, c.reminders, RecurrenceChoice.Unchanged)
        val changed = editor.apply(stored, "", fields, SeriesScope.ALL, now, zone, emptyList()) as? EditResult.Changed
            ?: throw ServerCheckError("EventEditor lieferte keine Aenderung")
        val outcome = runBlocking { s1().dav.put(eventHref, changed.text, Precondition.IfMatch(eventEtag), false) }.need("put")
        val stored1 = outcome as? PutOutcome.Stored ?: throw ServerCheckError("PUT nicht gespeichert: $outcome")
        val after = runBlocking { s1().dav.get(eventHref) }.need("get")!!
        val afterEtag = etagOf(eventHref, after)
        expect(afterEtag != eventEtag, "ETag hat sich nicht geaendert")
        add("ETag neu: ${afterEtag != eventEtag}, ETag im PUT-Antwortkopf: ${stored1.etag != null}")
        eventEtag = afterEtag
        eventIcs = String(after.ics, StandardCharsets.UTF_8)
    }

    @Test
    @Order(6)
    fun `b6 conflict with wrong if-match`() = step("b6", "Konflikt: falscher If-Match gibt 412") {
        begin(); needCalendar()
        val a = s1().raw.call("PUT", eventHref, eventIcs, mapOf("If-Match" to "\"nck-wrong-etag\""), Raw.ICS)
        record("b6-put-wrong-if-match", "PUT", eventHref, eventIcs, a)
        expect(a.status == 412, "erwartet 412, erhalten ${a.status}")
        val outcome = runBlocking { s1().dav.put(eventHref, eventIcs, Precondition.IfMatch("\"nck-wrong-etag\""), false) }.need("put")
        expect(outcome == PutOutcome.PreconditionFailed, "App-Client meldet $outcome statt PreconditionFailed")
        add("412 beim Rohaufruf und PreconditionFailed im App-Client")
    }

    @Test
    @Order(7)
    fun `b7 sync collection delta`() = step("b7", "sync-collection Delta nach Anlegen/Aendern") {
        begin(); needCalendar()
        expect(token0.isNotEmpty(), "kein Ausgangs-Token (b2)")
        val delta = runBlocking { s1().dav.syncCollection(calHref, token0) }.need("sync-collection")
        expect(delta.changed.any { it.href == eventHref }, "Termin nicht im Delta")
        expect(delta.deleted.isEmpty(), "unerwartete Loeschungen im Delta")
        token1 = delta.newToken
        val a = s1().raw.call("REPORT", calHref, syncBody(token0), mapOf("Depth" to "1"))
        record("b7-sync-delta", "REPORT", calHref, syncBody(token0), a)
        add("Delta: ${delta.changed.size} geaendert, ${delta.deleted.size} geloescht")
    }

    @Test
    @Order(8)
    fun `b8 delete event and delta shows it`() = step("b8", "DELETE Termin und Loeschung im Delta") {
        begin(); needCalendar()
        val outcome = runBlocking { s1().dav.delete(eventHref, eventEtag) }.need("delete")
        expect(outcome == DeleteOutcome.Deleted, "DELETE: $outcome")
        val delta = runBlocking { s1().dav.syncCollection(calHref, token1) }.need("sync-collection")
        expect(delta.deleted.any { it == eventHref }, "Loeschung nicht im Delta")
        val a = s1().raw.call("REPORT", calHref, syncBody(token1), mapOf("Depth" to "1"))
        record("b8-sync-delta-delete", "REPORT", calHref, syncBody(token1), a)
        val gone = runBlocking { s1().dav.get(eventHref) }.need("get")
        expect(gone == null, "Termin nach DELETE noch lesbar")
        token1 = delta.newToken
        add("Termin geloescht, Loeschung im Delta, GET liefert 404")
    }

    private fun syncBody(token: String) =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:sync-collection xmlns:d=\"DAV:\"><d:sync-token>$token</d:sync-token><d:sync-level>1</d:sync-level><d:prop><d:getetag/></d:prop></d:sync-collection>"

    // ---------------------------------------------------------------- b9, b10: series, alarms

    @Test
    @Order(9)
    fun `b9 recurring event with override round trip`() = step("b9", "Serie mit Ausnahme: EventEditor-Rundlauf verlustfrei") {
        begin(); needCalendar()
        val start = tomorrowTen()
        val weekday = start.atZone(zone).dayOfWeek
        val fields = singleFields("$slug Serie", start).copy(
            reminders = listOf(ReminderSpec.BeforeStart(15), ReminderSpec.BeforeStart(1440)),
            recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, 1, setOf(weekday), end = RecurrenceEnd.Count(4))),
        )
        val event = builder.build(fields, now, zone)
        recurringHref = calHref + event.fileName
        val created = runBlocking { s1().dav.put(recurringHref, event.text, Precondition.CreateOnly, false) }.need("put")
        expect(created is PutOutcome.Stored, "PUT Serie: $created")
        val first = runBlocking { s1().dav.get(recurringHref) }.need("get") ?: throw ServerCheckError("Serie nicht gefunden")
        val firstText = String(first.ics, StandardCharsets.UTF_8)
        val sameCreate = IcsEquivalence.sameContent(event.text, firstText)
        add("Anlegen verlustfrei: $sameCreate")
        if (!sameCreate) add("Abweichung Anlegen: " + lineDifference(event.text, firstText))

        val parsed = reader.parse(IcsParser.parse(firstText), zone) ?: throw ServerCheckError("Serie nicht lesbar")
        val window = TimeWindow(now.minus(1, ChronoUnit.DAYS), now.plus(60, ChronoUnit.DAYS))
        val occurrences = reader.occurrences(parsed, window, zone).occurrences
        expect(occurrences.size == 4, "erwartet 4 Termine, gefunden ${occurrences.size}")
        val spec = occurrences[1]
        val content = reader.content(parsed, spec.source, spec.time, zone, emptyList())
        val edit = EventFields("$slug Serie Ausnahme", content.time, CalendarId(1), content.description, content.location, content.reminders, RecurrenceChoice.Unchanged)
        val result = editor.apply(firstText, spec.recurrenceKey, edit, SeriesScope.THIS, now, zone, emptyList())
        val changed = result as? EditResult.Changed ?: throw ServerCheckError("EventEditor: $result")
        val put = runBlocking { s1().dav.put(recurringHref, changed.text, Precondition.IfMatch(etagOf(recurringHref, first)), false) }.need("put Ausnahme")
        expect(put is PutOutcome.Stored, "PUT Ausnahme: $put")
        val a = s1().raw.call("GET", recurringHref)
        record("b9-series-with-override", "GET", recurringHref, null, a)
        storedSeries = a.body
        val lossless = IcsEquivalence.sameContent(changed.text, a.body)
        expect(lossless, "Server hat die Serie mit Ausnahme veraendert: " + lineDifference(changed.text, a.body))
        val again = reader.parse(IcsParser.parse(a.body), zone) ?: throw ServerCheckError("Serie nach Rundlauf nicht lesbar")
        val list = reader.occurrences(again, window, zone).occurrences
        expect(list.size == 4 && list.count { it.isOverride } == 1, "nach dem Rundlauf ${list.size} Termine, ${list.count { it.isOverride }} Ausnahme(n)")
        add("4 Termine, 1 Ausnahme, Inhalt nach Rundlauf gleich")
    }

    @Test
    @Order(10)
    fun `b10 valarm round trip`() = step("b10", "VALARM-Rundlauf") {
        begin(); needCalendar()
        expect(storedSeries.isNotEmpty(), "keine Serie aus b9")
        val parsed = reader.parse(IcsParser.parse(storedSeries), zone) ?: throw ServerCheckError("Serie nicht lesbar")
        val window = TimeWindow(now.minus(1, ChronoUnit.DAYS), now.plus(60, ChronoUnit.DAYS))
        val spec = reader.occurrences(parsed, window, zone).occurrences.first { !it.isOverride }
        val reminders = reader.content(parsed, spec.source, spec.time, zone, emptyList()).reminders
        val minutes = reminders.filterIsInstance<ReminderSpec.BeforeStart>().map { it.minutes }.sorted()
        expect(minutes == listOf(15, 1440), "Erinnerungen nach dem Server: ${reminders.size} Stueck, Minuten $minutes")
        add("2 Erinnerungen (15 min, 1 Tag) unveraendert zurueckgelesen")
    }

    // ---------------------------------------------------------------- b11 to b13: sharing

    private fun encoded(id: String) = URLEncoder.encode(id, StandardCharsets.UTF_8).replace("+", "%20")

    private fun user2Principal() = "principal:principals/users/${encoded(s2().userId)}"

    /**
     * Sets (true read-write, false read-only) or removes (null) the share of user2 with the app's own request
     * (`DavClient.updateShares`, FR-01, FR-02).
     */
    private fun shareUser2(readWrite: Boolean?) {
        val set = if (readWrite == null) emptyList() else listOf(ShareSet(user2Principal(), readWrite))
        val remove = if (readWrite == null) listOf(user2Principal()) else emptyList()
        runBlocking { s1().dav.updateShares(calHref, set, remove) }.need("Freigabe (POST oc:share)")
    }

    /**
     * Reads oc:invite with the app's parser (`DavClient.shares`): pairs of principal and access (read or read-write). The same
     * PROPFIND is also sent raw once, for the record.
     */
    private fun invites(): List<Pair<String, String>> {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\" xmlns:oc=\"http://owncloud.org/ns\"><d:prop><oc:invite/></d:prop></d:propfind>"
        val a = s1().raw.call("PROPFIND", calHref, body, mapOf("Depth" to "0"))
        expect(a.status == 207, "oc:invite HTTP ${a.status}")
        lastInviteAnswer = a
        lastInviteBody = body
        return runBlocking { s1().dav.shares(calHref) }.need("oc:invite (App-Parser)")
            .map { it.principal to if (it.readWrite) "read-write" else "read" }
    }

    private fun isUser2(href: String) = href.endsWith("/" + s2().userId) || href.endsWith("/" + encoded(s2().userId))

    /** The shared calendar as user2 sees it (null if not in the list). Records only the part about the suite's calendar. */
    private fun sharedCopy(): RemoteCalendar? {
        val listing = runBlocking { s2().dav.calendars(s2().home) }.need("calendars (user2)")
        val raw = s2().raw.call("PROPFIND", s2().home, ReadChecksBodies.LIST, mapOf("Depth" to "1"))
        record("b11-user2-calendar-list-$shareStage", "PROPFIND", s2().home, null, raw, bodyFilter = { onlyOwn(it) })
        // The copy lives under "<slug>_shared_by_<owner>" with the display name "<name> (<owner display name>)": match the href.
        return listing.calendars.firstOrNull { it.href.contains("${slug}_shared_by_") }
    }

    /** The listing of user2 holds other calendars of that account: keep only the response about the suite's calendar. */
    private fun onlyOwn(xml: String): String =
        Xml.parse(xml).all(Ns.DAV, "response").filter { it.textContent.contains(slug) }.joinToString("\n") { r ->
            r.first(Ns.DAV, "href")?.textContent.orEmpty() + " | privileges=" +
                r.all(Ns.DAV, "privilege").joinToString(",") { it.kids().firstOrNull()?.localName.orEmpty() } +
                " | read-only=" + r.first(Ns.OC, "read-only")?.textContent
        }

    /**
     * One probe about the calendar colour of a sharee or a subscription (user decision: the colour is always the server colour).
     * A failed probe is a result, not a failed check: it only decides whether the app may offer the colour change there.
     */
    private fun Facts.colourProbe(label: String, block: () -> String) {
        val outcome = try {
            "JA, " + block()
        } catch (e: ServerCheckError) {
            "NEIN, " + e.message
        } catch (e: RuntimeException) {
            "NEIN, ${e.javaClass.simpleName}"
        }
        add("ERGEBNIS Farbe $label: $outcome")
    }

    private fun hex(rgb: Int?) = rgb?.let { "#%06X".format(it and 0xFFFFFF) } ?: "-"

    /** The sharee sets a colour on its copy (app request), reads it back with the app parser, and the owner's colour must stay. */
    private fun Facts.shareeColour(stage: String, copy: RemoteCalendar, rgb: Int) {
        colourProbe("$stage sharee setzt Farbe") {
            runBlocking { s2().dav.updateCalendar(copy.href, null, rgb) }.need("PROPPATCH Farbe (user2)")
            "PROPPATCH ok"
        }
        colourProbe("$stage sharee liest Farbe zurueck") {
            val back = sharedCopy()?.colorRgb?.and(0xFFFFFF)
            expect(back == rgb, "gelesen ${hex(back)} statt ${hex(rgb)}")
            "Rueckgabe ${hex(back)}"
        }
        colourProbe("$stage Besitzerfarbe unveraendert") {
            val owner = ownCalendar().colorRgb?.and(0xFFFFFF)
            expect(owner == 0xFF8800, "Besitzer ${hex(owner)} statt #FF8800")
            "Besitzer ${hex(owner)}"
        }
    }

    @Test
    @Order(11)
    fun `b11 share read only`() = step("b11", "Teilen an user2 nur lesen (POST, oc:invite, Sicht von user2)") {
        begin(); needCalendar()
        shareStage = "ro"
        // FR-01: the app's principal search must find user2 (by user id, display name or e-mail).
        val term = s2().principal.displayName?.takeIf { it.length >= 2 } ?: s2().userId
        val hits = runBlocking { s1().dav.searchPrincipals(term) }.need("principal-property-search")
        expect(hits.any { isUser2(it.principal) }, "principal-property-search findet user2 nicht (${hits.size} Treffer)")
        add("Suche findet user2, Treffer ${hits.size}, davon Gruppen ${hits.count { it.type == PrincipalType.GROUP }}")
        shareUser2(false)
        val list = invites()
        record("b11-invite-read-only", "PROPFIND", calHref, lastInviteBody, lastInviteAnswer!!)
        val mine = list.firstOrNull { isUser2(it.first) } ?: throw ServerCheckError("user2 fehlt in oc:invite (stilles 200 bei unbekanntem Nutzer?)")
        expect(mine.second == "read", "oc:invite zeigt ${mine.second} statt read")
        val copy = sharedCopy() ?: throw ServerCheckError("Kalender fehlt in der Liste von user2")
        expect(!copy.rights.canCreate && !copy.rights.canModify && !copy.rights.canDelete, "user2 hat bei nur lesen Rechte: ${copy.rights}")
        add("oc:invite read, user2 sieht den Kalender ohne Schreibrechte")
        shareeColour("ro", copy, 0x33AA77)
    }

    @Test
    @Order(12)
    fun `b12 share read write`() = step("b12", "Teilen an user2 lesen und schreiben, user2 schreibt") {
        begin(); needCalendar()
        shareStage = "rw"
        shareUser2(true)
        val list = invites()
        record("b12-invite-read-write", "PROPFIND", calHref, lastInviteBody, lastInviteAnswer!!)
        val mine = list.firstOrNull { isUser2(it.first) } ?: throw ServerCheckError("user2 fehlt in oc:invite")
        expect(mine.second == "read-write", "oc:invite zeigt ${mine.second} statt read-write")
        val copy = sharedCopy() ?: throw ServerCheckError("Kalender fehlt in der Liste von user2")
        expect(copy.rights.canCreate && copy.rights.canModify, "user2 ohne Schreibrechte: ${copy.rights}")
        // Practical proof: user2 writes an event into the shared calendar, user1 sees it.
        val event = builder.build(singleFields("$slug von User Two", tomorrowTen().plus(2, ChronoUnit.HOURS)), now, zone)
        val out = runBlocking { s2().dav.put(copy.href + event.fileName, event.text, Precondition.CreateOnly, false) }.need("PUT durch user2")
        expect(out is PutOutcome.Stored, "PUT durch user2: $out")
        val seen = runBlocking { s1().dav.get(calHref + event.fileName) }.need("get durch user1")
        expect(seen != null, "user1 sieht den Termin von user2 nicht")
        add("oc:invite read-write, user2 hat geschrieben, user1 sieht es")
        shareeColour("rw", copy, 0x7733AA)
    }

    /**
     * Colour on the copy of a GROUP share (read only, the most restrictive case): the group is found with the app's principal
     * search, user2 (a member) sets a colour on its copy, reads it back, the owner colour stays, then the property is removed
     * (best effort) and the share is taken away again. Every sub-check is a result line, none fails the step.
     */
    private fun Facts.groupColourProbe() {
        var group: String? = null
        var skipReason: String? = null
        val wanted = Env.config!!.shareGroup
        if (wanted == null) {
            add("ERGEBNIS Farbe b13 Gruppe: UEBERSPRUNGEN (Schluessel shareGroup fehlt in der Konfiguration)")
            return
        }
        colourProbe("b13 Gruppe finden") {
            val hits = runBlocking { s1().dav.searchPrincipals(wanted) }.need("principal-property-search (Gruppe)")
            when (val pick = GroupSelection.select(hits, wanted)) {
                is GroupSelection.Pick.Found -> group = pick.principal
                is GroupSelection.Pick.Skipped -> skipReason = pick.reason
            }
            "Gruppe gefunden"
        }
        skipReason?.let {
            add("ERGEBNIS Farbe b13 Gruppe: UEBERSPRUNGEN ($it)")
            return
        }
        val principal = group ?: return
        shareStage = "grp"
        try {
            var copy: RemoteCalendar? = null
            colourProbe("b13 Gruppe teilt nur lesen, Mitglied sieht Kopie") {
                runBlocking { s1().dav.updateShares(calHref, listOf(ShareSet(principal, false)), emptyList()) }.need("Freigabe an Gruppe")
                copy = sharedCopy() ?: throw ServerCheckError("Kopie fehlt in der Liste von user2")
                "Kopie sichtbar, Rechte ${if (copy!!.rights.canCreate || copy!!.rights.canModify) "schreibbar" else "nur lesen"}"
            }
            val shared = copy ?: return
            colourProbe("b13 Gruppe Mitglied setzt Farbe") {
                runBlocking { s2().dav.updateCalendar(shared.href, null, 0x55AACC) }.need("PROPPATCH Farbe (Gruppenkopie)")
                "PROPPATCH ok"
            }
            colourProbe("b13 Gruppe Mitglied liest Farbe zurueck") {
                val back = sharedCopy()?.colorRgb?.and(0xFFFFFF)
                expect(back == 0x55AACC, "gelesen ${hex(back)} statt #55AACC")
                "Rueckgabe ${hex(back)}"
            }
            colourProbe("b13 Gruppe Besitzerfarbe unveraendert") {
                val owner = ownCalendar().colorRgb?.and(0xFFFFFF)
                expect(owner == 0xFF8800, "Besitzer ${hex(owner)} statt #FF8800")
                "Besitzer ${hex(owner)}"
            }
            colourProbe("b13 Gruppe Mitglied entfernt Farbe (roh, remove)") {
                val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propertyupdate xmlns:d=\"DAV:\" xmlns:ic=\"http://apple.com/ns/ical/\">" +
                    "<d:remove><d:prop><ic:calendar-color/></d:prop></d:remove></d:propertyupdate>"
                val a = s2().raw.call("PROPPATCH", shared.href, body)
                val back = sharedCopy()?.colorRgb?.and(0xFFFFFF)
                "HTTP ${a.status}, Farbe danach ${hex(back)}"
            }
        } finally {
            colourProbe("b13 Gruppenfreigabe entfernt") {
                runBlocking { s1().dav.updateShares(calHref, emptyList(), listOf(principal)) }.need("Gruppenfreigabe entfernen")
                expect(sharedCopy() == null, "Kopie bei user2 noch sichtbar")
                "Kopie verschwunden"
            }
        }
    }

    @Test
    @Order(13)
    fun `b13 unshare`() = step("b13", "Freigabe entfernen") {
        begin(); needCalendar()
        shareStage = "rw-remove"
        // Best effort: user2 removes the colour of its copy with a raw PROPPATCH (the app never sends this).
        colourProbe("b13 sharee entfernt Farbe (roh, remove)") {
            val copy = sharedCopy() ?: throw ServerCheckError("Kalender fehlt in der Liste von user2")
            val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propertyupdate xmlns:d=\"DAV:\" xmlns:ic=\"http://apple.com/ns/ical/\">" +
                "<d:remove><d:prop><ic:calendar-color/></d:prop></d:remove></d:propertyupdate>"
            val a = s2().raw.call("PROPPATCH", copy.href, body)
            val statuses = if (a.status == 207) Xml.parse(a.body).all(Ns.DAV, "status").joinToString("/") { it.textContent.trim().substringAfter(' ').substringBefore(' ') } else "-"
            val back = sharedCopy()?.colorRgb?.and(0xFFFFFF)
            "HTTP ${a.status}, Status $statuses, Farbe danach ${hex(back)}"
        }
        shareStage = "gone"
        shareUser2(null)
        val list = invites()
        record("b13-invite-after-unshare", "PROPFIND", calHref, lastInviteBody, lastInviteAnswer!!)
        expect(list.none { isUser2(it.first) }, "user2 steht noch in oc:invite")
        expect(sharedCopy() == null, "user2 sieht den Kalender noch")
        add("user2 entfernt, Kalender fuer user2 verschwunden")
        groupColourProbe()
        // FR-01: an unknown user is skipped silently (200), only the re-read of oc:invite shows it.
        val ghost = "principal:principals/users/nck-check-unknown-$stamp"
        runBlocking { s1().dav.updateShares(calHref, listOf(ShareSet(ghost, false)), emptyList()) }.need("Freigabe an unbekannten Nutzer")
        val after = runBlocking { s1().dav.shares(calHref) }.need("oc:invite")
        expect(after.none { it.principal.endsWith("nck-check-unknown-$stamp") }, "unbekannter Nutzer steht in oc:invite")
        add("unbekannter Nutzer: Antwort ok, nicht in oc:invite (stilles Ueberspringen bestaetigt)")
    }

    // ---------------------------------------------------------------- b14: subscription

    @Test
    @Order(14)
    fun `b14 subscription`() = step("b14", "Abonnement anlegen (App: MKCOL cs:subscribed), auflisten, Server-Cache lesen") {
        begin()
        val url = Env.config!!.subscriptionUrl ?: skip("subscriptionUrl nicht gesetzt")
        val subSlug = "nck-check-sub-$stamp"
        val path = s1().calendarPath(subSlug)
        val created = runBlocking { s1().dav.createSubscription(path, subSlug, 0x44AA66, url) }.need("MKCOL Abo (App)")
        expect(created == MkcalendarOutcome.Created, "MKCOL Abo: $created")
        subHref = path
        val list = s1().raw.call("PROPFIND", s1().home, ReadChecksBodies.LIST, mapOf("Depth" to "1"))
        record("b14-subscription-list", "PROPFIND", s1().home, ReadChecksBodies.LIST, list, bodyFilter = { xml ->
            Xml.parse(xml).all(Ns.DAV, "response").filter { it.textContent.contains(subSlug) }.joinToString("\n") { r ->
                r.first(Ns.DAV, "href")?.textContent.orEmpty() + " | types=" + r.first(Ns.DAV, "resourcetype")?.kids()?.joinToString("+") { it.localName }
            }
        })
        // FR-04: the app's listing (without the caching header) reports it as a subscription with its address.
        val listing = runBlocking { s1().dav.calendars(s1().home) }.need("calendars")
        val mine = listing.subscriptions.firstOrNull { it.href.trimEnd('/') == path.trimEnd('/') }
            ?: throw ServerCheckError("Abo fehlt in listing.subscriptions (als Kalender gelistet: ${listing.calendars.any { it.href.trimEnd('/') == path.trimEnd('/') }})")
        expect(mine.source == url, "cs:source weicht ab")
        add("Abo angelegt und als Abonnement gelistet, refreshrate=${mine.refreshRate}")
        // Strategy probe (SubscriptionStrategy): with X-NC-CalDAV-Webcal-Caching: On the server serves its cached copy as a calendar.
        val headers = mapOf("Depth" to "0", "X-NC-CalDAV-Webcal-Caching" to "On")
        val cachedRaw = s1().raw.call("PROPFIND", path, ReadChecksBodies.LIST, headers)
        record("b14-subscription-cached", "PROPFIND", path, ReadChecksBodies.LIST, cachedRaw, bodyFilter = { xml ->
            Xml.parse(xml).all(Ns.DAV, "response").joinToString("\n") { r ->
                r.first(Ns.DAV, "href")?.textContent.orEmpty() + " | types=" + r.first(Ns.DAV, "resourcetype")?.kids()?.joinToString("+") { it.localName } +
                    " | sync-token=" + (r.first(Ns.SABRE, "sync-token")?.textContent != null) +
                    " | privileges=" + r.all(Ns.DAV, "privilege").joinToString(",") { it.kids().firstOrNull()?.localName.orEmpty() }
            }
        })
        val cached = runBlocking { s1().dav.subscriptionCalendar(path) }.need("PROPFIND Abo mit Caching-Header")
        if (cached == null) {
            add("ERGEBNIS: Server liefert mit Caching-Header KEINEN Kalender -> SubscriptionPolicy.STRATEGY auf LIST_ONLY stellen")
            throw ServerCheckError("Server-Cache des Abos nicht lesbar (SERVER_CACHE geht nicht)")
        }
        expect(!cached.rights.canCreate && !cached.rights.canModify && !cached.rights.canDelete, "Abo ist beschreibbar: ${cached.rights}")
        // Count the events through the path the app uses for subscriptions (CalendarDownloader): ETag listing (calendar-query) plus
        // multiget, both with the caching header. The server may fill the cache with a background job, so poll for up to 30 s.
        var events = 0
        var listed = 0
        var reads = 0
        var syncCollectionObjects = -1
        var syncCollectionToken: String? = null
        var syncCollectionFailure: String? = null
        val failures = ArrayList<String>()
        for (attempt in 1..6) {
            when (val r = runBlocking { s1().dav.objectEtags(path) }) {
                is DavResult.Ok -> {
                    reads++
                    listed = r.value.size
                    events = 0
                    if (listed > 0) {
                        when (val m = runBlocking { s1().dav.multiget(path, r.value.map { it.href }) }) {
                            is DavResult.Ok -> events = m.value.count { e ->
                                e is MultigetEntry.Found && String(e.value.ics, Charsets.UTF_8).contains("BEGIN:VEVENT")
                            }
                            is DavResult.Failed -> failures += "multiget: " + m.failure
                        }
                    }
                }
                is DavResult.Failed -> failures += "objectEtags: " + r.failure
            }
            if (events > 0 || attempt == 6) break
            Thread.sleep(5000)
        }
        // A fact, not a failure: Nextcloud keeps no sync-changes log for subscription objects, so sync-collection is always empty.
        when (val r = runBlocking { s1().dav.syncCollection(path, null) }) {
            is DavResult.Ok -> {
                syncCollectionObjects = r.value.changed.size
                syncCollectionToken = r.value.newToken
            }
            is DavResult.Failed -> syncCollectionFailure = r.failure.toString()
        }
        expect(reads > 0, "ETag-Liste auf dem Abo nie erfolgreich: $failures")
        if (failures.isNotEmpty()) add("einzelne Lesefehler des Servers beim Abo: $failures (Leseversuche ok: $reads)")
        add("Fakt: sync-collection auf dem Abo liefert ${if (syncCollectionObjects >= 0) "$syncCollectionObjects Objekte" else "keine Antwort ($syncCollectionFailure)"}, " +
            "sync-token=$syncCollectionToken (der Server fuehrt fuer Abos kein Aenderungsprotokoll, die App liest Abos deshalb nicht damit)")
        add("ERGEBNIS: SERVER_CACHE geht technisch (Kalender, nur lesen, sync-token=${cached.syncToken != null}); ETag-Liste plus multiget mit Caching-Header (Weg der App): " +
            "$listed Objekte gelistet, $events Termine gelesen nach bis zu 30 s" +
            (if (events == 0) " (0: der Server-Cache des Abos ist noch leer, das ist Sache des Servers und kein Fehler der App)" else ""))
        // Colour of a subscription: the app path (no caching header) must be able to set it and read it back.
        colourProbe("b14 Abo setzt Farbe") {
            runBlocking { s1().dav.updateCalendar(path, null, 0x2266BB) }.need("PROPPATCH Farbe (Abo)")
            "PROPPATCH ok"
        }
        colourProbe("b14 Abo liest Farbe zurueck") {
            val relist = runBlocking { s1().dav.calendars(s1().home) }.need("calendars")
            val sub = relist.subscriptions.firstOrNull { it.href.trimEnd('/') == path.trimEnd('/') } ?: throw ServerCheckError("Abo fehlt in der Liste")
            val back = sub.colorRgb?.and(0xFFFFFF)
            expect(back == 0x2266BB, "gelesen ${hex(back)} statt #2266BB")
            "Rueckgabe ${hex(back)}"
        }
        // Removing a subscription is the app's DELETE of the collection (cleanup does it again as a safety net).
        val removed = runBlocking { s1().dav.deleteCalendar(path) }.need("DELETE Abo (App)")
        expect(removed == DeleteOutcome.Deleted, "DELETE Abo: $removed")
        // The normal DELETE moves it to the trash bin (it stays in the home listing with nc:deleted-at): remove it for good.
        val purgedSub = purgeForGood(s1(), path)
        subHref = null
        add("Abo mit DELETE entfernt, " + purgedSub)
    }

    // ---------------------------------------------------------------- b15: scheduling

    private fun queryByUid(uid: String) =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><c:calendar-query xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\"><d:prop><d:getetag/></d:prop><c:filter><c:comp-filter name=\"VCALENDAR\"><c:comp-filter name=\"VEVENT\"><c:prop-filter name=\"UID\"><c:text-match>$uid</c:text-match></c:prop-filter></c:comp-filter></c:comp-filter></c:filter></c:calendar-query>"

    /** Hrefs of objects with this UID in a collection of the session's account (empty on any non-207 answer). */
    private fun findByUid(s: Env.Session, collection: String, uid: String, recordId: String?): List<String> {
        val body = queryByUid(uid)
        val a = s.raw.call("REPORT", collection, body, mapOf("Depth" to "1"))
        if (recordId != null) record(recordId, "REPORT", collection, body, a)
        if (a.status != 207) return emptyList()
        return Xml.parse(a.body).all(Ns.DAV, "href").map { it.textContent.trim() }.filter { it.endsWith(".ics") }
    }

    private fun unfold(text: String) = text.replace("\r\n ", "").replace("\n ", "")

    @Test
    @Order(15)
    fun `b15 scheduling invitation and reply`() = step("b15", "Einladung an user2 und Antwort (PARTSTAT)") {
        begin(); needCalendar()
        if (Env.config?.allowScheduling != true) skip("Einladungen aus: allowScheduling=true fehlt in server-check.properties (der Server kann dabei echte Mails senden)")
        val a1 = s1().principal.userAddresses.firstOrNull() ?: skip("user1 hat keine Mailadresse im Profil (calendar-user-address-set)")
        val a2 = s2().principal.userAddresses.firstOrNull() ?: skip("user2 hat keine Mailadresse im Profil (calendar-user-address-set)")
        val defaultCal = s2().principal.defaultCalendarHref ?: skip("user2 ohne Standardkalender")
        val uid = UUID.randomUUID().toString()
        schedulingUid = uid
        val start = tomorrowTen().plus(1, ChronoUnit.DAYS)
        val fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneId.of("UTC"))
        val ics = listOf(
            "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//NC Kalender servercheck//DE", "BEGIN:VEVENT", "UID:$uid",
            "DTSTAMP:${fmt.format(now)}", "DTSTART:${fmt.format(start)}", "DTEND:${fmt.format(start.plus(1, ChronoUnit.HOURS))}",
            "SUMMARY:$slug Einladung", "ORGANIZER;CN=User One:$a1",
            "ATTENDEE;CN=User Two;PARTSTAT=NEEDS-ACTION;RSVP=TRUE;ROLE=REQ-PARTICIPANT:$a2", "END:VEVENT", "END:VCALENDAR", "",
        ).joinToString("\r\n")
        val href = calHref + "$uid.ics"
        val put = runBlocking { s1().dav.put(href, ics, Precondition.CreateOnly, false) }.need("PUT Einladung")
        val stored = put as? PutOutcome.Stored ?: throw ServerCheckError("PUT Einladung: $put")
        add("ETag nach PUT mit Teilnehmern: " + (stored.etag != null))

        val inbox = s2().home + "inbox/"
        var inInbox = emptyList<String>()
        var inDefault = emptyList<String>()
        for (attempt in 1..8) {
            inInbox = findByUid(s2(), inbox, uid, if (attempt == 1) "b15-inbox-query" else null)
            inDefault = findByUid(s2(), defaultCal, uid, null)
            if (inInbox.isNotEmpty() || inDefault.isNotEmpty()) break
            Thread.sleep(2000)
        }
        expect(inInbox.isNotEmpty() || inDefault.isNotEmpty(), "Einladung kam bei user2 weder im Posteingang noch im Standardkalender an")
        add("user2: Posteingang ${inInbox.size}, Standardkalender ${inDefault.size}")

        // Reply: user2 stores the event with PARTSTAT=ACCEPTED in the default calendar (what a client does on accept).
        val sourceHref = inDefault.firstOrNull() ?: inInbox.first()
        val fetched = runBlocking { s2().dav.get(sourceHref) }.need("GET Einladung") ?: throw ServerCheckError("Einladung bei user2 nicht lesbar")
        val accepted = accept(String(fetched.ics, StandardCharsets.UTF_8), a2)
        val target = if (inDefault.isNotEmpty()) inDefault.first() else defaultCal + "$uid.ics"
        val precondition = if (inDefault.isNotEmpty()) Precondition.IfMatch(fetched.etag ?: "") else Precondition.CreateOnly
        val reply = runBlocking { s2().dav.put(target, accepted, precondition, false) }.need("PUT Antwort")
        expect(reply is PutOutcome.Stored, "PUT Antwort: $reply")
        var seen = false
        var organizerCopy = ""
        for (attempt in 1..8) {
            organizerCopy = s1().raw.call("GET", href).body
            seen = unfold(organizerCopy).lines().any { it.startsWith("ATTENDEE") && it.contains(a2, ignoreCase = true) && it.contains("PARTSTAT=ACCEPTED") }
            if (seen) break
            Thread.sleep(2000)
        }
        record("b15-organizer-copy-after-reply", "GET", href, null, Resp(200, emptyMap(), organizerCopy))
        expect(seen, "PARTSTAT=ACCEPTED kam beim Organisator nicht an")
        add("Antwort von user2 ist im Termin von user1 angekommen (PARTSTAT=ACCEPTED)")
    }

    private fun accept(ics: String, address: String): String =
        unfold(ics).split("\r\n", "\n").filterNot { it.startsWith("METHOD:") }.joinToString("\r\n") { line ->
            if (line.startsWith("ATTENDEE") && line.contains(address, ignoreCase = true)) line.replace("PARTSTAT=NEEDS-ACTION", "PARTSTAT=ACCEPTED") else line
        }

    // ---------------------------------------------------------------- b16: activity

    @Test
    @Order(16)
    fun `b16 activity api`() = step("b16", "Activity-API: Urheber der eigenen Aenderungen") {
        begin(); needCalendar()
        val shown = "/ocs/v2.php/apps/activity/api/v2/activity/calendar?format=json&limit=20&sort=desc"
        val path = s1().raw.basePath + shown
        val headers = mapOf("OCS-APIRequest" to "true", "Accept" to "application/json")
        var entries = emptyList<String>()
        var answer: Resp? = null
        for (attempt in 1..3) {
            val r = s1().raw.call("GET", path, headers = headers)
            answer = r
            if (r.status == 404) skip("Activity-App nicht vorhanden oder abgeschaltet (HTTP 404)")
            if (r.status == 200) {
                // Tolerant: the suite's own entries anywhere among the last 20, not necessarily the newest one.
                entries = splitEntries(r.body).take(20).filter { it.contains(slug) }
                if (entries.isNotEmpty()) break
            } else {
                expect(r.status == 204 || r.status == 304, "HTTP ${r.status}")
            }
            Thread.sleep(3000)
        }
        val last = answer ?: throw ServerCheckError("keine Antwort")
        // Only entries about the suite's own calendar are kept in the recording.
        record("b16-activity", "GET", shown, null, last, bodyFilter = { entries.joinToString("\n") })
        if (entries.isEmpty()) skip("Keine Eintraege des Testkalenders unter den letzten 20 Aktivitaeten (Verzug der Activity-App oder Einstellung des Nutzers)")
        // Verified shape of the server (Nextcloud 35): `user` is the author's user id; there is no affecteduser, no subject_id, no
        // `_self` and no calendar uri. The rich parameters are numbered (event, event1, ..., calendar, calendar1, ...).
        // The app's own parser (ActivityEntry) is what ER-08 and ER-09 use, so check what it makes of the real answer.
        val parsed = runBlocking { s1().dav.calendarActivity(20) }.need("calendarActivity (App-Parser)")
        val own = parsed.filter { e -> e.eventName?.contains(slug) == true || e.calendarNames.any { it.contains(slug) } }
        expect(own.isNotEmpty(), "der App-Parser findet unter ${parsed.size} Eintraegen keinen des Testkalenders (roh: ${entries.size})")
        add("App-Parser: ${parsed.size} Eintraege, davon eigene des Testkalenders: ${own.size}")
        val ids = setOf(s1().userId, s2().userId)
        expect(own.all { it.actorId != null && it.actorId in ids }, "Autor (actorId) fehlt oder ist weder user1 noch user2")
        add("Autor neuester eigener Eintrag: " + aliasOf(own.firstOrNull()?.actorId))
        add("byOwner(user1) nach Konto: user1 " + own.count { it.byOwner(s1().userId) == true } + ", user2 " + own.count { it.byOwner(s1().userId) == false } +
            " (Eintraege von user2 durch Schreiben im geteilten Kalender vorhanden: " + own.any { it.actorId == s2().userId } + ")")
        add("Termin-UIDs je Eintrag vorhanden: " + own.count { it.eventUids.isNotEmpty() } + "/" + own.size +
            ", Kalender-Id: " + own.count { it.calendarId != null } + "/" + own.size + ", Kalendername: " + own.count { it.calendarNames.isNotEmpty() } + "/" + own.size)
        // Raw fields: only keys and flags are reported, no names or titles.
        fun field(entry: String, name: String) = Regex("\"$name\"" + """\s*:\s*"([^"]*)"""").find(entry)?.groupValues?.get(1)
        val numbered = entries.any { Regex(""""(event|calendar|object)[1-9]\d*"\s*:""").containsMatchIn(it) }
        add("nummerierte Rich-Parameter (event1, calendar1 ...) kommen vor: $numbered")
        add("Felder, die der Server NICHT sendet: affecteduser=" + entries.none { field(it, "affecteduser") != null } +
            ", subject_id=" + entries.none { it.contains("\"subject_id\"") } +
            ", _self=" + entries.none { it.contains("_self") } +
            ", calendar-uri=" + entries.none { Regex(""""calendar\d*"\s*:\s*\{[^}]*"uri"""").containsMatchIn(it) })
    }

    private fun aliasOf(id: String?): String = when (id) {
        null -> "unbekannt"
        s1().userId -> "user1"
        s2().userId -> "user2"
        else -> "anderer Nutzer"
    }

    private fun splitEntries(body: String): List<String> = body.split(Regex("(?=\\{\\s*\"activity_id\")")).drop(1)

    // ---------------------------------------------------------------- b17, b1b: delete, trash bin, cleanup

    @Test
    @Order(17)
    fun `b17 delete calendar`() = step("b17", "DELETE Testkalender") {
        begin(); needCalendar()
        cleanup(purge = false)
        expect(calDeleted, "Testkalender nicht geloescht")
        add("Kalender $slug geloescht, liegt jetzt im Papierkorb von Nextcloud")
    }

    @Test
    @Order(18)
    fun `b1b same name after delete`() = step("b1b", "MKCALENDAR mit gleichem Namen nach DELETE (Papierkorb)") {
        begin()
        if (!calDeleted) skip("Testkalender wurde nicht geloescht (b17)")
        calMaybeCreated = true
        val body = mkcalendarBody()
        val a = s1().raw.call("MKCALENDAR", calHref, body)
        record("b1b-mkcalendar-after-delete", "MKCALENDAR", calHref, body, a)
        add("Status ${a.status} (405 oder 409 heisst: der Papierkorb haelt den Namen)")
        if (a.status in 200..299) {
            calDeleted = false
            calCreated = true
        }
        cleanup(purge = true)
        add(purgeNote)
    }

    @AfterAll
    fun safetyNet() {
        if (Env.config?.allowWrite != true) return
        try {
            cleanup(purge = true)
        } catch (e: Throwable) {
            warnings += "Aufraeumen abgebrochen (${e.javaClass.simpleName})"
        }
        if (warnings.isNotEmpty()) {
            Report.line("cleanup", "WARNUNG", "Bitte im Webkalender pruefen und von Hand entfernen: " + warnings.joinToString("; "))
        } else {
            Report.line("cleanup", "OK", "Alles aufgeraeumt (Kalender, Abo, Einladung). $purgeNote")
        }
    }

    /** Removes everything the suite made; every failure is collected in [warnings] and nothing is thrown for it. */
    private fun cleanup(purge: Boolean) {
        val one = Env.session1.prepare()
        schedulingUid?.let { uid ->
            try {
                val two = Env.session2.prepare()
                val targets = findByUid(two, two.home + "inbox/", uid, null) + (two.principal.defaultCalendarHref?.let { findByUid(two, it, uid, null) } ?: emptyList())
                for (t in targets) {
                    val r = two.raw.call("DELETE", t)
                    if (r.status !in 200..299 && r.status != 404) throw ServerCheckError("HTTP ${r.status}")
                }
            } catch (_: Throwable) {
                warnings += "Einladung mit UID $uid im Standardkalender oder Posteingang von user2"
            }
            schedulingUid = null
        }
        subHref?.let { href ->
            try {
                val r = one.raw.call("DELETE", href, headers = NO_TRASHBIN)
                if (r.status !in 200..299 && r.status != 404) throw ServerCheckError("HTTP ${r.status}")
            } catch (_: Throwable) {
                warnings += "Abonnement nck-check-sub-$stamp"
            }
            subHref = null
        }
        if ((calCreated || calMaybeCreated) && !calDeleted) {
            try {
                if (!::calHref.isInitialized) calHref = one.calendarPath(slug)
                val a = one.raw.call("DELETE", calHref)
                if (a.status in 200..299) {
                    calDeleted = true
                    record("b17-delete-calendar", "DELETE", calHref, null, a)
                } else {
                    // Not deleted by its own address: look for a calendar with this uri in the home.
                    val found = homeHrefOfSlug(one)
                    if (found == null) {
                        if (a.status == 404) calDeleted = true else throw ServerCheckError("HTTP ${a.status}")
                    } else if (one.raw.call("DELETE", found).status in 200..299) {
                        calDeleted = true
                    } else {
                        throw ServerCheckError("DELETE ueber Home-Liste fehlgeschlagen")
                    }
                }
            } catch (_: Throwable) {
                warnings += "Kalender $slug"
            }
        }
        if (purge && calDeleted && !purged) {
            purged = true
            purgeNote = try {
                purgeTrash(one)
            } catch (e: Throwable) {
                warnings += "Papierkorb-Eintrag $slug (Bereinigung fehlgeschlagen: ${e.javaClass.simpleName})"
                "Papierkorb: Bereinigung fehlgeschlagen (${e.javaClass.simpleName})"
            }
        }
    }

    /** The href of a calendar of user1 whose uri is the suite's slug, found by a PROPFIND of the home (null if none). */
    private fun homeHrefOfSlug(s: Env.Session): String? {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"
        val a = s.raw.call("PROPFIND", s.home, body, mapOf("Depth" to "1"))
        if (a.status != 207) return null
        return Xml.parse(a.body).all(Ns.DAV, "href").map { it.textContent.trim() }.firstOrNull { it.trimEnd('/').endsWith("/$slug") }
    }

    /**
     * Removes a (possibly already deleted) calendar or subscription of [s] for good: `DELETE` with `X-NC-CalDAV-No-Trashbin: 1`
     * (Nextcloud 35: 204; the trash bin paths answer 404). A deleted calendar stays in the home listing with nc:deleted-at, so the
     * result is verified by a PROPFIND of the home: no entry with this uri may be left. Returns an honest one-line result.
     */
    private fun purgeForGood(s: Env.Session, href: String): String {
        val uri = href.trimEnd('/').substringAfterLast('/')
        val a = s.raw.call("DELETE", href, headers = NO_TRASHBIN)
        record("purge-$uri", "DELETE", href, null, a)
        if (a.status !in 200..299 && a.status != 404) {
            warnings += "Eintrag $uri (endgueltiges Loeschen: HTTP ${a.status})"
            return "endgueltiges Loeschen fehlgeschlagen (HTTP ${a.status})"
        }
        val left = homeEntries(s).any { it.trimEnd('/').endsWith("/$uri") }
        if (left) {
            warnings += "Eintrag $uri (nach dem endgueltigen Loeschen noch in der Home-Liste, HTTP ${a.status})"
            return "NICHT vollstaendig entfernt, noch in der Home-Liste (HTTP ${a.status})"
        }
        return "endgueltig entfernt (HTTP ${a.status}, per Home-Liste bestaetigt, auch nicht im Papierkorb)"
    }

    /** All hrefs of the home listing of [s], including calendars in the trash bin (they carry nc:deleted-at). */
    private fun homeEntries(s: Env.Session): List<String> {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"
        val a = s.raw.call("PROPFIND", s.home, body, mapOf("Depth" to "1"))
        if (a.status != 207) throw ServerCheckError("Home-Liste nicht lesbar (HTTP ${a.status})")
        return Xml.parse(a.body).all(Ns.DAV, "href").map { it.textContent.trim() }
    }

    /** Removes the suite's calendar from the trash bin for good (see [purgeForGood]). */
    private fun purgeTrash(s: Env.Session): String = "Papierkorb: Kalender $slug " + purgeForGood(s, calHref)

    private companion object {
        /** Nextcloud: delete a calendar without moving it to the trash bin. */
        val NO_TRASHBIN = mapOf("X-NC-CalDAV-No-Trashbin" to "1")
    }

    private fun mkcalendarBody() =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><c:mkcalendar xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\" xmlns:ic=\"http://apple.com/ns/ical/\"><d:set><d:prop>" +
            "<d:displayname>$slug</d:displayname><ic:calendar-color>#3366CC</ic:calendar-color>" +
            "<c:supported-calendar-component-set><c:comp name=\"VEVENT\"/></c:supported-calendar-component-set></d:prop></d:set></c:mkcalendar>"

    private fun xmlEscape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Names (not values) of the content lines that exist on one side only, for a loss report without event content. */
    private fun lineDifference(sent: String, stored: String): String {
        fun names(text: String) = unfold(text).split("\r\n", "\n").filter { it.isNotBlank() }.map { it.substringBefore(':').substringBefore(';') }
        val a = names(sent).toMutableList()
        val b = names(stored).toMutableList()
        for (n in names(stored)) a.remove(n)
        for (n in names(sent)) b.remove(n)
        return "nur gesendet=${a.distinct()}, nur gespeichert=${b.distinct()}"
    }
}

/** Request bodies shared by the checks. */
object ReadChecksBodies {
    const val LIST = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\" xmlns:cs=\"http://calendarserver.org/ns/\" xmlns:oc=\"http://owncloud.org/ns\" xmlns:nc=\"http://nextcloud.com/ns\" xmlns:ic=\"http://apple.com/ns/ical/\" xmlns:sb=\"http://sabredav.org/ns\"><d:prop>" +
        "<d:resourcetype/><d:displayname/><cs:getctag/><sb:sync-token/><c:supported-calendar-component-set/><ic:calendar-color/><ic:calendar-order/><d:current-user-privilege-set/><oc:owner-principal/><nc:owner-displayname/><oc:read-only/><nc:deleted-at/><cs:source/></d:prop></d:propfind>"
}
