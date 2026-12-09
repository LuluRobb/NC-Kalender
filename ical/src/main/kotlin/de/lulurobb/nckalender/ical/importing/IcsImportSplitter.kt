package de.lulurobb.nckalender.ical.importing

import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.TimeFrame
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.VTimeZoneReader
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.importing.ImportProblem
import java.time.ZoneId
import java.util.UUID

/**
 * One calendar object of an import file (IM-01, IM-02, IM-04): one UID with its master and overrides.
 *
 * @param uid the UID (new if the file had none)
 * @param document the complete object as it would be stored; [text] is its text
 * @param title the SUMMARY of the first occurrence, empty if missing
 * @param time start and end of the first occurrence (the start of a series, the event of a single event)
 * @param isSeries true if the event repeats
 * @param isInvitation true if the user is invited by someone else: the import then suppresses scheduling messages
 * and the event is read-only afterwards (14.1 Nr. 7, 6.11 step 6)
 */
class ImportCandidate(
    val uid: String,
    val document: IcsDocument,
    val text: String,
    val title: String,
    val time: EventTime,
    val location: String?,
    val isSeries: Boolean,
    val isInvitation: Boolean,
)

/**
 * The result of splitting a file: the objects to import, how many tasks and journal entries were skipped
 * (VTODO, VJOURNAL: not supported in the MVP), how many events could not be used (no readable start, cancelled), and
 * a problem if there is nothing to import.
 */
class ImportSplit(
    val candidates: List<ImportCandidate>,
    val skippedTasks: Int,
    val skippedEvents: Int,
    val problem: ImportProblem?,
)

/**
 * Splits an .ics file into calendar objects for the import (IM-01, IM-02, IM-04, docs/architektur.md 6.11):
 *
 * 1. every VCALENDAR of the file is read (`IcsParser.parseAll`); text outside is ignored
 * 2. VEVENTs are grouped by UID over all calendars (master plus overrides); a VEVENT without UID gets a new one
 * 3. each UID becomes an object: `VERSION`, `PRODID` and `CALSCALE` of the file (a missing `VERSION` or `PRODID` is
 *    added, servers require them), the VTIMEZONEs the events refer to, the events. `METHOD` and other calendar
 *    properties (`X-WR-CALNAME`, ...) are left out. The lines of the events stay unchanged
 * 4. VTODO and VJOURNAL are counted in [ImportSplit.skippedTasks] and not imported
 * 5. an event without readable start, and a cancelled one, is counted in [ImportSplit.skippedEvents]
 *
 * [replaceInto] builds the new text for an object that exists already (IM-04).
 */
class IcsImportSplitter(
    private val resolver: TimeZoneResolver,
    expander: RecurrenceExpander = LibRecurExpander(resolver),
    private val newUid: () -> String = { UUID.randomUUID().toString() },
) {
    private val reader = EventReader(resolver, expander)

    fun split(text: String, deviceZone: ZoneId, userAddresses: Collection<String> = emptyList()): ImportSplit =
        split(
            try {
                IcsParser.parseAll(text)
            } catch (_: IcsParseException) {
                null
            },
            deviceZone, userAddresses,
        )

    fun split(bytes: ByteArray, deviceZone: ZoneId, userAddresses: Collection<String> = emptyList()): ImportSplit =
        split(
            try {
                IcsParser.parseAll(bytes)
            } catch (_: IcsParseException) {
                null
            },
            deviceZone, userAddresses,
        )

    private class Group(val uid: String) {
        val events = ArrayList<Pair<IcsDocument, IcsComponent>>()
        var needsUid = false
    }

    private fun split(documents: List<IcsDocument>?, deviceZone: ZoneId, userAddresses: Collection<String>): ImportSplit {
        if (documents == null) return ImportSplit(emptyList(), 0, 0, ImportProblem.UNREADABLE)
        var tasks = 0
        val groups = LinkedHashMap<String, Group>()
        for (document in documents) {
            tasks += document.root.components("VTODO").size + document.root.components("VJOURNAL").size
            for (event in document.events) {
                val uid = event.property("UID")?.text()?.trim().orEmpty()
                val group = if (uid.isEmpty()) Group(newUid()).also { it.needsUid = true; groups["\u0000" + groups.size] = it } else groups.getOrPut(uid) { Group(uid) }
                group.events.add(document to event)
            }
        }
        if (groups.isEmpty()) return ImportSplit(emptyList(), tasks, 0, ImportProblem.NO_EVENTS)

        val candidates = ArrayList<ImportCandidate>()
        var skipped = 0
        for (group in groups.values) {
            val document = build(group)
            val parsed = reader.parse(document, deviceZone, group.uid)
            val key = parsed?.let { firstKey(it, document, deviceZone) }
            val spec = if (parsed != null && key != null) reader.occurrence(parsed, key, deviceZone) else null
            if (parsed == null || spec == null) {
                skipped++
                continue
            }
            val content = reader.content(parsed, spec.source, spec.time, deviceZone, userAddresses)
            candidates.add(
                ImportCandidate(
                    uid = group.uid,
                    document = document,
                    text = IcsWriter.write(document),
                    title = content.title,
                    time = content.time,
                    location = content.location,
                    isSeries = content.isRecurring,
                    isInvitation = content.isInvitation,
                ),
            )
        }
        return ImportSplit(candidates, tasks, skipped, if (candidates.isEmpty()) ImportProblem.NO_EVENTS else null)
    }

    /** The key of the first occurrence: "" for a single event, the key of DTSTART for a series. */
    private fun firstKey(parsed: de.lulurobb.nckalender.ical.event.ParsedEvent, document: IcsDocument, deviceZone: ZoneId): String? {
        if (parsed.isStandaloneOverride) return parsed.standalones.keys.firstOrNull()
        val start = parsed.masterStart ?: return null
        val recurring = parsed.master.property("RRULE") != null || parsed.master.property("RDATE") != null
        return if (recurring) TimeFrame.of(start, document, resolver, deviceZone).keyOf(start) else ""
    }

    private fun build(group: Group): IcsDocument {
        val root = IcsComponent("VCALENDAR")
        val header = group.events.first().first.root.children.filterIsInstance<IcsProperty>()
            .filter { it.name == "VERSION" || it.name == "PRODID" || it.name == "CALSCALE" }
        if (header.none { it.name == "VERSION" }) root.children.add(IcsProperty("VERSION", value = "2.0"))
        root.children.addAll(header)
        if (header.none { it.name == "PRODID" }) root.children.add(IcsProperty("PRODID", value = "-//NC Kalender//Import//EN"))

        val copies = group.events.map { (_, event) -> event.deepCopy() }
        if (group.needsUid) copies.forEach { it.addProperty(IcsProperty("UID", value = group.uid)) }
        val added = HashSet<String>()
        for ((index, pair) in group.events.withIndex()) {
            for (tzid in referencedTzids(copies[index])) {
                if (!added.add(tzid)) continue
                VTimeZoneReader.find(pair.first, tzid)?.let { root.children.add(it.deepCopy()) }
            }
        }
        root.children.addAll(copies)
        return IcsDocument(root)
    }

    private fun referencedTzids(component: IcsComponent): Set<String> {
        val result = LinkedHashSet<String>()
        for (child in component.children) {
            when (child) {
                is IcsProperty -> child.paramValue("TZID")?.let { result.add(it.trim().trim('"').trim()) }
                is IcsComponent -> result.addAll(referencedTzids(child))
                else -> Unit
            }
        }
        return result
    }

    /**
     * The text of the stored object [existingText] after an update from [candidate] (IM-04, 10.1 step 5): the events of
     * the file replace the old events of the same UID, at the place of the first one; the local alarms stay if the file
     * has none for that event (matched by RECURRENCE-ID); VTIMEZONEs the object lacks are added; the calendar properties
     * of the stored object stay. Null if [existingText] cannot be read.
     */
    fun replaceInto(existingText: String, candidate: ImportCandidate): String? {
        val document = try {
            IcsParser.parse(existingText)
        } catch (_: IcsParseException) {
            return null
        }
        val root = document.root
        val old = root.components("VEVENT").filter { it.property("UID")?.text()?.trim() == candidate.uid }
        val index = root.children.indexOfFirst { it === old.firstOrNull() }.let { if (it < 0) root.children.size else it }
        val alarms = old.associate { it.property("RECURRENCE-ID")?.value?.trim() to it.components("VALARM") }
        root.children.removeAll(old.toSet())

        val fresh = candidate.document.events.map { it.deepCopy() }
        for (event in fresh) {
            if (event.components("VALARM").isNotEmpty()) continue
            alarms[event.property("RECURRENCE-ID")?.value?.trim()]?.forEach { event.children.add(it.deepCopy()) }
        }
        var at = minOf(index, root.children.size)
        for (vtimezone in candidate.document.root.components("VTIMEZONE")) {
            val id = vtimezone.property("TZID")?.value?.trim() ?: continue
            if (VTimeZoneReader.find(document, id) == null) root.children.add(at++, vtimezone.deepCopy())
        }
        root.children.addAll(at, fresh)
        return IcsWriter.write(document)
    }

}
