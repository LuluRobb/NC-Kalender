package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import java.time.Instant

/** What happened to an event that somebody else wrote (ER-08). */
enum class ChangeKind { CREATED, CHANGED, DELETED }

/**
 * An event the download created, changed or deleted (ER-08), captured while it was applied. Uploads of this device never
 * produce one: their echo carries the known ETag and is skipped before it is applied (ER-09 for this device).
 *
 * @property title the title as stored; empty if the event has none.
 * @property time the next occurrence (or the first one if all lie in the past); null if the event has no occurrence.
 * @property recurrenceKey the key of that occurrence ('' for a single event).
 */
internal class DetectedChange(
    val objectId: ObjectId,
    val uid: String,
    val kind: ChangeKind,
    val title: String,
    val time: EventTime?,
    val recurrenceKey: String,
) {
    override fun toString(): String = "DetectedChange(kind=$kind)"
}

/** The detected changes of one calendar in one run; [since] is when the calendar was synced before (start of the Activity window). */
internal class CalendarChanges(
    val calendarId: CalendarId,
    val calendarName: String,
    val calendarHref: String,
    val since: Instant,
    val changes: List<DetectedChange>,
)

/**
 * One notification the user should see (ER-08, DESIGN 6.12). It carries the title and the time of the event and nothing else
 * of its content (SE-*).
 *
 * @property author the display name of the person who made the change; null when the Activity API could not tell
 * (the notification then says "geaendert" without a name).
 * @property objectId the local object; for [ChangeKind.DELETED] it no longer exists and the tap opens the day of [time].
 */
class ChangeNotice(
    val calendarId: CalendarId,
    val calendarName: String,
    val kind: ChangeKind,
    val author: String?,
    val objectId: ObjectId,
    val uid: String,
    val recurrenceKey: String,
    val title: String,
    val time: EventTime?,
) {
    override fun toString(): String = "ChangeNotice(kind=$kind, author=${if (author != null) "known" else "unknown"})"
}

/** Shows change notifications; `:platform` implements it (channel "changes", one notification per event, a summary per calendar). */
fun interface ChangeNotifier {
    /** Shows [notices] of one sync run, all of them new. Never throws for expected outcomes. */
    fun show(notices: List<ChangeNotice>)
}
