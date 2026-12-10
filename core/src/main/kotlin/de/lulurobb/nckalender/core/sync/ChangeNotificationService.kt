package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.remote.dav.ActivityEntry
import de.lulurobb.nckalender.remote.dav.CalendarNames
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.http.DavResult
import java.time.Duration

/**
 * Turns the changes a download detected into notifications (ER-08) and drops the ones the user made himself (ER-09).
 *
 * CalDAV says that an event changed, not who changed it. The author comes from the Nextcloud Activity stream
 * (`DavClient.calendarActivity`, one request per run, only when something was detected): the entries about the event's UID
 * since the calendar was synced last. `user` of an entry is always the author, own is the account's user id (from the principal),
 * so a change from the web calendar or another device of the same user is recognised as well. An entry may name several events
 * (aggregated entries); a change matches if its UID is one of them. Rules per change:
 *
 * - an entry by somebody else exists: notify with the newest such author;
 * - entries exist and all are by the user: no notification;
 * - no entry, the entries cannot tell the author, or the call failed (Activity app off, 403, offline): notify without author
 *   ("geaendert" instead of "X hat ... geaendert"). A change that this device uploaded itself never gets here (see [DetectedChange]).
 *
 * If the user switched off "own actions" in the Activity settings, the server writes no entry for the user's web changes and ER-09
 * for them falls back to notify-without-author.
 *
 * Nothing here throws for a failed call: a failed lookup must never fail the sync run.
 */
internal class ChangeNotificationService(private val notifier: ChangeNotifier) {

    /** Looks up the author once for all [batches], builds the notices and hands them to the notifier; nothing is shown if none is left. */
    suspend fun process(dav: DavClient, batches: List<CalendarChanges>, ownUserId: String? = null) {
        if (batches.none { it.changes.isNotEmpty() }) return
        val entries = when (val result = dav.calendarActivity(ACTIVITY_LIMIT)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> null
        }
        val notices = buildNotices(batches, entries, ownUserId)
        if (notices.isNotEmpty()) notifier.show(notices)
    }

    companion object {
        /** Entries asked for: one page, the maximum of the API. */
        const val ACTIVITY_LIMIT = 200

        /** Entries up to this long before the previous sync still count (clock difference between phone and server, entries written a little late). */
        val WINDOW_SLACK: Duration = Duration.ofMinutes(15)

        /**
         * True if [entry] names no calendar, or names this one by name. The server sends no calendar URI, only the numeric id and the
         * owner's name of the calendar, which a shared copy shows with a suffix (see [CalendarNames]).
         */
        private fun concerns(entry: ActivityEntry, batch: CalendarChanges): Boolean =
            entry.calendarNames.isEmpty() || entry.calendarNames.any { CalendarNames.sameCalendar(batch.calendarName, it) }

        /** The decision rules above, pure: [entries] null means the call failed or the Activity app is not available. */
        internal fun buildNotices(batches: List<CalendarChanges>, entries: List<ActivityEntry>?, ownUserId: String? = null): List<ChangeNotice> =
            batches.flatMap { batch ->
                val from = batch.since.minus(WINDOW_SLACK).toEpochMilli()
                batch.changes.mapNotNull { change ->
                    val sameEvent = entries.orEmpty().filter { change.uid in it.eventUids && (it.atMillis?.let { at -> at >= from } ?: true) }
                    // The calendar named in the entry narrows the match; if no entry names this calendar the UID alone decides.
                    val matching = sameEvent.filter { concerns(it, batch) }.ifEmpty { sameEvent }
                    val foreign = matching.filter { it.byOwner(ownUserId) == false }.maxByOrNull { it.id }
                    when {
                        foreign == null && matching.isNotEmpty() && matching.all { it.byOwner(ownUserId) == true } -> null
                        else -> ChangeNotice(
                            calendarId = batch.calendarId,
                            calendarName = batch.calendarName,
                            kind = change.kind,
                            author = foreign?.let { it.actorName ?: it.actorId },
                            objectId = change.objectId,
                            uid = change.uid,
                            recurrenceKey = change.recurrenceKey,
                            title = change.title,
                            time = change.time,
                        )
                    }
                }
            }
    }
}
