package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AccountDiscovery
import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.store.db.Calendar
import java.time.Duration
import java.time.Instant

/**
 * Step 2 of the sync run (7.5, 7.3, KA-01, TE-14): the principal data once a day, the calendar list with the rights, the
 * plausibility rules for removing calendars (M7) and the handling of revoked write access.
 *
 * Local values of a calendar (hidden, own colour, the sync bookkeeping) survive the update of the server properties (KA-02,
 * KA-03); a calendar that shows up again gets `missing_count = 0`.
 */
internal class CalendarListSync(
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val time: TimeSource,
) {
    private val calendars get() = store.database.calendarQueries
    private val objects get() = store.database.calendarObjectQueries
    private val notices get() = store.database.noticeQueries
    private val syncState get() = store.database.syncStateQueries

    /**
     * Refreshes the principal data (home, default calendar, addresses) when it is due: never checked, older than a day, or a
     * manual run (7.3 step 2). A failure that does not end the run (a 404 or a 403 on the principal) keeps the stored data.
     * Returns the account as it is afterwards.
     */
    suspend fun refreshPrincipalIfDue(dav: DavClient, account: AccountRecord, trigger: SyncTrigger): AccountRecord {
        val now = time.now()
        val last = syncState.selectSyncState().executeAsOneOrNull()?.last_principal_check_at?.let(Instant::ofEpochMilli)
        val due = trigger == SyncTrigger.MANUAL || last == null || Duration.between(last, now) >= SyncPolicy.PRINCIPAL_EVERY
        if (!due) return account
        val info = when (val result = dav.principal(account.principalHref)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> {
                if (result.failure.endsRun()) throw RunAbort(result.failure)
                return account
            }
        }
        accounts.updateDiscovery(
            AccountDiscovery(account.userId, account.principalHref, info.homeHref, info.displayName, info.defaultCalendarHref, info.userAddresses),
        )
        store.database.syncStateQueries.recordPrincipalCheck(now.toEpochMilli())
        return accounts.account() ?: account
    }

    /**
     * Reads the calendar list and applies it. Returns the remote calendars by href, for the download step.
     * A list that is not plausible (7.3 step 6) still updates the calendars it names, but nothing is counted as missing or removed.
     */
    suspend fun sync(dav: DavClient, account: AccountRecord, state: RunState): Map<String, RemoteCalendar> {
        val listing = when (val result = dav.calendars(account.calendarHomeHref)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> throw RunAbort(result.failure)
        }
        val localBefore = calendars.selectAllCalendars().executeAsList()
        val remote = LinkedHashMap<String, RemoteCalendar>()
        for ((index, calendar) in listing.calendars.withIndex()) {
            remote[calendar.href] = calendar
            store.transaction { upsert(calendar, index, account, state) }
        }
        // M7: only a plausible list that is not empty while calendars exist locally may count a calendar as missing.
        val trustworthy = listing.isPlausible && (remote.isNotEmpty() || localBefore.isEmpty())
        if (trustworthy && remote.isNotEmpty()) removeMissing(remote.keys, state)
        return remote
    }

    private fun upsert(calendar: RemoteCalendar, index: Int, account: AccountRecord, state: RunState) {
        val old = calendars.selectCalendarByHref(calendar.href).executeAsOneOrNull()
        val own = calendar.ownerPrincipal == null || calendar.isOwnedBy(account.principalHref)
        val kind = if (own) CalendarKind.OWN else CalendarKind.SHARED
        val canEvent = calendar.components.isEmpty() || "VEVENT" in calendar.components
        val name = calendar.displayName?.takeIf { it.isNotBlank() } ?: fallbackName(calendar.href)
        calendars.upsertCalendar(
            href = calendar.href,
            displayName = name,
            serverColor = calendar.colorRgb?.let { 0xFF000000L or (it.toLong() and 0xFFFFFFL) },
            sortOrder = (calendar.order ?: (ORDER_FALLBACK + index)).toLong(),
            kind = kind.name,
            shareKind = (if (own) ShareKind.NONE else ShareKind.UNKNOWN).name,
            ownerDisplayName = calendar.ownerDisplayName,
            canCreate = calendar.rights.canCreate,
            canModify = calendar.rights.canModify,
            canDelete = calendar.rights.canDelete,
            components = calendar.components.sorted().joinToString(","),
            syncEnabled = canEvent,
        )
        if (old != null) revokeWrites(old, calendar.rights, name, state)
    }

    /**
     * Write access was taken away (7.5 step 2, 14.1 Nr. 4): waiting changes that need a right the user lost are given up.
     * An object the server knows (it has an ETag) goes back to the server version, the next full comparison fetches it; an
     * object the server never confirmed is removed (a full comparison brings it back if it exists there after all). One
     * notice with the number. Blocked objects (conflict, rejected) count the same.
     */
    private fun revokeWrites(old: Calendar, now: RemoteRights, name: String, state: RunState) {
        val lost = (old.can_create && !now.canCreate) || (old.can_modify && !now.canModify) || (old.can_delete && !now.canDelete)
        if (!lost) return
        var count = 0
        for (waiting in objects.selectUnsyncedObjectsOfCalendar(old.id).executeAsList()) {
            val allowed = when {
                waiting.deleted -> now.canDelete
                waiting.etag == null -> now.canCreate
                else -> now.canModify
            }
            if (allowed) continue
            val id = ObjectId(waiting.id)
            if (waiting.etag == null) store.removeObject(id) else store.resetToServer(id)
            state.changed.add(id)
            count++
        }
        if (count > 0) {
            calendars.updateCalendarForceFullSync(true, old.id)
            notices.insertNotice(NoticeKind.WRITE_REVOKED.name, name, null, count.toLong(), time.now().toEpochMilli())
            state.calendarsReset++
        }
    }

    /** Counts the calendars that are not in a trustworthy list and removes the ones missing twice in a row (M7). */
    private fun removeMissing(present: Set<String>, state: RunState) {
        store.transaction {
            calendars.incrementMissingCountExcept(present)
            for (gone in calendars.selectCalendarsMissing(SyncPolicy.MISSING_RUNS_TO_REMOVE).executeAsList()) {
                if (gone.href in present) continue
                val waiting = objects.unsyncedCountOfCalendar(gone.id).executeAsOne()
                if (waiting > 0) {
                    notices.insertNotice(NoticeKind.CALENDAR_GONE.name, gone.display_name, null, waiting, time.now().toEpochMilli())
                }
                store.removeCalendar(CalendarId(gone.id))
                state.calendarsRemoved++
            }
        }
    }

    private fun fallbackName(href: String): String =
        href.trimEnd('/').substringAfterLast('/').ifBlank { "Calendar" }

    private companion object {
        /** Calendars without an order value keep the server's list order behind the ones that have one. */
        const val ORDER_FALLBACK = 10_000
    }
}
