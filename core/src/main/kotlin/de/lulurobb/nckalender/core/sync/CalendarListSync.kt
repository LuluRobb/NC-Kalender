package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AccountDiscovery
import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.CalendarNames
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.RemoteCalendar
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.remote.dav.RemoteSubscription
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.store.db.Calendar
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Step 2 of the sync run (7.5, 7.3, KA-01, TE-14): the principal data once a day, the calendar list with the rights, the
 * plausibility rules for removing calendars (M7) and the handling of revoked write access.
 *
 * Local values of a calendar (hidden, own colour, the sync bookkeeping) survive the update of the server properties (KA-02,
 * KA-03); a calendar that shows up again gets `missing_count = 0`.
 *
 * **Rights are trusted carefully (M1).** A list that is not plausible never changes the rights of a calendar it names. On a
 * plausible list, a loss of rights is first confirmed with a rights request of the calendar itself (a missing privilege set
 * reads as "no rights" and must not destroy waiting changes); only a confirmed loss is applied and gives up waiting changes.
 *
 * **Calendars disappear slowly (M7, m14).** A calendar missing from a plausible list counts one missing run; it is removed when
 * it was missing twice and at least 24 hours lie between the first observation (kept in memory per process; a restart only
 * delays the removal) and now. A list from which more than half of the calendars (at least two) vanish at once is not trusted.
 */
internal class CalendarListSync(
    private val store: LocalStore,
    private val accounts: AccountRepository,
    private val time: TimeSource,
    private val subscriptionStrategy: SubscriptionStrategy = SubscriptionPolicy.STRATEGY,
) {
    private val calendars get() = store.database.calendarQueries
    private val objects get() = store.database.calendarObjectQueries
    private val notices get() = store.database.noticeQueries
    private val syncState get() = store.database.syncStateQueries

    /** When a calendar was first seen missing from a trustworthy list, by calendar id. */
    private val firstMissing = ConcurrentHashMap<Long, Instant>()

    /**
     * Refreshes the principal data (home, default calendar, addresses) when it is due: never checked, older than a day, or a
     * manual run (7.3 step 2). A failure that does not end the run keeps the stored data and is recorded as the problem of a
     * partial run (m9). Returns the account as it is afterwards.
     */
    suspend fun refreshPrincipalIfDue(dav: DavClient, account: AccountRecord, trigger: SyncTrigger, state: RunState): AccountRecord {
        val now = time.now()
        val last = syncState.selectSyncState().executeAsOneOrNull()?.last_principal_check_at?.let(Instant::ofEpochMilli)
        val due = trigger == SyncTrigger.MANUAL || last == null || Duration.between(last, now) >= SyncPolicy.PRINCIPAL_EVERY
        if (!due) return account
        val info = when (val result = dav.principal(account.principalHref)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> {
                if (result.failure.endsRun()) throw RunAbort(result.failure)
                state.partial(result.failure.toProblem() ?: SyncProblem.PROTOCOL)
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
     * Reads the calendar list and applies it. Returns the remote calendars by href, for the download step. A 404 on the home
     * is a protocol problem (the stored address is wrong), not "nothing there".
     *
     * [countMissing] false (the list refresh right after a calendar was created, KA-04) only adds and updates calendars and
     * never counts or removes missing ones, so that refresh does not speed up the slow removal of M7.
     */
    suspend fun sync(dav: DavClient, account: AccountRecord, state: RunState, countMissing: Boolean = true): Map<String, RemoteCalendar> {
        val listing = when (val result = dav.calendars(account.calendarHomeHref)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> throw RunAbort(if (result.failure == RemoteFailure.NotFound) RemoteFailure.Protocol("missing-home") else result.failure)
        }
        val localBefore = calendars.selectAllCalendars().executeAsList()
        val localByHref = localBefore.associateBy { it.href }
        val plausible = listing.isPlausible
        val remote = LinkedHashMap<String, RemoteCalendar>()
        for ((index, listed) in listing.calendars.withIndex()) {
            val old = localByHref[listed.href]
            val rights = if (isSystemCalendar(listed)) RemoteRights.NONE else trustedRights(dav, old, listed, plausible)
            val calendar = listed.copy(rights = rights)
            remote[calendar.href] = calendar
            store.transaction<Unit> { upsert(calendar, old, index, account, state, plausible) }
        }
        for ((index, subscription) in listing.subscriptions.withIndex()) {
            val calendar = subscriptionCalendar(dav, subscription, state)
            remote[subscription.href] = calendar.first
            store.transaction<Unit> { upsertSubscription(subscription, calendar.first, calendar.second, listing.calendars.size + index) }
        }
        // M7: only a plausible list that is not empty while calendars exist locally may count a calendar as missing, and a
        // list from which most calendars vanish at once is not believed (m14).
        // A calendar that is listed again starts its 24 hour span afresh, whatever kind of listing this was: removeMissing does
        // not run for a refresh without counting or for a list that is not trusted, and a stale first-missing time would
        // shorten the span of a later miss.
        for (local in localBefore) if (local.href in remote) firstMissing.remove(local.id)
        val vanished = localBefore.count { it.href !in remote }
        val mass = vanished >= 2 && vanished * 2 > localBefore.size
        val trustworthy = plausible && !mass && (remote.isNotEmpty() || localBefore.isEmpty())
        if (countMissing && trustworthy && remote.isNotEmpty()) removeMissing(remote.keys, state)
        return remote
    }

    /**
     * The rights to store for a calendar. An implausible list changes nothing for a calendar we know. A listed loss of rights
     * is confirmed with the rights request of the calendar; if that does not confirm it (or fails without ending the run) the
     * stored rights stay.
     */
    private suspend fun trustedRights(dav: DavClient, old: Calendar?, listed: RemoteCalendar, plausible: Boolean): RemoteRights {
        if (old == null) return listed.rights
        val stored = RemoteRights(old.can_create, old.can_modify, old.can_delete)
        if (!plausible) return stored
        if (!WriteRevocation.lost(old, listed.rights)) return listed.rights
        return when (val result = dav.calendarRights(listed.href)) {
            is DavResult.Ok -> result.value
            is DavResult.Failed -> if (result.failure.endsRun()) throw RunAbort(result.failure) else stored
        }
    }

    private fun upsert(calendar: RemoteCalendar, old: Calendar?, index: Int, account: AccountRecord, state: RunState, plausible: Boolean) {
        val own = calendar.ownerPrincipal == null || calendar.isOwnedBy(account.principalHref)
        val kind = if (own) CalendarKind.OWN else CalendarKind.SHARED
        val canEvent = calendar.components.isEmpty() || "VEVENT" in calendar.components
        val listedName = calendar.displayName?.takeIf { it.isNotBlank() } ?: fallbackName(calendar.href)
        // The server shows the copy of a shared calendar as "<name> (<owner>)"; the owner is shown separately ("Geteilt von").
        // Own calendars keep their name as it is. Shared copies are never renamed by the app, so the stripped name is never written back.
        val name = if (own) listedName else CalendarNames.stripOwnerSuffix(listedName, calendar.ownerDisplayName)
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
        if (old != null && plausible && WriteRevocation.lost(old, calendar.rights) &&
            WriteRevocation.drop(store, time, old.id, name, calendar.rights, state.changed) > 0
        ) {
            state.calendarsReset++
        }
    }

    /**
     * FR-04, TE-14: the calendar of a subscription and whether its events can be synced. With [SubscriptionStrategy.SERVER_CACHE]
     * the server's cached copy is read (webcal caching header); if the server answers with a plain subscription, or the
     * strategy is [SubscriptionStrategy.LIST_ONLY], the subscription is listed without events. A failure that does not end
     * the run makes this run partial and leaves the subscription without a download this time (stored events stay).
     * Whatever the server says, a subscription is never writable.
     */
    private suspend fun subscriptionCalendar(dav: DavClient, subscription: RemoteSubscription, state: RunState): Pair<RemoteCalendar, Boolean> {
        val cached = if (subscriptionStrategy != SubscriptionStrategy.SERVER_CACHE) {
            null
        } else {
            when (val result = dav.subscriptionCalendar(subscription.href)) {
                is DavResult.Ok -> result.value
                is DavResult.Failed -> {
                    if (result.failure.endsRun()) throw RunAbort(result.failure)
                    state.partial(result.failure.toProblem() ?: SyncProblem.PROTOCOL)
                    null
                }
            }
        }
        val calendar = RemoteCalendar(
            href = subscription.href,
            displayName = subscription.displayName ?: cached?.displayName,
            ctag = cached?.ctag,
            syncToken = cached?.syncToken,
            components = cached?.components.orEmpty(),
            colorRgb = subscription.colorRgb ?: cached?.colorRgb,
            order = subscription.order ?: cached?.order,
            rights = RemoteRights.NONE,
            ownerPrincipal = null,
            ownerDisplayName = null,
            readOnlyFlag = true,
        )
        return calendar to (cached != null)
    }

    private fun upsertSubscription(subscription: RemoteSubscription, calendar: RemoteCalendar, syncable: Boolean, index: Int) {
        val canEvent = calendar.components.isEmpty() || "VEVENT" in calendar.components
        calendars.upsertCalendar(
            href = calendar.href,
            displayName = calendar.displayName?.takeIf { it.isNotBlank() } ?: fallbackName(calendar.href),
            serverColor = calendar.colorRgb?.let { 0xFF000000L or (it.toLong() and 0xFFFFFFL) },
            sortOrder = (calendar.order ?: (ORDER_FALLBACK + index)).toLong(),
            kind = CalendarKind.SUBSCRIPTION.name,
            shareKind = ShareKind.NONE.name,
            ownerDisplayName = null,
            canCreate = false,
            canModify = false,
            canDelete = false,
            components = calendar.components.sorted().joinToString(","),
            syncEnabled = syncable && canEvent,
        )
        calendars.updateCalendarSubscriptionSource(subscription.source, calendar.href)
    }

    /** Counts the calendars that are not in a trustworthy list and removes the ones missing twice and for a day (M7, m14). */
    private fun removeMissing(present: Set<String>, state: RunState) {
        val now = time.now()
        store.transaction<Unit> {
            calendars.incrementMissingCountExcept(present)
            val all = calendars.selectAllCalendars().executeAsList()
            for (calendar in all) {
                if (calendar.href in present) firstMissing.remove(calendar.id) else firstMissing.putIfAbsent(calendar.id, now)
            }
            for (gone in calendars.selectCalendarsMissing(SyncPolicy.MISSING_RUNS_TO_REMOVE).executeAsList()) {
                if (gone.href in present) continue
                val first = firstMissing[gone.id] ?: now
                if (Duration.between(first, now) < SyncPolicy.MISSING_MIN_SPAN) continue
                val waiting = objects.unsyncedCountOfCalendar(gone.id).executeAsOne()
                if (waiting > 0) {
                    notices.insertNotice(NoticeKind.CALENDAR_GONE.name, gone.display_name, null, waiting, now.toEpochMilli())
                }
                store.removeCalendar(CalendarId(gone.id))
                firstMissing.remove(gone.id)
                state.calendarsRemoved++
            }
        }
    }

    /**
     * System calendars without an owner principal: the contact birthdays and calendars generated by apps such as Deck. They
     * are kept as read-only own calendars, so nothing offers to write, rename, delete or share them (S2-3 review).
     */
    private fun isSystemCalendar(calendar: RemoteCalendar): Boolean {
        if (calendar.ownerPrincipal != null) return false
        val slug = calendar.href.trimEnd('/').substringAfterLast('/')
        return slug == BIRTHDAY_SLUG || slug.startsWith(APP_GENERATED_PREFIX)
    }

    private fun fallbackName(href: String): String =
        href.trimEnd('/').substringAfterLast('/').ifBlank { "Calendar" }

    private companion object {
        /** Calendars without an order value keep the server's list order behind the ones that have one. */
        const val ORDER_FALLBACK = 10_000

        /** URI of the Nextcloud contact birthday calendar. */
        const val BIRTHDAY_SLUG = "contact_birthdays"

        /** URI prefix of calendars that Nextcloud apps (Deck and others) generate. */
        const val APP_GENERATED_PREFIX = "app-generated--"
    }
}
