package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import java.time.LocalDate
import java.time.ZoneId

/** A block of the time axis: [occurrence] in day column [column] with its lane. */
data class GridEvent(val occurrence: Occurrence, val column: Int, val placement: LanePlacement) {
    val ref get() = occurrence.ref
}

/** A bar of the all-day strip. */
data class GridBar(val occurrence: Occurrence, val placement: BarPlacement) {
    val ref get() = occurrence.ref
}

/**
 * Layout of work week and week without any pixel (AN-10, AN-12): blocks per day column from [LaneLayout] and
 * the all-day strip from [AllDayPacking]. The UI computes it off the main thread and hands it to [GridGeometry].
 */
data class WeekGridLayout(
    val days: List<LocalDate>,
    val events: List<GridEvent>,
    val bars: List<GridBar>,
    val barRows: Int,
) {
    companion object {

        /**
         * Splits [occurrences] into all-day bars and blocks (6.8: all-day or multi-day are bars, events with
         * times inside one day are blocks) and lays both out for the visible [days]. [minVisualMinutes] comes
         * from [LaneLayout.minVisualMinutes] for the current hour height.
         *
         * [overrides] replaces the time of single occurrences before the layout, so the blocks stand where a
         * pending change puts them: after a gesture released a moved event (`ActiveSelection.Event.pendingTime`)
         * and as optimistic state after a commit until the database emits the saved event.
         */
        fun build(
            days: List<LocalDate>,
            occurrences: List<Occurrence>,
            zone: ZoneId,
            minVisualMinutes: Int,
            overrides: Map<OccurrenceRef, EventTime> = emptyMap(),
        ): WeekGridLayout {
            val effective = if (overrides.isEmpty()) occurrences else occurrences.map { occ -> overrides[occ.ref]?.let { occ.copy(time = it) } ?: occ }
            val byRef = effective.associateBy { it.ref }
            val barInputs = ArrayList<BarInput>()
            val laneInputs = days.map { ArrayList<LaneInput>() }
            for (occ in effective) {
                val span = EventSpan.of(occ.time, zone)
                if (span.isBar) {
                    val startMinute = (occ.time as? EventTime.Timed)?.let { EventSpan.minutesOn(it, span.firstDay, zone).start } ?: 0
                    barInputs += BarInput(occ.ref, span.firstDay, span.lastDay, startMinute = startMinute)
                } else {
                    val column = days.indexOf(span.firstDay)
                    val time = occ.time as? EventTime.Timed ?: continue
                    if (column < 0) continue
                    val minutes = EventSpan.minutesOn(time, span.firstDay, zone)
                    laneInputs[column] += LaneInput(occ.ref, minutes.start, minutes.end)
                }
            }
            val events = laneInputs.flatMapIndexed { column, inputs ->
                LaneLayout.assign(inputs, minVisualMinutes).map { GridEvent(byRef.getValue(it.ref), column, it) }
            }
            val packed = AllDayPacking.pack(barInputs, days)
            val bars = packed.placements.map { GridBar(byRef.getValue(it.ref), it) }
            return WeekGridLayout(days, events, bars, packed.rowCount)
        }
    }
}
