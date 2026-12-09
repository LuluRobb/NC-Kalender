package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.RecordingReminderRefresher
import de.lulurobb.nckalender.core.account.AccountRepository
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.addAccount
import de.lulurobb.nckalender.core.occurrence.OccEnv
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.store.db.Calendar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

val CREDENTIALS = Credentials("https://cloud.example.org", "user", "app-password")

/** The account side of a run: what [AuthRejectionHandler] tells the engine, and a record of what it was asked. */
class FakeAuth : AuthRejectionHandler {
    var credentials: Credentials? = CREDENTIALS
    var unavailable = false
    var outcome = AuthRejectionOutcome.MARKED_INVALID
    val rejected = mutableListOf<Credentials>()
    var credentialCalls = 0

    override suspend fun credentialsForRun(): Credentials? {
        credentialCalls++
        if (unavailable) throw CredentialsUnavailableException()
        return credentials
    }

    override suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome {
        this.rejected += rejected
        return outcome
    }
}

class FakeConnectivity(initial: Boolean = true) : ConnectivityMonitor {
    private val state = MutableStateFlow(initial)
    override val online: StateFlow<Boolean> get() = state
    fun set(online: Boolean) {
        state.value = online
    }
}

/**
 * Everything of a sync test: real database, store, materializer (as in production), a [FakeDavServer], the engine, with an
 * account row for "user" and a calendar "work" on the server.
 */
class SyncEnv(uploads: UploadPhase = UploadPhase.None, realUpload: Boolean = false, changeNotifier: ChangeNotifier? = null) : AutoCloseable {
    val occ = OccEnv()
    val db get() = occ.db
    val store get() = occ.store
    val clock get() = occ.clock
    val server = FakeDavServer()
    val auth = FakeAuth()
    val connectivity = FakeConnectivity()
    val reminders = RecordingReminderRefresher()
    val accounts = AccountRepository(occ.store)
    val work: FakeDavServer.FakeCalendar = server.calendar("work")
    private val factory = DavClientFactory { _, _, _ -> server }
    val engine = SyncEngine(
        occ.store, accounts, auth, factory, occ.reader, reminders, connectivity, occ.clock,
        if (realUpload) QueueUploader(occ.store, occ.clock, occ.reader) else uploads,
        changeNotifier = changeNotifier,
    )
    val scheduler = RecordingScheduler()
    val conflicts = ConflictService(occ.store, occ.reader, reminders, scheduler, occ.clock)
    val rejected = RejectedObjectService(occ.store, reminders, scheduler, occ.clock)

    init {
        occ.db.calendarQueries.deleteCalendar(occ.calendar.value)
        occ.env.db.addAccount()
    }

    suspend fun run(trigger: SyncTrigger = SyncTrigger.PERIODIC): SyncReport = engine.run(SyncRequest(trigger))

    /** A local calendar row by the server calendar's address. */
    fun row(calendar: FakeDavServer.FakeCalendar = work): Calendar = db.calendarQueries.selectCalendarByHref(calendar.href).executeAsOne()

    fun calendarId(calendar: FakeDavServer.FakeCalendar = work): CalendarId = CalendarId(row(calendar).id)

    /** The local object at [name] of [calendar], or null. */
    fun local(name: String, calendar: FakeDavServer.FakeCalendar = work) =
        db.calendarObjectQueries.selectObjectByHref(row(calendar).id, calendar.hrefOf(name)).executeAsOneOrNull()

    fun localId(name: String, calendar: FakeDavServer.FakeCalendar = work): ObjectId = ObjectId(requireNotNull(local(name, calendar)).id)

    fun state(name: String, calendar: FakeDavServer.FakeCalendar = work): ObjectState? = local(name, calendar)?.state?.let { ObjectState.valueOf(it) }

    fun objectCount(calendar: FakeDavServer.FakeCalendar = work): Int =
        db.calendarObjectQueries.selectObjectSyncInfo(row(calendar).id).executeAsList().size

    override fun close() = occ.close()
}

inline fun <T> withSync(uploads: UploadPhase = UploadPhase.None, block: (SyncEnv) -> T): T = SyncEnv(uploads).use(block)

/** A synthetic event text. */
fun event(uid: String, summary: String, day: String = "20260310"): String =
    eventText(uid, "DTSTART:${day}T090000Z", "DTEND:${day}T100000Z", "SUMMARY:$summary")

/** Records what the services asked of the scheduler. */
class RecordingScheduler : SyncScheduler {
    val requests = mutableListOf<SyncTrigger>()
    override fun requestSoon(trigger: SyncTrigger) {
        requests += trigger
    }

    override fun setInterval(interval: de.lulurobb.nckalender.model.settings.SyncInterval) = Unit

    override fun cancelAll() = Unit
}

/** A sync environment whose engine uploads the queue with the real [QueueUploader]. */
inline fun <T> withUploadSync(block: (SyncEnv) -> T): T = SyncEnv(realUpload = true).use(block)
