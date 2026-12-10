package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.alarm.AlarmInfo
import de.lulurobb.nckalender.ical.recur.RecurringEvent
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.value.IcsDateTime

/**
 * The structure of one calendar object as the app sees it (docs/architektur.md 6.4): one UID, one master,
 * the overrides found by their RECURRENCE-ID. Everything points into [document]; nothing is copied, so the editor
 * can change the very nodes found here. Not thread-safe (the text tree is mutable, see `IcsNode`).
 *
 * @param uid the UID shared by the events used here (empty if the events have none)
 * @param master the VEVENT without RECURRENCE-ID. If the object has none (an invitation to one single instance
 * of a series), the first override takes its place and the object counts as a single event ([isStandaloneOverride]).
 * @param masterStart the parsed DTSTART of [master], null if missing or unreadable (then the event cannot be shown)
 * @param overrides all VEVENTs with RECURRENCE-ID by `recurrenceKey` (6.5 step 7), cancelled ones included (they are
 * hidden, see [EventContent.isCancelled]); `RANGE=THISANDFUTURE` ones are in here too, keyed by their own RECURRENCE-ID
 * @param rangeOverrides the overrides with `RANGE=THISANDFUTURE` (6.5 step 6), a subset of [overrides]
 * @param alarms the alarms of the master (6.9)
 * @param standalones for an object without master: every RECURRENCE-ID event as a single occurrence, by key. One event
 * has the key "" (single event); several (an invitation to several instances of a series) are keyed by their own
 * RECURRENCE-ID in the form of their own DTSTART. Empty if there is a master.
 * @param otherEvents VEVENTs of the document that are not used: another UID, a second master, a duplicate
 * RECURRENCE-ID, an unreadable RECURRENCE-ID. They stay in the text.
 */
class ParsedEvent(
    val document: IcsDocument,
    val uid: String,
    val master: IcsComponent,
    val masterStart: IcsDateTime?,
    val overrides: Map<String, IcsComponent>,
    val rangeOverrides: List<IcsComponent>,
    val alarms: List<AlarmInfo>,
    val otherEvents: List<IcsComponent>,
    val isStandaloneOverride: Boolean,
    val standalones: Map<String, IcsComponent> = emptyMap(),
) {
    /** The input of the recurrence expander for this object. */
    fun recurringEvent(): RecurringEvent = RecurringEvent(document, master, overrides.values.toList())
}
