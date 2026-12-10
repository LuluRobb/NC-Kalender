package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParameter
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.text.IcsProperty
import de.lulurobb.nckalender.ical.text.IcsWriter
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeStatus
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Reading and changing `ATTENDEE` and `ORGANIZER` lines (TN-01 to TN-04, TE-13, docs/prototyp-ergebnisse.md 9.8).
 *
 * The server does the scheduling (implicit scheduling of sabre in Nextcloud): it mails new attendees, sends a CANCEL to removed ones and a
 * REPLY to the organizer when an attendee changes its `PARTSTAT`. The app only writes the lines:
 *
 * - attendees are compared by address ([Attendee.key], also the `EMAIL` parameter); a line that stays is never rewritten, a removed one is
 *   deleted, a new one is appended as `ATTENDEE;CN=..;CUTYPE=INDIVIDUAL;PARTSTAT=NEEDS-ACTION;ROLE=REQ-PARTICIPANT;RSVP=TRUE:mailto:..`
 *   (the form the Nextcloud web calendar writes)
 * - the first attendee of an event without organizer brings the `ORGANIZER` of the user (TN-01); without attendees an organizer that is the
 *   user is removed again, so the event is a plain event (the server still sees the old organizer and cancels the removed attendees)
 * - an answer (TN-03) sets the `PARTSTAT` of the user's own lines and nothing else of them (`RSVP`, `SCHEDULE-STATUS` and X- parameters stay)
 *
 * Stateless, safe to share between threads.
 */
object AttendeeLines {

    /** The addresses of a line: its value and its `EMAIL` parameter, in the comparison form. */
    fun keysOf(property: IcsProperty): List<String> =
        listOfNotNull(property.value, property.paramValue("EMAIL")).map { Attendee.keyOf(it) }.filter { it.isNotEmpty() }

    /** The attendees of [event]; if it has neither attendees nor organizer, the ones of [fallback] (an override that inherits them). */
    fun attendees(event: IcsComponent, userAddresses: Collection<String>, fallback: IcsComponent? = null): List<Attendee> {
        val own = ownKeys(userAddresses)
        val lines = linesOf(event, fallback, "ATTENDEE")
        return lines.map { line -> toAttendee(line, own, AttendeeStatus.fromIcs(line.paramValue("PARTSTAT"))) }
    }

    /** The organizer of [event] (or of [fallback] as for [attendees]); its status is the one of its own attendee line, else accepted. */
    fun organizer(event: IcsComponent, userAddresses: Collection<String>, fallback: IcsComponent? = null): Attendee? {
        val own = ownKeys(userAddresses)
        val line = linesOf(event, fallback, "ORGANIZER").firstOrNull() ?: return null
        val keys = keysOf(line).toSet()
        if (keys.isEmpty()) return null
        val asAttendee = linesOf(event, fallback, "ATTENDEE").firstOrNull { attendee -> keysOf(attendee).any { it in keys } }
        val status = asAttendee?.let { AttendeeStatus.fromIcs(it.paramValue("PARTSTAT")) } ?: AttendeeStatus.ACCEPTED
        return toAttendee(line, own, status).copy(isOrganizer = true)
    }

    /** The status of the user's own attendee line in [event] (or [fallback]), null if the user is not an attendee. */
    fun ownStatus(event: IcsComponent, userAddresses: Collection<String>, fallback: IcsComponent? = null): AttendeeStatus? =
        attendees(event, userAddresses, fallback).firstOrNull { it.isUser }?.status

    /**
     * Applies the attendees of the form to [target]: [old] is what the user saw, [new] what the form hands back. Returns true if a line
     * changed. [organizer] is written as `ORGANIZER` when the target has none and attendees are left; a target without attendees loses an
     * organizer that is one of [userAddresses].
     */
    fun apply(
        target: IcsComponent,
        old: List<Attendee>,
        new: List<Attendee>,
        organizer: Attendee?,
        userAddresses: Collection<String>,
        inheritFrom: IcsComponent? = null,
    ): Boolean {
        val delta = delta(old, new)
        if (delta.first.isEmpty() && delta.second.isEmpty()) return false
        val copied = inheritFrom != null && inheritLines(target, inheritFrom)
        return applyDelta(target, delta.first, delta.second, organizer, userAddresses) or copied
    }

    /** True if [component] has neither `ATTENDEE` nor `ORGANIZER` lines of its own (an override that inherits the master's). */
    fun hasNoLines(component: IcsComponent): Boolean =
        component.properties("ATTENDEE").isEmpty() && component.properties("ORGANIZER").isEmpty()

    /**
     * An override without lines of its own shows the master's (6.4): before a change it gets copies of the master's `ORGANIZER` and
     * `ATTENDEE` lines, as the Nextcloud web calendar does, so the change applies to what the user saw. True if lines were copied.
     */
    fun inheritLines(target: IcsComponent, master: IcsComponent): Boolean {
        if (target === master || !hasNoLines(target)) return false
        val lines = master.properties("ORGANIZER") + master.properties("ATTENDEE")
        for (line in lines) target.addProperty(line)
        return lines.isNotEmpty()
    }

    /** What changed from [old] to [new]: the removed keys and the added attendees (by [Attendee.key]). */
    fun delta(old: List<Attendee>, new: List<Attendee>): Pair<Set<String>, List<Attendee>> {
        val newKeys = new.map { it.key }.toSet()
        val oldKeys = old.map { it.key }.toSet()
        return oldKeys.filter { it !in newKeys }.toSet() to new.filter { it.key.isNotEmpty() && it.key !in oldKeys }.distinctBy { it.key }
    }

    /**
     * Removes the lines of [removed] from [target] and appends [added] where the target has no line for them (also used for the overrides of
     * a series when the whole series is changed, so an occurrence that left out an attendee keeps it out). True if a line changed.
     */
    fun applyDelta(target: IcsComponent, removed: Set<String>, added: List<Attendee>, organizer: Attendee?, userAddresses: Collection<String>): Boolean {
        var changed = false
        for (line in target.properties("ATTENDEE")) {
            if (keysOf(line).any { it in removed }) {
                target.children.remove(line)
                changed = true
            }
        }
        val present = target.properties("ATTENDEE").flatMap { keysOf(it) }.toMutableSet()
        val fresh = added.filter { it.key.isNotEmpty() && present.add(it.key) }
        if (fresh.isNotEmpty() && target.property("ORGANIZER") == null && organizer != null) {
            target.addProperty(organizerLine(organizer))
            changed = true
        }
        for (attendee in fresh) {
            target.addProperty(attendeeLine(attendee))
            changed = true
        }
        if (changed && removed.isNotEmpty() && target.properties("ATTENDEE").isEmpty()) {
            val own = ownKeys(userAddresses)
            val organizers = target.properties("ORGANIZER")
            if (organizers.isNotEmpty() && organizers.all { line -> keysOf(line).any { it in own } }) {
                target.removeProperties("ORGANIZER")
                changed = true
            }
        }
        return changed
    }

    /** Sets the `PARTSTAT` of every own attendee line of [event] to [status]; true if a line changed. */
    fun setOwnStatus(event: IcsComponent, userAddresses: Collection<String>, status: AttendeeStatus): Boolean {
        val own = ownKeys(userAddresses)
        if (own.isEmpty()) return false
        var changed = false
        for (line in event.properties("ATTENDEE")) {
            if (keysOf(line).none { it in own }) continue
            val updated = line.withParam(IcsParameter("PARTSTAT", status.icsValue))
            if (updated !== line) {
                event.children[event.children.indexOf(line)] = updated
                changed = true
            }
        }
        return changed
    }

    /**
     * A new event's text with [attendees] and the [organizer] (TN-01, used by the service after `NewEventBuilder`): every VEVENT gets the
     * lines. The text is returned unchanged for an empty list or a text that cannot be parsed.
     */
    fun withAttendees(ics: String, attendees: List<Attendee>, organizer: Attendee?, userAddresses: Collection<String>): String {
        if (attendees.isEmpty()) return ics
        val document = try {
            IcsParser.parse(ics)
        } catch (_: IcsParseException) {
            return ics
        }
        for (event in document.events) apply(event, emptyList(), attendees, organizer, userAddresses)
        return IcsWriter.write(document)
    }

    /**
     * TN-03: the answer [status] on the whole object [ics] (the series with all overrides that list the user, MVP: one answer for the series).
     * `DTSTAMP` and `LAST-MODIFIED` of each changed component become [now]; `SEQUENCE` stays (only the organizer raises it). Null if the text
     * cannot be parsed or no component lists the user as attendee; the text unchanged if the answer is already given.
     */
    fun answer(ics: String, status: AttendeeStatus, userAddresses: Collection<String>, now: Instant): String? {
        val document = try {
            IcsParser.parse(ics)
        } catch (_: IcsParseException) {
            return null
        }
        val own = ownKeys(userAddresses)
        val events = document.events.filter { event -> event.properties("ATTENDEE").any { line -> keysOf(line).any { it in own } } }
        if (events.isEmpty()) return null
        val stamp = IcsDateTime.Utc(now.truncatedTo(ChronoUnit.SECONDS)).format()
        var changed = false
        for (event in events) {
            if (setOwnStatus(event, userAddresses, status)) {
                event.setProperty(IcsProperty("DTSTAMP", value = stamp))
                if (event.property("LAST-MODIFIED") != null) event.setProperty(IcsProperty("LAST-MODIFIED", value = stamp))
                changed = true
            }
        }
        return if (changed) IcsWriter.write(document) else ics
    }

    // ---- helpers ----

    private fun ownKeys(userAddresses: Collection<String>): Set<String> = userAddresses.map { Attendee.keyOf(it) }.filter { it.isNotEmpty() }.toSet()

    private fun linesOf(event: IcsComponent, fallback: IcsComponent?, name: String): List<IcsProperty> {
        val inherits = fallback != null && event.properties("ATTENDEE").isEmpty() && event.properties("ORGANIZER").isEmpty()
        return if (inherits) fallback!!.properties(name) else event.properties(name)
    }

    private fun toAttendee(line: IcsProperty, own: Set<String>, status: AttendeeStatus): Attendee {
        val raw = line.value.trim()
        val address = if (raw.regionMatches(0, MAILTO, 0, MAILTO.length, ignoreCase = true)) raw.substring(MAILTO.length).trim() else raw
        val shown = address.ifEmpty { line.paramValue("EMAIL")?.trim().orEmpty() }
        val name = line.paramValue("CN")?.trim()?.removeSurrounding("\"")?.trim()?.takeIf { it.isNotEmpty() }
        return Attendee(address = shown, name = name, status = status, isUser = keysOf(line).any { it in own })
    }

    private fun organizerLine(organizer: Attendee): IcsProperty {
        val params = listOfNotNull(organizer.name?.takeIf { it.isNotBlank() }?.let { IcsParameter("CN", it.trim()) })
        return IcsProperty("ORGANIZER", params, MAILTO + organizer.key)
    }

    private fun attendeeLine(attendee: Attendee): IcsProperty {
        val params = listOfNotNull(
            attendee.name?.takeIf { it.isNotBlank() }?.let { IcsParameter("CN", it.trim()) },
            IcsParameter("CUTYPE", "INDIVIDUAL"),
            IcsParameter("PARTSTAT", AttendeeStatus.NEEDS_ACTION.icsValue),
            IcsParameter("ROLE", "REQ-PARTICIPANT"),
            IcsParameter("RSVP", "TRUE"),
        )
        return IcsProperty("ATTENDEE", params, MAILTO + attendee.key)
    }

    private const val MAILTO = "mailto:"
}
