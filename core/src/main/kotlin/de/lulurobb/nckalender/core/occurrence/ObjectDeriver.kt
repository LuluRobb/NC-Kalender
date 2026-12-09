package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.Invitations
import de.lulurobb.nckalender.ical.event.ParsedEvent
import de.lulurobb.nckalender.ical.recur.Expansion
import de.lulurobb.nckalender.ical.recur.OccurrenceSpec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.TimeWindow
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Summary, location and description of an object (5.1); the columns every component kind has. */
internal class TextColumns(val summary: String?, val location: String?, val description: String?)

/** The event specific derived columns (5.1): only VEVENT objects have them. */
internal class EventColumns(val isRecurring: Boolean, val isInvitation: Boolean, val firstStartUtc: Long?, val lastEndUtc: Long?)

/**
 * What was read from the raw text of an object: its main component, the derived columns and, for an event, the structure
 * and the occurrences that get rows ([specs]).
 *
 * @property event null for an object that is not a VEVENT: its event specific columns are left as they are (m7).
 * @property incomplete the expander reported `truncated`, `timedOut` or `invalidRule`, or something went wrong while the
 * event was read: rows may be missing (see `calendar_object.occurrences_incomplete`).
 */
internal class ObjectReading(
    val component: ComponentType,
    val text: TextColumns,
    val event: EventColumns?,
    val parsed: ParsedEvent?,
    val specs: List<OccurrenceSpec>,
    val incomplete: Boolean,
)

/**
 * Reads the raw text of an object: the derived columns of `calendar_object` (summary, location, description, recurring,
 * invitation, first start, last end) and the occurrences that get rows. The materializer runs it inside the write
 * transaction, so these columns always match the text, whatever the caller passed in (SY-03, 5.1).
 *
 * The occurrences are expanded once and serve both, the rows and the first start and last end:
 *
 * - a single event or standalone overrides: all occurrences (the range [WIDE]), all of them get rows;
 * - a finite series (every RRULE has COUNT or UNTIL, or only RDATEs): one expansion over [WIDE]; the rows are those that
 *   overlap the window, first and last come from all of them. Above the expander's cap of occurrences the rows come from a
 *   second expansion over the window and the last end is null;
 * - an endless series: the expansion over the window gives the rows; the first start is the first of them if the window
 *   reaches back to the series start, else a bounded search near the start (three growing probe windows). The last end is
 *   null.
 *
 * The first start and last end are null if the event has no occurrence (cancelled master, no readable start, nothing
 * matches). Never throws for content problems that the reader handles; the caller guards against the rest (m14).
 */
internal class ObjectDeriver(private val reader: EventReader) {

    fun read(document: IcsDocument, zone: ZoneId, window: TimeWindow, userAddresses: Collection<String>): ObjectReading {
        val root = document.root
        val component = componentOf(document)
        if (component != ComponentType.VEVENT) {
            val first = root.components(component.name).firstOrNull()
            return ObjectReading(component, TextColumns(first?.text("SUMMARY"), first?.nonEmptyText("LOCATION"), first?.nonEmptyText("DESCRIPTION")), null, null, emptyList(), false)
        }
        var failed = false
        val parsed = try {
            reader.parse(document, zone)
        } catch (_: Exception) {
            failed = true
            null
        }
        val source = parsed?.master ?: document.events.first()
        val text = TextColumns(source.text("SUMMARY"), source.nonEmptyText("LOCATION"), source.nonEmptyText("DESCRIPTION"))
        val recurring = parsed != null && RecurrenceCodec.isRecurring(parsed.master)
        val invitation = Invitations.isInvitation(source, userAddresses)
        if (parsed == null) {
            return ObjectReading(component, text, EventColumns(recurring, invitation, null, null), null, emptyList(), failed)
        }
        val found = occurrencesOf(parsed, recurring, zone, window)
        val columns = EventColumns(recurring, invitation, found.first, found.last)
        return ObjectReading(component, text, columns, parsed, found.specs, found.incomplete)
    }

    private class Found(val specs: List<OccurrenceSpec>, val first: Long?, val last: Long?, val incomplete: Boolean)

    private fun occurrencesOf(parsed: ParsedEvent, recurring: Boolean, zone: ZoneId, window: TimeWindow): Found {
        // A cancelled master hides the whole series, also an override that was confirmed later (6.4). Standalone
        // overrides have no master: the reader drops the cancelled ones itself.
        if (!parsed.isStandaloneOverride && reader.isCancelled(parsed.master)) return Found(emptyList(), null, null, false)
        if (!recurring) {
            val all = reader.occurrences(parsed, WIDE, zone)
            return Found(all.occurrences, firstOf(all.occurrences, zone), lastOf(all.occurrences, zone), incomplete(all))
        }
        if (!isEndless(parsed)) {
            val all = reader.occurrences(parsed, WIDE, zone)
            if (!all.truncated && !all.timedOut) {
                val rows = all.occurrences.filter { it.time.overlaps(window, zone) }
                return Found(rows, firstOf(all.occurrences, zone), lastOf(all.occurrences, zone), all.invalidRule)
            }
            // More occurrences than the expander delivers in one go: the first ones are the earliest, the rows come
            // from the window, the last end is not known.
            val inWindow = reader.occurrences(parsed, window, zone)
            return Found(inWindow.occurrences, firstOf(all.occurrences, zone), null, incomplete(inWindow) || all.invalidRule)
        }
        val inWindow = reader.occurrences(parsed, window, zone)
        return Found(inWindow.occurrences, firstOfEndless(parsed, zone, window, inWindow.occurrences), null, incomplete(inWindow))
    }

    private fun incomplete(expansion: Expansion): Boolean = expansion.truncated || expansion.timedOut || expansion.invalidRule

    private fun firstOf(specs: List<OccurrenceSpec>, zone: ZoneId): Long? = specs.minOfOrNull { it.time.startInstant(zone).toEpochMilli() }

    private fun lastOf(specs: List<OccurrenceSpec>, zone: ZoneId): Long? = specs.maxOfOrNull { it.time.endInstant(zone).toEpochMilli() }

    /** An endless series is recognised by its rule (an RRULE without COUNT and UNTIL) without iterating it. */
    private fun isEndless(parsed: ParsedEvent): Boolean =
        parsed.master.properties("RRULE").any { rule ->
            val text = rule.value.uppercase()
            !text.contains("COUNT=") && !text.contains("UNTIL=")
        }

    /**
     * The first start of an endless series. If the window starts before the series, the first occurrence in the window is
     * the first one. Otherwise a bounded search near the start of the series: three probe windows (14 days, 400 days, 50
     * years after the start); the first probe that finds an occurrence wins. The first occurrence can be later than the
     * start (an excluded date, a rule that does not match the start day), so a fixed small window is not enough.
     */
    private fun firstOfEndless(parsed: ParsedEvent, zone: ZoneId, window: TimeWindow, inWindow: List<OccurrenceSpec>): Long? {
        val start = parsed.masterStart ?: return firstOf(inWindow, zone)
        val approx = approximateStart(start)
        if (inWindow.isNotEmpty() && !approx.minusSeconds(MAX_ZONE_SKEW_SECONDS).isBefore(window.start)) return firstOf(inWindow, zone)
        for (days in PROBE_DAYS) {
            val probe = TimeWindow(approx.minusSeconds(2 * DAY_SECONDS), approx.plusSeconds(days * DAY_SECONDS))
            val found = try {
                reader.occurrences(parsed, probe, zone).occurrences
            } catch (_: Exception) {
                return firstOf(inWindow, zone)
            }
            if (found.isNotEmpty()) return firstOf(found, zone)
        }
        return firstOf(inWindow, zone)
    }

    /** The start as if its local time were UTC: off by at most 14 hours, enough to bound a search window. */
    private fun approximateStart(value: IcsDateTime): Instant =
        when (value) {
            is IcsDateTime.Date -> value.date.atStartOfDay(ZoneOffset.UTC).toInstant()
            is IcsDateTime.Floating -> value.dateTime.toInstant(ZoneOffset.UTC)
            is IcsDateTime.Utc -> value.instant
            is IcsDateTime.Zoned -> value.dateTime.toInstant(ZoneOffset.UTC)
        }

    private fun IcsComponent.text(name: String): String? = property(name)?.text()

    private fun IcsComponent.nonEmptyText(name: String): String? = property(name)?.text()?.takeIf { it.isNotEmpty() }

    companion object {
        private const val DAY_SECONDS = 86_400L
        private const val MAX_ZONE_SKEW_SECONDS = 14 * 3_600L
        private val PROBE_DAYS = longArrayOf(14, 400, 50 * 366L)

        /** Practically unbounded range for events without an endless rule (year 1 to 9998). */
        val WIDE: TimeWindow = TimeWindow(
            LocalDate.of(1, 1, 2).atStartOfDay(ZoneOffset.UTC).toInstant(),
            LocalDate.of(9998, 12, 30).atStartOfDay(ZoneOffset.UTC).toInstant(),
        )
    }
}

/** The main component of an object: the first kind found in the order VEVENT, VTODO, VJOURNAL, else [ComponentType.OTHER] (5.2). */
fun componentOf(document: IcsDocument): ComponentType {
    val root = document.root
    return when {
        root.components("VEVENT").isNotEmpty() -> ComponentType.VEVENT
        root.components("VTODO").isNotEmpty() -> ComponentType.VTODO
        root.components("VJOURNAL").isNotEmpty() -> ComponentType.VJOURNAL
        else -> ComponentType.OTHER
    }
}

/** Start of an occurrence as an instant; all-day values start at midnight in [zone]. */
internal fun EventTime.startInstant(zone: ZoneId): Instant =
    when (this) {
        is EventTime.AllDay -> start.atStartOfDay(zone).toInstant()
        is EventTime.Timed -> start
    }

/** Exclusive end of an occurrence as an instant; all-day values end at midnight after the last day in [zone]. */
internal fun EventTime.endInstant(zone: ZoneId): Instant =
    when (this) {
        is EventTime.AllDay -> endInclusive.plusDays(1).atStartOfDay(zone).toInstant()
        is EventTime.Timed -> end
    }

/** The overlap rule of the expander (6.5): a zero-length occurrence counts at its start; all-day values are placed in [zone]. */
internal fun EventTime.overlaps(window: TimeWindow, zone: ZoneId): Boolean {
    val start = startInstant(zone)
    val end = endInstant(zone)
    return if (end == start) !start.isBefore(window.start) && start.isBefore(window.end) else start.isBefore(window.end) && end.isAfter(window.start)
}
