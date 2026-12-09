package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.HrefEtag
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.store.db.Calendar
import java.time.Duration
import java.time.Instant

/**
 * Step 4 of the sync run (7.5, SY-01, SY-02): the download of one calendar.
 *
 * Which way (7.5 steps 4.1 to 4.3):
 * - **skip**: the calendar's `ctag` did not change, it has a token, no full comparison is forced, the last full comparison is
 *   younger than 14 days and the last sync younger than 30 days;
 * - **sync-collection** with the stored token; a calendar that was never synced and holds nothing locally asks with no token
 *   (everything arrives as changed);
 * - **full comparison** (`calendar-query` with ETags): the calendar has no sync-token support, an invalid token (the token
 *   is cleared first), `force_full_sync`, the safety net after 14 days, or the last sync is older than 30 days (the server may
 *   have cleaned up the token). The token stored afterwards is the one the calendar list showed before the comparison, so a
 *   change made meanwhile is fetched again next time (idempotent).
 *
 * The token, the `ctag` and the sync times are written only when every change of the calendar was applied: a truncated or
 * failed answer, an object the server did not answer for (`Unknown`) and an object that failed alone ([MultigetEntry.Failed])
 * leave them as they were, so the next run asks for the same range again. Only [MultigetEntry.NotFound] deletes locally.
 */
internal class CalendarDownloader(
    private val store: LocalStore,
    private val applier: ObjectApplier,
    private val time: TimeSource,
) {
    private val calendars get() = store.database.calendarQueries
    private val objects get() = store.database.calendarObjectQueries

    private enum class Mode { FULL, INITIAL, INCREMENTAL }

    /** @throws RunAbort for any failed call; the caller decides if it ends the run or only this calendar. */
    suspend fun download(dav: DavClient, local: Calendar, remote: RemoteCalendar, state: RunState) {
        var row = local
        if (remote.supportsSyncCollection != row.supports_sync_collection) {
            if (remote.supportsSyncCollection) calendars.updateCalendarSupportsSyncCollection(true, row.id) else calendars.updateCalendarSyncTokenUnsupported(row.id)
            row = calendars.selectCalendarById(row.id).executeAsOneOrNull() ?: return
        }
        val now = time.now()
        val fullFresh = row.last_full_sync_at.youngerThan(now, SyncPolicy.FULL_COMPARISON_EVERY)
        val syncFresh = row.last_synced_at.youngerThan(now, SyncPolicy.TOKEN_MAX_AGE)
        if (remote.ctag != null && remote.ctag == row.ctag && row.sync_token != null && !row.force_full_sync && fullFresh && syncFresh) return

        val supports = remote.supportsSyncCollection
        val knowsObjects = objects.selectObjectSyncInfo(row.id).executeAsList().any { it.etag != null }
        val mode = when {
            row.force_full_sync || !supports -> Mode.FULL
            row.sync_token == null -> if (knowsObjects) Mode.FULL else Mode.INITIAL
            !fullFresh || !syncFresh -> Mode.FULL
            else -> Mode.INCREMENTAL
        }
        when (mode) {
            Mode.FULL -> fullComparison(dav, row, remote, state)
            Mode.INITIAL -> withToken(dav, row, remote, null, state)
            Mode.INCREMENTAL -> withToken(dav, row, remote, row.sync_token, state)
        }
    }

    private suspend fun withToken(dav: DavClient, row: Calendar, remote: RemoteCalendar, token: String?, state: RunState) {
        when (val result = dav.syncCollection(row.href, token)) {
            is DavResult.Ok -> {
                val delta = result.value
                if (applyChanges(dav, row, delta.changed, delta.deleted, state)) {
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
                        fullComparison(dav, row, remote, state)
                    }
                    failure is RemoteFailure.Protocol && failure.issue == ProtocolIssue.UNSUPPORTED_REPORT -> {
                        calendars.updateCalendarSyncTokenUnsupported(row.id)
                        fullComparison(dav, row, remote, state, storeToken = false)
                    }
                    else -> throw RunAbort(failure)
                }
            }
        }
    }

    private suspend fun fullComparison(dav: DavClient, row: Calendar, remote: RemoteCalendar, state: RunState, storeToken: Boolean = true) {
        val etags = when (val result = dav.objectEtags(row.href)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> throw RunAbort(result.failure)
        }
        val present = etags.mapTo(HashSet()) { it.href }
        val gone = objects.selectObjectSyncInfo(row.id).executeAsList().filter { it.etag != null && it.href !in present }.map { it.href }
        if (applyChanges(dav, row, etags, gone, state)) {
            val token = if (storeToken && remote.supportsSyncCollection) remote.syncToken else null
            calendars.updateCalendarFullSyncResult(remote.ctag, token, time.now().toEpochMilli(), row.id)
        }
    }

    /**
     * Applies changed and deleted addresses of one calendar (7.5 steps 4.4, 4.5). An address whose ETag is the one we already
     * hold is skipped (echo of an own upload). Returns true if everything was applied and the token may advance.
     */
    private suspend fun applyChanges(dav: DavClient, row: Calendar, changed: List<HrefEtag>, deleted: List<String>, state: RunState): Boolean {
        val calendarId = CalendarId(row.id)
        val known = objects.selectObjectSyncInfo(row.id).executeAsList().associate { it.href to it.etag }
        val toFetch = changed.filter { known[it.href] != it.etag }.map { it.href }.distinct()
        val tally = ApplyTally()
        var complete = true
        try {
            for (batch in toFetch.chunked(SyncPolicy.DOWNLOAD_BATCH)) {
                val entries = when (val result = dav.multiget(row.href, batch)) {
                    is DavResult.Ok -> result.value
                    is DavResult.Failed -> throw RunAbort(result.failure)
                }
                for (entry in entries) {
                    when (entry) {
                        is MultigetEntry.Found -> applier.applyFetched(calendarId, entry.value, tally)
                        is MultigetEntry.NotFound -> applier.applyDeleted(calendarId, entry.href, tally)
                        is MultigetEntry.Unknown -> {
                            complete = false
                            state.partial(null)
                        }
                        is MultigetEntry.Failed -> {
                            if (entry.failure.endsRun()) throw RunAbort(entry.failure)
                            complete = false
                            state.partial(entry.failure.toProblem())
                        }
                    }
                }
            }
            for (href in deleted.distinct()) applier.applyDeleted(calendarId, href, tally)
        } finally {
            state.downloaded += tally.written
            state.newConflicts += tally.newConflicts
            state.changed.addAll(tally.changed)
        }
        return complete
    }

    private fun Long?.youngerThan(now: Instant, limit: Duration): Boolean =
        this != null && Duration.between(Instant.ofEpochMilli(this), now) < limit
}
