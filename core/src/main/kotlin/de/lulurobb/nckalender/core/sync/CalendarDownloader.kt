package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.FetchedObject
import de.lulurobb.nckalender.remote.dav.HrefEtag
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.store.db.Calendar
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Step 4 of the sync run (7.5, SY-01, SY-02): the download of one calendar.
 *
 * Which way (7.5 steps 4.1 to 4.3):
 * - **skip**: the calendar's `ctag` did not change, it has a token, no full comparison is forced, the last full comparison is
 *   younger than 14 days and the last sync younger than 30 days;
 * - **sync-collection** with the stored token; a calendar that was never synced and holds nothing locally asks with no token
 *   (everything arrives as changed);
 * - **full comparison** (`calendar-query` with ETags): the calendar has no sync-token support, an invalid token (the token
 *   is cleared first), a truncated or too large answer (m11), `force_full_sync`, the safety net after 14 days, or the last
 *   sync is older than 30 days (the server may have cleaned up the token). The token stored afterwards is the one the
 *   calendar list showed before the comparison, so a change made meanwhile is fetched again next time (idempotent).
 *
 * The token, the `ctag` and the sync times are written only when every change of the calendar was applied: a failed answer,
 * an object the server did not answer for (`Unknown`) and an object that failed alone ([MultigetEntry.Failed]) leave them as
 * they were, so the next run asks for the same range again. Only [MultigetEntry.NotFound] deletes locally.
 *
 * **Objects that cannot be read (M5).** An object that is no iCalendar text, or that failed to download in
 * [SyncPolicy.PERMANENT_FAILURE_RUNS] runs in a row, is not held back any longer: the token advances, the run is PARTIAL and a
 * notice per calendar tells the user the number (once per address and ETag, per process).
 *
 * **Subscriptions** (FR-04, [SubscriptionStrategy.SERVER_CACHE]) always take the full comparison and never store a token: Nextcloud
 * does not record the objects of a subscription in the sync-changes log, so `sync-collection` is always empty there (verified at
 * a real server, 0 objects and token `sync/1`) and would hide every event. The ctag skip is off for them as well, because a
 * subscription's ctag follows that same token. A first empty listing over stored events is not applied (the server's cache may be
 * refreshing); only an empty listing at least 10 minutes after the first removes them. Subscriptions never produce change notifications.
 * Cost: one `calendar-query` per subscription and run. There is no further
 * fallback: if the listing is truncated or too large the run goes on without this subscription (stored events stay).
 *
 * **Server trouble per calendar (m12).** A server that answers "report not supported" is not asked again for 7 days.
 *
 * One batch of up to 50 objects is applied in one database transaction (m15); the state guards still read inside it.
 */
internal class CalendarDownloader(
    private val store: LocalStore,
    private val applier: ObjectApplier,
    private val time: TimeSource,
) {
    private val calendars get() = store.database.calendarQueries
    private val objects get() = store.database.calendarObjectQueries

    private enum class Mode { FULL, INITIAL, INCREMENTAL }

    /** Calendars whose server said "report not supported", until when that is remembered. */
    private val unsupportedUntil = ConcurrentHashMap<Long, Instant>()

    /** Subscriptions whose listing was empty while they hold events, with the time of the first such listing (in memory: a restart starts the span again). */
    private val emptyListingSince = ConcurrentHashMap<Long, Instant>()

    /** Consecutive failed downloads per calendar, address and ETag. */
    private val failedRuns = ConcurrentHashMap<String, Int>()

    /** Unreadable objects the user was told about (address and ETag, per calendar). */
    private val toldUnreadable = ConcurrentHashMap.newKeySet<String>()

    /** @throws RunAbort for any failed call; the caller decides if it ends the run or only this calendar. */
    suspend fun download(dav: DavClient, local: Calendar, remote: RemoteCalendar, state: RunState) {
        var row = local
        val now = time.now()
        val remembered = unsupportedUntil[row.id]?.isAfter(now) == true
        val subscription = row.kind == CalendarKind.SUBSCRIPTION.name
        val supports = remote.supportsSyncCollection && !remembered && !subscription
        if (!remembered && remote.supportsSyncCollection != row.supports_sync_collection) {
            if (remote.supportsSyncCollection) calendars.updateCalendarSupportsSyncCollection(true, row.id) else calendars.updateCalendarSyncTokenUnsupported(row.id)
            row = calendars.selectCalendarById(row.id).executeAsOneOrNull() ?: return
        }
        val fullFresh = row.last_full_sync_at.youngerThan(now, SyncPolicy.FULL_COMPARISON_EVERY)
        val syncFresh = row.last_synced_at.youngerThan(now, SyncPolicy.TOKEN_MAX_AGE)
        if (!subscription && remote.ctag != null && remote.ctag == row.ctag && row.sync_token != null && !row.force_full_sync && fullFresh && syncFresh) return

        val knowsObjects = objects.selectObjectSyncInfo(row.id).executeAsList().any { it.etag != null }
        val mode = when {
            row.force_full_sync || !supports -> Mode.FULL
            row.sync_token == null -> if (knowsObjects) Mode.FULL else Mode.INITIAL
            !fullFresh || !syncFresh -> Mode.FULL
            else -> Mode.INCREMENTAL
        }
        // ER-08: only a real delta of a calendar that was synced before can notify. The first sync and a calendar that was just
        // shared never do, nor does the forced comparison after an app update; every other full comparison (invalid token, safety
        // net, no sync-collection) is a real delta, and the summary rule of the notifier bounds a large one.
        // A subscription never notifies: its events are the feed's, not another person's edits (ER-08 is for shared calendars).
        val capture = row.notify_changes && row.kind == CalendarKind.SHARED.name && row.last_synced_at != null &&
            (mode == Mode.INCREMENTAL || (mode == Mode.FULL && !row.force_full_sync))
        when (mode) {
            Mode.FULL -> fullComparison(dav, row, remote, state, storeToken = supports, capture = capture)
            Mode.INITIAL -> withToken(dav, row, remote, null, state, capture = false)
            Mode.INCREMENTAL -> withToken(dav, row, remote, row.sync_token, state, capture = capture)
        }
    }

    private suspend fun withToken(dav: DavClient, row: Calendar, remote: RemoteCalendar, token: String?, state: RunState, capture: Boolean) {
        when (val result = dav.syncCollection(row.href, token)) {
            is DavResult.Ok -> {
                val delta = result.value
                if (applyChanges(dav, row, delta.changed, delta.deleted, state, capture)) {
                    val now = time.now().toEpochMilli()
                    if (token == null) {
                        calendars.updateCalendarFullSyncResult(remote.ctag, delta.newToken, now, row.id)
                    } else {
                        calendars.updateCalendarSyncResult(remote.ctag, delta.newToken, now, row.id)
                    }
                }
            }
            is DavResult.Failed -> {
                val failure = result.failure
                when {
                    failure == RemoteFailure.InvalidSyncToken -> {
                        calendars.clearCalendarSyncToken(row.id)
                        fullComparison(dav, row, remote, state, capture = capture)
                    }
                    failure is RemoteFailure.Protocol && failure.issue == ProtocolIssue.UNSUPPORTED_REPORT -> {
                        unsupportedUntil[row.id] = time.now().plus(SyncPolicy.UNSUPPORTED_REPORT_MEMORY)
                        calendars.updateCalendarSyncTokenUnsupported(row.id)
                        fullComparison(dav, row, remote, state, storeToken = false, capture = capture)
                    }
                    // m11: an answer that is cut short or too large cannot be applied; the list of ETags can still be compared.
                    failure is RemoteFailure.Protocol && (failure.issue == ProtocolIssue.TRUNCATED || failure.issue == ProtocolIssue.TOO_LARGE) ->
                        fullComparison(dav, row, remote, state, capture = capture)
                    else -> throw RunAbort(failure)
                }
            }
        }
    }

    private suspend fun fullComparison(dav: DavClient, row: Calendar, remote: RemoteCalendar, state: RunState, storeToken: Boolean = true, capture: Boolean = false) {
        val etags = when (val result = dav.objectEtags(row.href)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> throw RunAbort(result.failure)
        }
        val present = etags.mapTo(HashSet()) { it.href }
        // A CLEAN object without an ETag (reset to the server, or downloaded without one) that is not listed is gone as well (m2).
        var gone = objects.selectObjectSyncInfo(row.id).executeAsList()
            .filter { (it.etag != null || (it.state == ObjectState.CLEAN.name && !it.deleted)) && it.href !in present }
            .map { it.href }
        // A subscription's cache may be empty for a moment while the server refreshes it: the first empty listing over stored
        // events keeps them, and so does every empty listing within EMPTY_LISTING_MIN_SPAN after it (the marker keeps the time of
        // the first one). Only an empty listing at least that long after the first removes them. Any non-empty listing clears the marker.
        if (row.kind == CalendarKind.SUBSCRIPTION.name) {
            if (etags.isNotEmpty() || gone.isEmpty()) {
                emptyListingSince.remove(row.id)
            } else {
                val now = time.now()
                val first = emptyListingSince.putIfAbsent(row.id, now)
                if (first == null || Duration.between(first, now) < SyncPolicy.EMPTY_LISTING_MIN_SPAN) gone = emptyList() else emptyListingSince.remove(row.id)
            }
        }
        if (applyChanges(dav, row, etags, gone, state, capture)) {
            val token = if (storeToken && remote.supportsSyncCollection) remote.syncToken else null
            calendars.updateCalendarFullSyncResult(remote.ctag, token, time.now().toEpochMilli(), row.id)
        }
    }

    /**
     * Applies changed and deleted addresses of one calendar (7.5 steps 4.4, 4.5). An address whose ETag is the one we already
     * hold is skipped (echo of an own upload), and so is one whose conflict already holds exactly this server version (m10).
     * Returns true if everything was applied and the token may advance.
     */
    private suspend fun applyChanges(dav: DavClient, row: Calendar, changed: List<HrefEtag>, deleted: List<String>, state: RunState, capture: Boolean): Boolean {
        val calendarId = CalendarId(row.id)
        val known = objects.selectObjectSyncInfo(row.id).executeAsList().associateBy { it.href }
        val toFetch = changed.filter { listed ->
            val info = known[listed.href]
            when {
                info == null -> true
                info.etag == listed.etag -> false
                info.state == ObjectState.CONFLICT.name && store.conflict(ObjectId(info.id))?.serverEtag == listed.etag -> false
                else -> true
            }
        }.map { it.href }.distinct()
        val listedEtag = changed.associate { it.href to it.etag }
        val tally = ApplyTally()
        tally.captureChanges = capture
        var complete = true
        try {
            for (batch in toFetch.chunked(SyncPolicy.DOWNLOAD_BATCH)) {
                val entries = when (val result = dav.multiget(row.href, batch)) {
                    is DavResult.Ok -> result.value
                    is DavResult.Failed -> throw RunAbort(result.failure)
                }
                store.transaction<Unit> {
                    for (entry in entries) {
                        when (entry) {
                            is MultigetEntry.Found -> {
                                // m2: an object without an ETag takes the one of the list, so it is not fetched again and again.
                                val value = entry.value
                                val fetched = if (value.etag == null) FetchedObject(value.href, listedEtag[value.href], value.ics) else value
                                applier.applyFetched(calendarId, fetched, tally)
                                failedRuns.remove(failureKey(row.id, entry.href, listedEtag[entry.href]))
                            }
                            is MultigetEntry.NotFound -> applier.applyDeleted(calendarId, entry.href, tally)
                            is MultigetEntry.Unknown -> {
                                complete = false
                                state.partial(null)
                            }
                            is MultigetEntry.Failed -> {
                                if (entry.failure.endsRun()) throw RunAbort(entry.failure)
                                val key = failureKey(row.id, entry.href, listedEtag[entry.href])
                                val runs = failedRuns.merge(key, 1, Int::plus) ?: 1
                                if (runs >= SyncPolicy.PERMANENT_FAILURE_RUNS) {
                                    // M5: it will not get better; stop holding the token and treat it as unreadable.
                                    failedRuns.remove(key)
                                    tally.unreadable++
                                    tally.unreadableKeys.add(entry.href + "\u0000" + listedEtag[entry.href])
                                } else {
                                    complete = false
                                    state.partial(entry.failure.toProblem())
                                }
                            }
                        }
                    }
                }
            }
            for (href in deleted.distinct()) applier.applyDeleted(calendarId, href, tally)
        } finally {
            state.downloaded += tally.written
            state.newConflicts += tally.newConflicts
            state.changed.addAll(tally.changed)
            // Applied changes are reported even if the run stops early: the token does not advance, but the ETags are known now and would not show again.
            if (tally.detected.isNotEmpty()) {
                val since = Instant.ofEpochMilli(row.last_synced_at ?: 0L)
                state.calendarChanges += CalendarChanges(CalendarId(row.id), row.display_name, row.href, since, tally.detected.toList())
            }
        }
        if (tally.unreadable > 0) reportUnreadable(row, tally, state)
        return complete
    }

    /** M5: the run is PARTIAL and, once per address and ETag, a notice with the number tells the user (reuses OBJECT_REJECTED without a title). */
    private fun reportUnreadable(row: Calendar, tally: ApplyTally, state: RunState) {
        state.partial(null)
        val fresh = tally.unreadableKeys.filter { toldUnreadable.add("${row.id}\u0000$it") }
        if (fresh.isNotEmpty()) {
            store.database.noticeQueries.insertNotice(NoticeKind.OBJECT_REJECTED.name, row.display_name, null, fresh.size.toLong(), time.now().toEpochMilli())
        }
    }

    private fun failureKey(calendarId: Long, href: String, etag: String?): String = "$calendarId\u0000$href\u0000$etag"

    private fun Long?.youngerThan(now: Instant, limit: Duration): Boolean =
        this != null && Duration.between(Instant.ofEpochMilli(this), now) < limit
}
