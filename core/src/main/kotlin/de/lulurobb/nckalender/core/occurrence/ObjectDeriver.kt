package de.lulurobb.nckalender.core.occurrence

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.event.Invitations
import de.lulurobb.nckalender.ical.event.ParsedEvent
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

/** What was read from the raw text of an object: its main component, the derived columns (5.1) and, for an event, the structure. */
internal class ObjectReading(val component: ComponentType, val derived: ObjectDerived, val parsed: ParsedEvent?)

/**
 * Computes the derived columns of `calendar_object` (summary, location, description, recurring, invitation, first start,
 * last end) from the raw text. The materializer runs it inside the write transaction, so these columns always match the
 * text, whatever the caller passed in (SY-03, 5.1). Never throws for content problems: what cannot be read stays null.
 */
internal class ObjectDeriver(private val reader: EventReader) {

    fun read(document: IcsDocument, zone: ZoneId, userAddresses: Collection<String>): ObjectReading {
        val root = document.root
        val component = componentOf(document)
        if (component != ComponentType.VEVENT) {
            val first = root.components(component.name).firstOrNull()
            return ObjectReading(component, ObjectDerived(summary = first?.text("SUMMARY"), location = first?.nonEmptyText("LOCATION"), description = first?.nonEmptyText("DESCRIPTION")), null)
        }
        val parsed = try {
            reader.parse(document, zone)
        } catch (_: Exception) {
            null
        }
        val source = parsed?.master ?: document.events.first()
        val recurring = parsed != null && RecurrenceCodec.isRecurring(parsed.master)
        val (first, last) = parsed?.let { span(it, zone) } ?: (null to null)
        val derived = ObjectDerived(
            summary = source.text("SUMMARY"),
            location = source.nonEmptyText("LOCATION"),
            description = source.nonEmptyText("DESCRIPTION"),
            isRecurring = recurring,
            isInvitation = Invitations.isInvitation(source, userAddresses),
            firstStartUtc = first,
            lastEndUtc = last,
        )
        return ObjectReading(component, derived, parsed)
    }

    /**
     * First start and last end in epoch milliseconds. The last end is null for an endless series, for a series with more
     * than the expander's cap of occurrences, and when nothing can be placed. An endless series is recognised by its
     * rule (no COUNT and no UNTIL) without iterating it.
     */
    private fun span(parsed: ParsedEvent, zone: ZoneId): Pair<Long?, Long?> {
        val start = parsed.masterStart ?: return null to null
        val endless = parsed.master.properties("RRULE").any { rule ->
            val text = rule.value.uppercase()
            !text.contains("COUNT=") && !text.contains("UNTIL=")
        }
        val range = if (endless) {
            val approx = approximateStart(start)
            TimeWindow(approx.minusSeconds(2 * DAY_SECONDS), approx.plusSeconds(3 * DAY_SECONDS))
        } else {
            WIDE
        }
        val expansion = try {
            reader.occurrences(parsed, range, zone)
        } catch (_: Exception) {
            return null to null
        }
        if (expansion.occurrences.isEmpty()) return null to null
        val first = expansion.occurrences.minOf { it.time.startInstant(zone) }
        val last = if (endless || expansion.truncated) null else expansion.occurrences.maxOf { it.time.endInstant(zone) }
        return first.toEpochMilli() to last?.toEpochMilli()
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
