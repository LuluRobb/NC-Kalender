package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.event.Invitations
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParseException
import de.lulurobb.nckalender.ical.text.IcsParser

/**
 * The text columns of `calendar_object` for a raw text that the event service or the import writes (5.1): summary,
 * location, description, recurring, invitation. The time columns (`first_start_utc`, `last_end_utc`) stay empty on
 * purpose: the occurrence materializer, which the store calls inside the write transaction, computes them from the
 * text and overwrites every derived column (SY-03). A text that cannot be read gives empty columns.
 */
internal object DerivedColumns {

    fun of(text: String, userAddresses: Collection<String>): ObjectDerived {
        val document = try {
            IcsParser.parse(text)
        } catch (_: IcsParseException) {
            return ObjectDerived()
        }
        val events = document.events
        val master: IcsComponent = events.firstOrNull { it.property("RECURRENCE-ID") == null } ?: events.firstOrNull() ?: return ObjectDerived()
        return ObjectDerived(
            summary = master.property("SUMMARY")?.text(),
            location = master.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() },
            description = master.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() },
            isRecurring = RecurrenceCodec.isRecurring(master),
            isInvitation = Invitations.isInvitation(master, userAddresses),
        )
    }
}
