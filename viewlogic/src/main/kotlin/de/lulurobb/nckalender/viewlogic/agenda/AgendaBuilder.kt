package de.lulurobb.nckalender.viewlogic.agenda

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The day list (AN-05, AN-19, 9.8). */
object AgendaBuilder {

    private class Entry(val occurrence: Occurrence, val span: EventSpan, val start: Instant, val end: Instant)

    /**
     * Builds the list of [day] from [occurrences] (events that do not touch the day are ignored).
     *
     * 1. All-day and multi-day events first: longer first, then start, then title. Time column "Ganztägig", or
     *    start over "Beginn" on the first day and end over "Ende" on the last day of a multi-day event with times.
     * 2. A [AgendaItem.Separator] only when both kinds exist.
     * 3. Events with times by start, end, title.
     * 4. The [AgendaItem.NowMarker] only on today and only if there are events with times: before the first
     *    event that starts after [now], else after the last one.
     *
     * Titles are compared with German collation. Overlapping events are plain consecutive rows (AN-10).
     */
    fun build(day: LocalDate, occurrences: List<Occurrence>, now: Instant, zone: ZoneId): AgendaModel {
        val collator = Collator.getInstance(Locale.GERMAN)
        val entries = occurrences.mapNotNull { occ ->
            val span = EventSpan.of(occ.time, zone)
            if (span.touches(day)) Entry(occ, span, EventSpan.startInstant(occ.time, zone), EventSpan.endInstant(occ.time, zone)) else null
        }
        val byTitleThenRef = Comparator<Entry> { a, b ->
            val c = collator.compare(a.occurrence.title, b.occurrence.title)
            if (c != 0) c else compareRef(a, b)
        }
        val bars = entries.filter { it.span.isBar }.sortedWith(
            compareByDescending<Entry> { it.span.dayCount }.thenBy { it.start }.then(byTitleThenRef),
        )
        val timed = entries.filter { !it.span.isBar }.sortedWith(
            compareBy<Entry> { it.start }.thenBy { it.end }.then(byTitleThenRef),
        )

        val items = ArrayList<AgendaItem>()
        bars.forEach { items += AgendaItem.Row(row(it, day, now, zone)) }
        if (bars.isNotEmpty() && timed.isNotEmpty()) items += AgendaItem.Separator
        val markerAt = if (now.atZone(zone).toLocalDate() == day && timed.isNotEmpty()) {
            timed.indexOfFirst { it.start.isAfter(now) }.let { if (it < 0) timed.size else it }
        } else {
            -1
        }
        timed.forEachIndexed { index, entry ->
            if (index == markerAt) items += marker(now, zone)
            items += AgendaItem.Row(row(entry, day, now, zone))
        }
        if (markerAt == timed.size) items += marker(now, zone)
        return AgendaModel(items)
    }

    private fun marker(now: Instant, zone: ZoneId) = AgendaItem.NowMarker(now.atZone(zone).toLocalTime().truncatedTo(ChronoUnit.MINUTES))

    private fun compareRef(a: Entry, b: Entry): Int {
        val c = a.occurrence.ref.objectId.value.compareTo(b.occurrence.ref.objectId.value)
        return if (c != 0) c else a.occurrence.ref.recurrenceKey.compareTo(b.occurrence.ref.recurrenceKey)
    }

    private fun row(entry: Entry, day: LocalDate, now: Instant, zone: ZoneId): AgendaRow {
        val occ = entry.occurrence
        val multi = entry.span.lastDay.isAfter(entry.span.firstDay)
        val time = occ.time
        val agendaTime: AgendaTime
        var spanText: AgendaSpanText? = null
        when (time) {
            is EventTime.AllDay -> {
                agendaTime = AgendaTime.AllDay
                if (multi) spanText = AgendaSpanText.Days(entry.span.firstDay, entry.span.lastDay)
            }
            is EventTime.Timed -> {
                val start = time.start.atZone(zone)
                val end = time.end.atZone(zone)
                val startTime = start.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
                val endTime = end.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
                // An end exactly at 0:00 of a later day ends the previous day at 24:00 (6.8).
                val atMidnight = endTime == LocalTime.MIDNIGHT && time.end.isAfter(time.start)
                agendaTime = when {
                    !multi -> AgendaTime.Range(startTime, endTime, endsAtMidnight = atMidnight)
                    day == entry.span.firstDay -> AgendaTime.StartOnly(startTime)
                    day == entry.span.lastDay -> AgendaTime.EndOnly(endTime, endsAtMidnight = atMidnight)
                    else -> AgendaTime.AllDay
                }
                if (multi) spanText = AgendaSpanText.DateTimes(start.toLocalDateTime(), end.toLocalDateTime())
            }
        }
        return AgendaRow(
            ref = occ.ref,
            calendarId = occ.calendarId,
            title = occ.title,
            color = occ.color,
            time = agendaTime,
            spanText = spanText,
            location = occ.location?.takeIf { it.isNotBlank() },
            isPast = !entry.end.isAfter(now),
            hasConflict = occ.hasConflict,
            readOnly = occ.readOnly,
        )
    }
}
