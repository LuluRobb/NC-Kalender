package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.RecurrenceExpander
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.SeriesScope
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Deleting from a series and the scopes it offers (TE-11, WH-05, WH-06, docs/architektur.md 6.7). Changing is
 * [EventEditor]; both use the same rules for the first occurrence and for the end of a series.
 *
 * | scope | single event | series |
 * |---|---|---|
 * | THIS | the whole object | `EXDATE` in the form of the start, an override of this occurrence is removed |
 * | THIS_AND_FOLLOWING | the whole object | the old series gets `UNTIL` (table of 6.7), COUNT is removed, RDATE, EXDATE and overrides from the occurrence on are removed; on the first occurrence the whole object |
 * | ALL | the whole object | the whole object |
 *
 * `UNTIL` by the form of DTSTART: zoned or UTC: the start of the occurrence in UTC minus one second with `Z`;
 * floating: the start minus one second without `Z`; all-day: the day before as DATE.
 *
 * @param newUid not used by deleting; kept so both editors are built the same way
 */
class SeriesEditor(
    private val resolver: TimeZoneResolver,
    expander: RecurrenceExpander = LibRecurExpander(resolver),
    private val newUid: () -> String = { UUID.randomUUID().toString() },
    private val nanoClock: () -> Long = System::nanoTime,
) {
    private val reader = EventReader(resolver, expander)

    /**
     * Deletes [recurrenceKey] with [scope] from the stored object [ics]. The result is [EditResult.DeleteObject] if the
     * object must go away, [EditResult.Changed] with the new text of the object, or a typed rejection
     * (`NOT_FOUND` for an unknown or cancelled occurrence). Delete rights and invitations are the caller's check.
     */
    fun delete(ics: String, recurrenceKey: String, scope: SeriesScope, now: Instant, deviceZone: ZoneId): EditResult {
        val engine = openEngine(resolver, reader, newUid, ics, deviceZone, now, nanoClock) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
        return try {
            val parsed = engine.parsed
            val spec = reader.occurrence(parsed, recurrenceKey, deviceZone) ?: return EditResult.Rejected(ChangeRejection.NOT_FOUND)
            val recurring = RecurrenceCodec.isRecurring(parsed.master) && !parsed.isStandaloneOverride
            if (!recurring || scope == SeriesScope.ALL) return EditResult.DeleteObject
            val master = parsed.master
            when (scope) {
                SeriesScope.THIS -> {
                    val key = spec.recurrenceKey
                    master.addProperty(engine.masterFrame.valueOf(engine.keyLocal(key)).toProperty("EXDATE"))
                    parsed.overrides[key]?.let { parsed.document.root.children.remove(it) }
                    engine.touch(master, bumpSequence = true)
                }
                else -> {
                    if (engine.isFirstOccurrence(spec)) return EditResult.DeleteObject
                    val chosen = engine.keyLocal(spec.recurrenceKey)
                    for (rule in master.properties("RRULE")) engine.replaceNode(master, rule, rule.replaced(rule.params, engine.truncatedRule(rule.value, chosen)))
                    engine.pruneFrom(master, chosen)
                    engine.touch(master, bumpSequence = true)
                }
            }
            val text = engine.text()
            // Deleting the last remaining occurrence leaves nothing to show: the object goes (TE-11).
            if (nothingLeft(text, deviceZone)) EditResult.DeleteObject else EditResult.Changed(text)
        } catch (refused: EditEngine.Refused) {
            EditResult.Rejected(refused.reason)
        }
    }

    private fun nothingLeft(text: String, deviceZone: ZoneId): Boolean {
        val parsed = reader.parse(de.lulurobb.nckalender.ical.text.IcsParser.parse(text), deviceZone) ?: return true
        val start = parsed.masterStart ?: return true
        val from = reader.seriesStartInstant(parsed, start, deviceZone).minus(java.time.Duration.ofDays(400))
        val window = de.lulurobb.nckalender.ical.recur.TimeWindow(from, from.plus(java.time.Duration.ofDays(366L * 300)))
        return reader.occurrences(parsed, window, deviceZone).occurrences.isEmpty()
    }

    /**
     * The scopes the question to the user offers for this occurrence (WH-05, 14.1 Nr. 13). A single event has only ALL.
     * If the change shifts the start by days ([dayShift]) and the rule is one the form cannot show, ALL is not offered
     * (the weekdays of such a rule cannot follow), and neither is THIS_AND_FOLLOWING, which writes the moved start to a
     * new series with the same rule. Empty if the occurrence does not exist.
     *
     * @param recurrenceUnchanged false if the user sets the recurrence anew in the same change: then the rule of the
     * form is replaced and a day shift is no problem (WH-07). `apply` rejects exactly what this does not offer.
     */
    fun allowedScopes(ics: String, recurrenceKey: String, dayShift: Boolean, deviceZone: ZoneId, recurrenceUnchanged: Boolean = true): Set<SeriesScope> {
        val engine = openEngine(resolver, reader, newUid, ics, deviceZone, Instant.EPOCH, nanoClock) ?: return emptySet()
        val parsed = engine.parsed
        val spec = reader.occurrence(parsed, recurrenceKey, deviceZone) ?: return emptySet()
        val recurring = RecurrenceCodec.isRecurring(parsed.master) && !parsed.isStandaloneOverride
        if (!recurring) return setOf(SeriesScope.ALL)
        val scopes = linkedSetOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING, SeriesScope.ALL)
        val start = parsed.masterStart?.let { engine.currentSeriesStart(parsed.master) }
        val custom = RecurrenceCodec.read(parsed.master, start) is RecurrenceInfo.Custom
        if (dayShift && custom && recurrenceUnchanged) {
            // ALL and a split both put the new start off the days of a rule the form cannot move.
            scopes.remove(SeriesScope.ALL)
            scopes.remove(SeriesScope.THIS_AND_FOLLOWING)
        }
        return scopes
    }
}
