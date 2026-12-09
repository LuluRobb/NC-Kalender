package de.lulurobb.nckalender.ical.importing

import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.Invitations
import de.lulurobb.nckalender.ical.event.ParsedEvent
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParameter
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.VTimeZoneReader
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.importing.ImportProblem
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

/**
 * One calendar object of an import file (IM-01, IM-02, IM-04): one UID with its master and overrides.
 *
 * @param uid the UID (new if the file had none)
 * @param document the complete object as it would be stored; [text] is its text
 * @param title the SUMMARY of the first visible occurrence, empty if missing
 * @param time start and end of the first visible occurrence (the start of a series unless that one is excluded or cancelled)
 * @param isSeries true if the event repeats
 * @param isInvitation true if the user is invited by someone else: the import then suppresses scheduling messages
 * and the event is read-only afterwards (14.1 Nr. 7, 6.11 step 6)
 * @param sequence the SEQUENCE of the master (0 if missing); with [dtstamp] and [lastModified] it decides whether an
 * update is applied to a stored copy ([IcsImportSplitter.replaceInto])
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
    val sequence: Int = 0,
    val dtstamp: Instant? = null,
    val lastModified: Instant? = null,
)

/**
 * Why something of the file is not imported. The names are for the UI to explain (the texts belong to the UI):
 * [NOT_AN_EVENT_METHOD] "kein Termin" (a reply, counter proposal or refresh, `METHOD:REPLY`, `COUNTER`, `DECLINECOUNTER`,
 * `REFRESH`), [CANCELLATION] "Absage" (`METHOD:CANCEL`: the MVP does not delete events from a cancellation).
 */
enum class SkipReason {
    /** The event has `STATUS:CANCELLED`. */
    CANCELLED,

    /** No readable DTSTART. */
    NO_START,

    /** The series has no visible occurrence (all excluded or cancelled). */
    NO_OCCURRENCE,

    /** Another version of the same UID (and RECURRENCE-ID) in the file has a higher SEQUENCE or is newer. */
    OLDER_DUPLICATE,

    /** A task or journal entry (VTODO, VJOURNAL): not supported in the MVP. */
    TASK_OR_JOURNAL,

    /** `METHOD:REPLY`, `COUNTER`, `DECLINECOUNTER` or `REFRESH`: a message about an event, not an event. */
    NOT_AN_EVENT_METHOD,

    /** `METHOD:CANCEL`. */
    CANCELLATION,
}

/** A part of the file that is not imported: [count] events (or tasks) for [reason]; [uid] and [title] if it is one object. */
class SkippedItem(val reason: SkipReason, val uid: String?, val title: String?, val count: Int)

/**
 * The result of splitting a file: the objects to import, how many tasks and journal entries were skipped
 * (VTODO, VJOURNAL: not supported in the MVP), how many events were skipped ([skippedEvents], events not objects),
 * the reasons ([skipped]), and a problem if there is nothing to import (`NO_EVENTS`, `UNREADABLE`, `TOO_LARGE`).
 */
class ImportSplit(
    val candidates: List<ImportCandidate>,
    val skippedTasks: Int,
    val skippedEvents: Int,
    val problem: ImportProblem?,
    val skipped: List<SkippedItem> = emptyList(),
)

/** The result of [IcsImportSplitter.replaceInto]. */
sealed interface ReplaceResult {
    /** The new text of the stored object. */
    data class Updated(val text: String) : ReplaceResult

    /** The stored copy has a higher SEQUENCE (or the same and a newer DTSTAMP): the file is not applied; the preview shows it. */
    data object StoredIsNewer : ReplaceResult

    /** The stored text cannot be read. */
    data object Unreadable : ReplaceResult
}

/**
 * Splits an .ics file into calendar objects for the import (IM-01, IM-02, IM-04, docs/architektur.md 6.11):
 *
 * 1. the input is refused above [MAX_BYTES] (10 MB) and above [MAX_EVENTS] (2,000) events with `ImportProblem.TOO_LARGE`
 *    (a hostile file must not stall the app); every VCALENDAR of the file is read (`IcsParser.parseAll`)
 * 2. a file with `METHOD:REPLY`, `COUNTER`, `DECLINECOUNTER` or `REFRESH` is not imported ([SkipReason.NOT_AN_EVENT_METHOD]), and
 *    `METHOD:CANCEL` neither ([SkipReason.CANCELLATION]); `PUBLISH`, `REQUEST`, `ADD` and no METHOD are imported
 * 3. VEVENTs are grouped by UID over all calendars (master plus overrides); a VEVENT without UID (or with an empty one)
 *    gets a new one. Per UID and RECURRENCE-ID only the version with the highest SEQUENCE, then the latest
 *    DTSTAMP and LAST-MODIFIED is kept ([SkipReason.OLDER_DUPLICATE])
 * 4. each UID becomes an object: `VERSION`, `PRODID` and `CALSCALE` of the file (a missing `VERSION` or `PRODID` is
 *    added, servers require them), the VTIMEZONEs the events refer to (looked up in all calendars of the file), the
 *    events. `METHOD` and other calendar properties (`X-WR-CALNAME`, ...) are left out. The lines of the events stay
 *    unchanged
 * 5. VTODO and VJOURNAL are counted in [ImportSplit.skippedTasks] and not imported
 * 6. the time and title shown are those of the first visible occurrence: a series whose start is excluded or
 *    cancelled is still imported (common in exports of other programs); it is skipped only if no occurrence is visible
 *    or the master itself is cancelled
 *
 * [replaceInto] builds the new text for an object that exists already (IM-04).
 */
class IcsImportSplitter(
    private val resolver: TimeZoneResolver,
    expander: RecurrenceExpander = LibRecurExpander(resolver),
    private val newUid: () -> String = { UUID.randomUUID().toString() },
) {
    private val reader = EventReader(resolver, expander)

    fun split(text: String, deviceZone: ZoneId, userAddresses: Collection<String>): ImportSplit {
        if (text.length > MAX_BYTES) return ImportSplit(emptyList(), 0, 0, ImportProblem.TOO_LARGE)
        return split(
            try {
                IcsParser.parseAll(text)
            } catch (_: IcsParseException) {
                null
            },
            deviceZone, userAddresses,
        )
    }

    fun split(bytes: ByteArray, deviceZone: ZoneId, userAddresses: Collection<String>): ImportSplit {
        if (bytes.size > MAX_BYTES) return ImportSplit(emptyList(), 0, 0, ImportProblem.TOO_LARGE)
        return split(
            try {
                IcsParser.parseAll(bytes)
            } catch (_: IcsParseException) {
                null
            },
            deviceZone, userAddresses,
        )
    }

    private class Entry(val document: IcsDocument, val event: IcsComponent, val index: Int) {
        val ridKey: String = event.property("RECURRENCE-ID")?.let { it.value.trim() + "|" + it.paramValue("TZID").orEmpty() }.orEmpty()
        val sequence: Int = event.property("SEQUENCE")?.value?.trim()?.toIntOrNull() ?: 0
        val stamp: Instant = instantOf(event.property("DTSTAMP"))
        val modified: Instant = instantOf(event.property("LAST-MODIFIED"))

        companion object {
            fun instantOf(property: IcsProperty?): Instant =
                ((property?.value?.let { IcsDateTime.parseOrNull(it) }) as? IcsDateTime.Utc)?.instant ?: Instant.MIN
        }
    }

    private class Group(val uid: String) {
        val entries = ArrayList<Entry>()
        var needsUid = false
    }

    private fun split(documents: List<IcsDocument>?, deviceZone: ZoneId, userAddresses: Collection<String>): ImportSplit {
        if (documents == null) return ImportSplit(emptyList(), 0, 0, ImportProblem.UNREADABLE)
        val skipped = ArrayList<SkippedItem>()
        var tasks = 0
        var totalEvents = 0
        for (document in documents) {
            tasks += document.root.components("VTODO").size + document.root.components("VJOURNAL").size
            totalEvents += document.events.size
        }
        if (totalEvents > MAX_EVENTS) return ImportSplit(emptyList(), tasks, 0, ImportProblem.TOO_LARGE)
        if (tasks > 0) skipped.add(SkippedItem(SkipReason.TASK_OR_JOURNAL, null, null, tasks))

        val groups = LinkedHashMap<String, Group>()
        var index = 0
        for (document in documents) {
            val method = document.root.property("METHOD")?.value?.trim()?.uppercase(Locale.ROOT)
            val methodReason = when (method) {
                "REPLY", "COUNTER", "DECLINECOUNTER", "REFRESH" -> SkipReason.NOT_AN_EVENT_METHOD
                "CANCEL" -> SkipReason.CANCELLATION
                else -> null
            }
            for (event in document.events) {
                val uid = event.property("UID")?.text()?.trim().orEmpty()
                if (methodReason != null) {
                    skipped.add(SkippedItem(methodReason, uid.ifEmpty { null }, event.property("SUMMARY")?.text(), 1))
                    continue
                }
                val group = if (uid.isEmpty()) {
                    Group(newUid()).also { it.needsUid = true; groups["\u0000" + groups.size] = it }
                } else {
                    groups.getOrPut(uid) { Group(uid) }
                }
                group.entries.add(Entry(document, event, index++))
            }
        }
        if (groups.isEmpty()) {
            return ImportSplit(emptyList(), tasks, skipped.sumOfEvents(), ImportProblem.NO_EVENTS, skipped)
        }

        val candidates = ArrayList<ImportCandidate>()
        for (group in groups.values) {
            // Per UID and RECURRENCE-ID only the best version stays (M7).
            val best = LinkedHashMap<String, Entry>()
            for (entry in group.entries) {
                val current = best[entry.ridKey]
                if (current == null || isBetter(entry, current)) {
                    if (current != null) skipped.add(SkippedItem(SkipReason.OLDER_DUPLICATE, group.uid, null, 1))
                    best[entry.ridKey] = entry
                } else {
                    skipped.add(SkippedItem(SkipReason.OLDER_DUPLICATE, group.uid, null, 1))
                }
            }
            val kept = best.values.sortedBy { it.index }
            val document = build(group, kept, documents)
            val parsed = reader.parse(document, deviceZone, group.uid)
            val first = parsed?.let { firstVisible(it, deviceZone) }
            if (parsed == null || first == null) {
                val reason = when {
                    parsed == null || parsed.masterStart == null -> SkipReason.NO_START
                    reader.isCancelled(parsed.master) -> SkipReason.CANCELLED
                    else -> SkipReason.NO_OCCURRENCE
                }
                skipped.add(SkippedItem(reason, group.uid, parsed?.master?.property("SUMMARY")?.text(), kept.size))
                continue
            }
            val content = reader.content(parsed, first.source, first.time, deviceZone, userAddresses)
            val master = parsed.master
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
                    sequence = master.property("SEQUENCE")?.value?.trim()?.toIntOrNull() ?: 0,
                    dtstamp = Entry.instantOf(master.property("DTSTAMP")).takeIf { it != Instant.MIN },
                    lastModified = Entry.instantOf(master.property("LAST-MODIFIED")).takeIf { it != Instant.MIN },
                ),
            )
        }
        val problem = if (candidates.isEmpty()) ImportProblem.NO_EVENTS else null
        return ImportSplit(candidates, tasks, skipped.sumOfEvents(), problem, skipped)
    }

    private fun List<SkippedItem>.sumOfEvents(): Int = filter { it.reason != SkipReason.TASK_OR_JOURNAL }.sumOf { it.count }

    /** True if [a] is the better version than [b]: higher SEQUENCE, then later DTSTAMP, then later LAST-MODIFIED, then later in the file. */
    private fun isBetter(a: Entry, b: Entry): Boolean =
        when {
            a.sequence != b.sequence -> a.sequence > b.sequence
            a.stamp != b.stamp -> a.stamp.isAfter(b.stamp)
            a.modified != b.modified -> a.modified.isAfter(b.modified)
            else -> a.index > b.index
        }

    /** The first visible occurrence (excluded and cancelled ones do not count), or null. */
    private fun firstVisible(parsed: ParsedEvent, deviceZone: ZoneId): de.lulurobb.nckalender.ical.recur.OccurrenceSpec? {
        if (parsed.isStandaloneOverride) {
            return parsed.standalones.keys.mapNotNull { reader.occurrence(parsed, it, deviceZone) }.minByOrNull { startOf(it.time, deviceZone) }
        }
        val start = parsed.masterStart ?: return null
        val from = reader.seriesStartInstant(parsed, start, deviceZone).minus(Duration.ofDays(400))
        val window = TimeWindow(from, from.plus(Duration.ofDays(366L * 100)))
        return reader.occurrences(parsed, window, deviceZone).occurrences.firstOrNull()
    }

    private fun startOf(time: EventTime, zone: ZoneId): Instant =
        when (time) {
            is EventTime.Timed -> time.start
            is EventTime.AllDay -> time.start.atStartOfDay(zone).toInstant()
        }

    private fun build(group: Group, entries: List<Entry>, all: List<IcsDocument>): IcsDocument {
        val root = IcsComponent("VCALENDAR")
        val header = entries.first().document.root.children.filterIsInstance<IcsProperty>()
            .filter { it.name == "VERSION" || it.name == "PRODID" || it.name == "CALSCALE" }
        if (header.none { it.name == "VERSION" }) root.children.add(IcsProperty("VERSION", value = "2.0"))
        root.children.addAll(header)
        if (header.none { it.name == "PRODID" }) root.children.add(IcsProperty("PRODID", value = "-//NC Kalender//Import//EN"))

        val copies = entries.map { it.event.deepCopy() }
        // A missing or empty UID line is replaced, so the event never has two UIDs.
        if (group.needsUid) copies.forEach { it.setProperty(IcsProperty("UID", value = group.uid)) }
        val added = HashSet<String>()
        for ((index, entry) in entries.withIndex()) {
            for (tzid in referencedTzids(copies[index])) {
                if (!added.add(tzid)) continue
                // The VTIMEZONE of the event's own calendar first, then every other calendar of the file.
                val found = VTimeZoneReader.find(entry.document, tzid) ?: all.firstNotNullOfOrNull { VTimeZoneReader.find(it, tzid) }
                found?.let { root.children.add(it.deepCopy()) }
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
     * The text of the stored object [existingText] after an update from [candidate] (IM-04, 10.1 step 5):
     *
     * - a candidate with a lower SEQUENCE than the stored event, or the same SEQUENCE and an older DTSTAMP, is not
     *   applied: [ReplaceResult.StoredIsNewer] (the preview can say so)
     * - with the same SEQUENCE the user's own `PARTSTAT` (the ATTENDEE lines with one of [userAddresses]) stays as stored
     * - a higher SEQUENCE (an update by the organizer) replaces as it is
     *
     * The events of the file replace the old events of the same UID, at the place of the first one; the local alarms
     * stay if the file has none for that event (matched by RECURRENCE-ID); VTIMEZONEs the object lacks are added; the
     * calendar properties of the stored object stay.
     */
    fun replaceInto(existingText: String, candidate: ImportCandidate, userAddresses: Collection<String>): ReplaceResult {
        val document = try {
            IcsParser.parse(existingText)
        } catch (_: IcsParseException) {
            return ReplaceResult.Unreadable
        }
        val root = document.root
        val old = root.components("VEVENT").filter { it.property("UID")?.text()?.trim() == candidate.uid }
        val storedMaster = old.firstOrNull { it.property("RECURRENCE-ID") == null } ?: old.firstOrNull()
        val storedSequence = storedMaster?.property("SEQUENCE")?.value?.trim()?.toIntOrNull() ?: 0
        val storedStamp = storedMaster?.property("DTSTAMP")?.let { Entry.instantOf(it) }?.takeIf { it != Instant.MIN }
        if (storedMaster != null) {
            if (candidate.sequence < storedSequence) return ReplaceResult.StoredIsNewer
            val stamp = candidate.dtstamp
            if (candidate.sequence == storedSequence && stamp != null && storedStamp != null && stamp.isBefore(storedStamp)) return ReplaceResult.StoredIsNewer
        }
        val sameVersion = storedMaster != null && candidate.sequence == storedSequence

        val index = root.children.indexOfFirst { it === old.firstOrNull() }.let { if (it < 0) root.children.size else it }
        val oldByRid = old.associateBy { it.property("RECURRENCE-ID")?.value?.trim() }
        root.children.removeAll(old.toSet())

        val own = userAddresses.map { Invitations.normalize(it) }.filter { it.isNotEmpty() }.toSet()
        val fresh = candidate.document.events.map { it.deepCopy() }
        for (event in fresh) {
            val stored = oldByRid[event.property("RECURRENCE-ID")?.value?.trim()]
            if (event.components("VALARM").isEmpty()) stored?.components("VALARM")?.forEach { event.children.add(it.deepCopy()) }
            if (sameVersion && stored != null) keepOwnPartstat(event, stored, own)
        }
        var at = minOf(index, root.children.size)
        for (vtimezone in candidate.document.root.components("VTIMEZONE")) {
            val id = vtimezone.property("TZID")?.value?.trim() ?: continue
            if (VTimeZoneReader.find(document, id) == null) root.children.add(at++, vtimezone.deepCopy())
        }
        root.children.addAll(at, fresh)
        return ReplaceResult.Updated(IcsWriter.write(document))
    }

    /** The user's own ATTENDEE lines of [event] get the PARTSTAT they have in the [stored] event (same version of the event). */
    private fun keepOwnPartstat(event: IcsComponent, stored: IcsComponent, own: Set<String>) {
        for (attendee in event.properties("ATTENDEE")) {
            val addresses = listOfNotNull(attendee.value, attendee.paramValue("EMAIL")).map { Invitations.normalize(it) }
            if (addresses.none { it in own }) continue
            val storedLine = stored.properties("ATTENDEE").firstOrNull { line ->
                listOfNotNull(line.value, line.paramValue("EMAIL")).map { Invitations.normalize(it) }.any { it in addresses }
            } ?: continue
            val partstat = storedLine.paramValue("PARTSTAT") ?: continue
            val updated = attendee.withParam(IcsParameter("PARTSTAT", partstat))
            if (updated !== attendee) event.children[event.children.indexOf(attendee)] = updated
        }
    }

    companion object {
        /** Largest input that is read: 10 MB. */
        const val MAX_BYTES = 10_000_000

        /** Largest number of events in one file. */
        const val MAX_EVENTS = 2_000
    }
}
