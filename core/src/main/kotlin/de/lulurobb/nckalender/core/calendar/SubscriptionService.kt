package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.sync.CalendarListSync
import de.lulurobb.nckalender.core.sync.ConnectivityMonitor
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.RunAbort
import de.lulurobb.nckalender.core.sync.RunState
import de.lulurobb.nckalender.core.sync.SubscriptionPolicy
import de.lulurobb.nckalender.core.sync.SubscriptionStrategy
import de.lulurobb.nckalender.core.sync.SyncGate
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.SubscriptionAddress
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.DeleteOutcome
import de.lulurobb.nckalender.remote.dav.MkcalendarOutcome
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.CancellationException

/**
 * Subscriptions on the server (FR-05 add, FR-04 remove), online only (KA-06), inside the sync gate like the calendar
 * management (7.1).
 *
 * - **Add:** the address is normalised ([SubscriptionAddress.normalize]: `webcal://` becomes `https://`); a refused address
 *   or a blank name is FAILED without a request. `MKCOL` in the calendar home with `cs:subscribed` and `cs:source`, the slug
 *   from the name ([CalendarSlug], another one on 405/409, at most [CalendarAdminService.MAX_CREATE_ATTEMPTS]). Then the
 *   calendar list is read once so the subscription appears in the drawer; its events follow when Nextcloud has loaded the
 *   address (a background job on the server) and the next sync reads the cached copy ([SubscriptionStrategy]).
 * - **Remove:** `DELETE` of the subscription collection, then the local calendar with its events goes in one transaction
 *   and the reminder planning is told. 404 counts as removed. Only calendars of kind [CalendarKind.SUBSCRIPTION]; others
 *   are NO_PERMISSION without a request.
 */
class SubscriptionService internal constructor(
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val online: OnlineActions,
    private val reminders: ReminderRefresher,
    private val scheduler: SyncScheduler,
    time: TimeSource,
    strategy: SubscriptionStrategy,
) {
    constructor(
        store: LocalStore,
        accounts: AccountRepository,
        auth: AuthRejectionHandler,
        davFactory: DavClientFactory,
        connectivity: ConnectivityMonitor,
        reminders: ReminderRefresher,
        scheduler: SyncScheduler,
        gate: SyncGate,
        time: TimeSource,
    ) : this(
        store, accounts, OnlineActions(store, accounts, auth, davFactory, connectivity, scheduler, gate), reminders, scheduler, time,
        SubscriptionPolicy.STRATEGY,
    )

    private val calendars get() = store.database.calendarQueries
    private val listSync = CalendarListSync(store, accounts, time, strategy)

    private suspend fun act(action: suspend () -> CalendarActionResult): CalendarActionResult =
        online.run(exclusive = true, onStop = { it }, action = action)

    /** FR-05: subscribes to [address] as [name] with the colour [colorRgb] (0xRRGGBB). */
    suspend fun add(address: String, name: String, colorRgb: Int): CalendarActionResult = act {
        val source = SubscriptionAddress.normalize(address) ?: return@act CalendarActionResult.FAILED
        val displayName = CalendarAdminService.cleanName(name) ?: return@act CalendarActionResult.FAILED
        val (account, dav) = online.connect()
        val home = account.calendarHomeHref.let { if (it.endsWith("/")) it else "$it/" }
        val taken = calendars.selectAllCalendars().executeAsList().map { it.href }.toSet()
        val candidates = CalendarSlug.candidates(CalendarSlug.of(displayName), CalendarAdminService.MAX_CREATE_ATTEMPTS) { "$home$it/" !in taken }
        for (slug in candidates) {
            when (val result = dav.createSubscription("$home$slug/", displayName, colorRgb and 0xFFFFFF, source)) {
                is DavResult.Failed -> return@act online.failureResult(result.failure)
                is DavResult.Ok -> if (result.value == MkcalendarOutcome.Created) {
                    refreshList(dav, account)
                    return@act CalendarActionResult.DONE
                }
            }
        }
        CalendarActionResult.FAILED
    }

    /** FR-04: removes the subscription [id] on the server and here. */
    suspend fun remove(id: CalendarId): CalendarActionResult = act {
        val row = calendars.selectCalendarById(id.value).executeAsOneOrNull() ?: return@act CalendarActionResult.NOT_FOUND
        if (row.kind != CalendarKind.SUBSCRIPTION.name) return@act CalendarActionResult.NO_PERMISSION
        val dav = online.connect().second
        when (val result = dav.deleteCalendar(row.href)) {
            is DavResult.Failed -> online.failureResult(result.failure)
            is DavResult.Ok -> when (result.value) {
                DeleteOutcome.Deleted, DeleteOutcome.NotFound -> {
                    // The server state counts: a failed local removal is left to the next sync (S2-3 review).
                    try {
                        store.removeCalendar(id)
                        reminders.allChanged()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        scheduler.requestSoon(SyncTrigger.MANUAL)
                    }
                    CalendarActionResult.DONE
                }
                DeleteOutcome.PreconditionFailed -> CalendarActionResult.FAILED
            }
        }
    }

    /** Reads the calendar list once so the new subscription shows; on any failure the next sync brings it. */
    private suspend fun refreshList(dav: DavClient, account: AccountRecord) {
        try {
            listSync.sync(dav, account, RunState(), countMissing = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: RunAbort) {
            // The sync requested below brings the list.
        }
        // The events come with a sync run (the server may still be loading the address).
        scheduler.requestSoon(SyncTrigger.MANUAL)
    }
}
