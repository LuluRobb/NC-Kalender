package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.toStoredColor
import de.lulurobb.nckalender.core.sync.CalendarListSync
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.RunAbort
import de.lulurobb.nckalender.core.sync.RunState
import de.lulurobb.nckalender.core.sync.SyncGate
import de.lulurobb.nckalender.core.sync.SyncGateBusyException
import de.lulurobb.nckalender.core.sync.SyncGateClosedException
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.colorChangeable
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.DeleteOutcome
import de.lulurobb.nckalender.remote.dav.MkcalendarOutcome
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.store.db.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * Calendar management against the server (KA-04 create and rename, KA-05 delete, KA-08 server colour). Online only (KA-06):
 * nothing is queued; without a connection or on any failure the server and the local data stay as they were and the
 * result says why.
 *
 * - **Create** (`MKCALENDAR` in the calendar home, [CalendarSlug] for the address, another slug on 405/409, at most
 *   [MAX_CREATE_ATTEMPTS] tries). No local row is inserted before the server confirmed; afterwards the calendar list is read
 *   again (without counting missing calendars) so the new calendar appears. If that refresh fails, a sync is requested and
 *   the result is still [CalendarActionResult.DONE].
 * - **Rename / server colour** (`PROPPATCH`): the local row is updated after the server confirmed. The calendar colour is
 *   always the server colour; a leftover colour of an older build is cleared (KA-03). The colour can also be set on the copy
 *   of a shared calendar and on a subscription (per user on the server), see [setServerColor].
 * - **Delete** (`DELETE` of the collection): afterwards the calendar is removed locally in one transaction (objects,
 *   occurrences, queue rows, conflicts and reminder rows by cascade, files after commit) and the reminder planning is told.
 *   A 404 counts as deleted.
 *
 * Only calendars of kind [CalendarKind.OWN] that are not read only ([isManageable]) can be renamed or deleted; others give
 * [CalendarActionResult.NO_PERMISSION] without a request (shared and group calendars belong to someone else). The colour has
 * its own rule ([colorChangeable]): it also works on a shared calendar and a subscription, not on a system calendar. Every server
 * call runs inside [gate], so no sync run reads the calendar list at the same time (7.1).
 *
 * Failure mapping (KA-06): device offline or `Unreachable` -> OFFLINE; 403 -> NO_PERMISSION; 404 on rename -> NOT_FOUND;
 * 401 -> FAILED and a sync is requested (the sync engine handles a rejected sign-in, KO-04); everything else -> FAILED.
 */
class CalendarAdminService(
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val auth: AuthRejectionHandler,
    private val davFactory: DavClientFactory,
    private val connectivity: ConnectivityMonitor,
    private val reminders: ReminderRefresher,
    private val scheduler: SyncScheduler,
    private val gate: SyncGate,
    time: TimeSource,
) {
    private val calendars get() = store.database.calendarQueries
    private val listSync = CalendarListSync(store, accounts, time)

    /** Ends an action early with its result. */
    private class Stop(val result: CalendarActionResult) : RuntimeException(null, null, false, false)

    /** The account and a client for an action, or a [Stop] (offline, no account, no credentials). */
    private suspend fun connect(): Pair<AccountRecord, DavClient> {
        if (!connectivity.online.value) throw Stop(CalendarActionResult.OFFLINE)
        val account = accounts.account() ?: throw Stop(CalendarActionResult.FAILED)
        if (account.state != AccountState.ACTIVE) throw Stop(CalendarActionResult.FAILED)
        val credentials = try {
            auth.credentialsForRun()
        } catch (_: CredentialsUnavailableException) {
            null
        } ?: throw Stop(CalendarActionResult.FAILED)
        val dav = try {
            davFactory.create(account.serverUrl, credentials, interactive = true)
        } catch (_: IllegalArgumentException) {
            throw Stop(CalendarActionResult.FAILED)
        }
        return account to dav
    }

    /**
     * Runs [action] inside the gate on the IO dispatcher and turns [Stop] into its result. A sync run that does not end in
     * time gives BUSY, a logout (blocked or stopped gate) FAILED (S2-3 review).
     */
    private suspend fun act(action: suspend () -> CalendarActionResult): CalendarActionResult =
        withContext(store.ioDispatcher) {
            try {
                gate.exclusive { action() }
            } catch (stop: Stop) {
                stop.result
            } catch (_: SyncGateBusyException) {
                CalendarActionResult.BUSY
            } catch (_: SyncGateClosedException) {
                CalendarActionResult.FAILED
            }
        }

    private fun failureResult(failure: RemoteFailure): CalendarActionResult = when (failure) {
        RemoteFailure.Unreachable -> CalendarActionResult.OFFLINE
        RemoteFailure.Forbidden -> CalendarActionResult.NO_PERMISSION
        RemoteFailure.NotFound -> CalendarActionResult.NOT_FOUND
        RemoteFailure.AuthInvalid -> {
            scheduler.requestSoon(SyncTrigger.MANUAL)
            CalendarActionResult.FAILED
        }
        else -> CalendarActionResult.FAILED
    }

    /** The own, manageable calendar row [id] ([isManageable]), or a [Stop] (NOT_FOUND, NO_PERMISSION). */
    private fun ownRow(id: CalendarId): Calendar {
        val row = calendars.selectCalendarById(id.value).executeAsOneOrNull() ?: throw Stop(CalendarActionResult.NOT_FOUND)
        if (!isManageable(row)) throw Stop(CalendarActionResult.NO_PERMISSION)
        return row
    }

    /** The calendar row [id] whose colour can be changed ([colorChangeable]), or a [Stop] (NOT_FOUND, NO_PERMISSION). */
    private fun colorRow(id: CalendarId): Calendar {
        val row = calendars.selectCalendarById(id.value).executeAsOneOrNull() ?: throw Stop(CalendarActionResult.NOT_FOUND)
        val kind = CalendarKind.entries.firstOrNull { it.name == row.kind } ?: throw Stop(CalendarActionResult.NO_PERMISSION)
        if (!colorChangeable(kind, CalendarRights(row.can_create, row.can_modify, row.can_delete))) throw Stop(CalendarActionResult.NO_PERMISSION)
        return row
    }

    /**
     * KA-04: creates a calendar named [displayName] (trimmed, control characters removed; blank is FAILED without a request)
     * with the colour [colorRgb] (0xRRGGBB) and makes it appear in the list.
     */
    suspend fun create(displayName: String, colorRgb: Int): CalendarActionResult = act {
        val name = cleanName(displayName) ?: throw Stop(CalendarActionResult.FAILED)
        val (account, dav) = connect()
        val home = account.calendarHomeHref.let { if (it.endsWith("/")) it else "$it/" }
        val taken = calendars.selectAllCalendars().executeAsList().map { it.href }.toSet()
        val candidates = CalendarSlug.candidates(CalendarSlug.of(name), MAX_CREATE_ATTEMPTS) { "$home$it/" !in taken }
        for (slug in candidates) {
            when (val result = dav.createCalendar("$home$slug/", name, colorRgb and 0xFFFFFF)) {
                is DavResult.Failed -> return@act failureResult(result.failure)
                is DavResult.Ok -> if (result.value == MkcalendarOutcome.Created) {
                    refreshList(dav, account)
                    return@act CalendarActionResult.DONE
                }
            }
        }
        CalendarActionResult.FAILED
    }

    /** Reads the calendar list once so the new calendar shows; on any failure the next sync brings it. */
    private suspend fun refreshList(dav: DavClient, account: AccountRecord) {
        try {
            listSync.sync(dav, account, RunState(), countMissing = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: RunAbort) {
            scheduler.requestSoon(SyncTrigger.MANUAL)
        }
    }

    /** KA-04: renames an own calendar. The same name again is DONE without a request. */
    suspend fun rename(id: CalendarId, displayName: String): CalendarActionResult = act {
        val name = cleanName(displayName) ?: throw Stop(CalendarActionResult.FAILED)
        val row = ownRow(id)
        if (row.display_name == name) return@act CalendarActionResult.DONE
        val dav = connect().second
        when (val result = dav.updateCalendar(row.href, name, null)) {
            is DavResult.Failed -> failureResult(result.failure)
            is DavResult.Ok -> {
                calendars.updateCalendarDisplayName(name, id.value)
                CalendarActionResult.DONE
            }
        }
    }

    /**
     * KA-03, KA-08: sets the colour of a calendar on the server ([colorRgb] 0xRRGGBB) for [colorChangeable] calendars: an own
     * calendar, the copy of a shared calendar (the colour is per user there) or a subscription (no caching header). A system
     * calendar gives NO_PERMISSION without a request. A leftover device colour of an older build is cleared.
     */
    suspend fun setServerColor(id: CalendarId, colorRgb: Int): CalendarActionResult = act {
        val row = colorRow(id)
        val dav = connect().second
        when (val result = dav.updateCalendar(row.href, null, colorRgb and 0xFFFFFF)) {
            is DavResult.Failed -> failureResult(result.failure)
            is DavResult.Ok -> {
                calendars.updateCalendarServerColor(colorRgb.toStoredColor(), id.value)
                CalendarActionResult.DONE
            }
        }
    }

    /** KA-05: what the confirmation shows, or null if the calendar does not exist. Works offline. */
    suspend fun deleteInfo(id: CalendarId): CalendarDeleteInfo? = withContext(store.ioDispatcher) {
        val row = calendars.selectCalendarById(id.value).executeAsOneOrNull() ?: return@withContext null
        val pending = store.database.calendarObjectQueries.unsyncedCountOfCalendar(id.value).executeAsOne()
        CalendarDeleteInfo(row.display_name, pending.toInt())
    }

    /** KA-05: deletes an own calendar on the server and then here, with everything in it. */
    suspend fun delete(id: CalendarId): CalendarActionResult = act {
        val row = ownRow(id)
        val dav = connect().second
        when (val result = dav.deleteCalendar(row.href)) {
            is DavResult.Failed -> failureResult(result.failure)
            is DavResult.Ok -> when (result.value) {
                DeleteOutcome.Deleted, DeleteOutcome.NotFound -> {
                    removeLocally(id)
                    CalendarActionResult.DONE
                }
                DeleteOutcome.PreconditionFailed -> CalendarActionResult.FAILED
            }
        }
    }

    /**
     * Removes calendar [id] here after the server deleted it. If that fails (database error), the server state still counts:
     * the result stays DONE and a sync is requested, whose list sync removes the calendar (S2-3 review).
     */
    private fun removeLocally(id: CalendarId) {
        try {
            store.removeCalendar(id)
            reminders.allChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            scheduler.requestSoon(SyncTrigger.MANUAL)
        }
    }

    companion object {
        /**
         * An own calendar the user may rename, recolour on the server, delete and share: kind OWN and not read only. Own
         * calendars without any write right are system calendars (contact birthdays, app calendars such as Deck) and are
         * left alone (S2-3 review, S2-5 review m4).
         */
        fun isManageable(row: Calendar): Boolean =
            row.kind == CalendarKind.OWN.name && (row.can_create || row.can_modify || row.can_delete)

        /** Slugs tried for one create (the base, then `-2`, `-3`, ...). */
        const val MAX_CREATE_ATTEMPTS = 5

        /** Longest calendar name that is sent. */
        const val MAX_NAME_LENGTH = 200

        /** [raw] without control characters, trimmed and shortened; null if nothing is left. */
        fun cleanName(raw: String): String? =
            raw.filter { !it.isISOControl() }.trim().take(MAX_NAME_LENGTH).trim().takeIf { it.isNotEmpty() }
    }
}
