package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Shared setup for the editor tests: fixed clock, fixed UID, zone always explicit. */
object EditorTestSupport {
    val berlin: ZoneId = Cal.berlin
    val now: Instant = Instant.parse("2026-12-09T10:15:30Z")
    const val NEW_UID = "99999999-aaaa-4bbb-8ccc-dddddddddddd"
    val reader = EventReader(Cal.resolver)
    val editor = EventEditor(Cal.resolver, newUid = { NEW_UID })
    val series = SeriesEditor(Cal.resolver, newUid = { NEW_UID })

    fun utc(text: String): Instant = Instant.parse(text)

    fun timed(start: String, end: String, zone: String? = "Europe/Berlin") = EventTime.Timed(Instant.parse(start), Instant.parse(end), zone)

    fun day(start: String, endInclusive: String = start) = EventTime.AllDay(LocalDate.parse(start), LocalDate.parse(endInclusive))

    /** The form values the UI would hold for this occurrence (read from the stored text). */
    fun fieldsOf(ics: String, key: String = "", userAddresses: List<String> = emptyList()): EventFields {
        val parsed = reader.parse(IcsParser.parse(ics), berlin)!!
        val spec = reader.occurrence(parsed, key, berlin)!!
        val content = reader.content(parsed, spec.source, spec.time, berlin, userAddresses)
        return EventFields(content.title, content.time, CalendarId(1), content.description, content.location, content.reminders, RecurrenceChoice.Unchanged, content.color, content.visibility)
    }

    /** The physical lines of the text, a folded line with its continuation lines as one entry (so byte equality is kept). */
    fun groups(text: String): List<String> {
        val result = ArrayList<String>()
        for (line in IcsWriter.write(IcsParser.parse(text)).removeSuffix("\r\n").split("\r\n")) {
            if (line.startsWith(" ") && result.isNotEmpty()) result[result.size - 1] = result.last() + "\u0001" + line else result.add(line)
        }
        return result
    }

    /** Lines that are only in [before] and only in [after] (multiset difference), each a whole folded line. */
    fun diff(before: String, after: String): Pair<List<String>, List<String>> {
        val b = groups(before).toMutableList()
        val a = groups(after).toMutableList()
        for (line in groups(after)) b.remove(line)
        for (line in groups(before)) a.remove(line)
        return b to a
    }

    /** Asserts that only lines starting with one of the prefixes were removed or added: everything else is byte-equal. */
    fun assertOnlyTouched(before: String, after: String, vararg prefixes: String) {
        val (removed, added) = diff(before, after)
        for (line in removed + added) {
            assertTrue(prefixes.any { line.startsWith(it) }, "unexpected change: $line (allowed: ${prefixes.toList()})")
        }
        // Untouched lines also keep their order: they are a subsequence of the new text.
        val kept = groups(before).toMutableList()
        for (line in removed) kept.remove(line)
        val afterGroups = groups(after)
        var at = 0
        for (line in kept) {
            // A line that also occurs among the changed ones may be the other copy of a duplicate: not checked.
            if (line in removed || line in added) continue
            val found = afterGroups.drop(at).indexOf(line)
            assertTrue(found >= 0, "an untouched line moved or vanished: $line")
            at += found + 1
        }
    }

    fun changed(result: EditResult): String {
        assertTrue(result is EditResult.Changed, "expected Changed but was $result")
        return result.text
    }

    /** Keys of the visible occurrences of a stored text. */
    fun keys(ics: String): List<String> {
        val parsed = reader.parse(IcsParser.parse(ics), berlin)!!
        return reader.occurrences(parsed, Cal.wide, berlin).occurrences.map { it.recurrenceKey }
    }

    fun starts(ics: String): List<Instant> {
        val parsed = reader.parse(IcsParser.parse(ics), berlin)!!
        return reader.occurrences(parsed, Cal.wide, berlin).occurrences.map { (it.time as EventTime.Timed).start }
    }

    fun titleOf(ics: String, key: String): String? {
        val parsed = reader.parse(IcsParser.parse(ics), berlin)!!
        val spec = reader.occurrence(parsed, key, berlin) ?: return null
        return reader.content(parsed, spec.source, spec.time, berlin, emptyList()).title
    }

    /** All lines of the text without the lines of a VTIMEZONE (which has DTSTART and RRULE lines of its own). */
    private fun eventLines(text: String): List<String> {
        var inZone = false
        val result = ArrayList<String>()
        for (line in IcsWriter.write(IcsParser.parse(text)).split("\r\n")) {
            if (line == "BEGIN:VTIMEZONE") inZone = true
            if (!inZone) result.add(line)
            if (line == "END:VTIMEZONE") inZone = false
        }
        return result
    }

    /** The first line outside of VTIMEZONEs that starts with [prefix]. */
    fun line(text: String, prefix: String): String? = eventLines(text).firstOrNull { it.startsWith(prefix) }

    fun lines(text: String, prefix: String): List<String> = eventLines(text).filter { it.startsWith(prefix) }

    /** Lines anywhere, VTIMEZONE included. */
    fun rawLines(text: String, prefix: String): List<String> = IcsWriter.write(IcsParser.parse(text)).split("\r\n").filter { it.startsWith(prefix) }

    fun assertSame(expected: Any?, actual: Any?, message: String? = null) = assertEquals(expected, actual, message)

    @Suppress("unused")
    val wide: TimeWindow = Cal.wide
}
