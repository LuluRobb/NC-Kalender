package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.account.AccountRecord
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import java.time.Duration

/** What a run is asked to do (7.5, 7.9). The trigger decides little: a manual run refreshes the principal data and uses interactive time limits. */
data class SyncRequest(val trigger: SyncTrigger)

/** The numbers of 7.3 to 7.5 in one place. */
object SyncPolicy {
    /** 7.5 step 4.3: a full comparison at least this often (safety net). */
    val FULL_COMPARISON_EVERY: Duration = Duration.ofDays(14)

    /** 7.5 step 4.3: a calendar not synced for this long may have lost its token at the server (cleanup), so compare fully. */
    val TOKEN_MAX_AGE: Duration = Duration.ofDays(30)

    /** 7.3 step 2: the principal data is refreshed at most once a day (and on a manual run). */
    val PRINCIPAL_EVERY: Duration = Duration.ofDays(1)

    /** 7.5 step 2 (M7): a calendar missing from this many plausible lists in a row is removed. */
    const val MISSING_RUNS_TO_REMOVE: Long = 2

    /** 7.5 step 3.7 (M6): a waiting change that failed this many times with a server error (500, 502, 504) becomes REJECTED. */
    const val MAX_UPLOAD_ATTEMPTS: Int = 5

    /** 7.5 step 4.4: objects per multiget request. */
    const val DOWNLOAD_BATCH: Int = 50

    /** A calendar whose download failed is left alone by background runs for this long; a manual run tries it at once (M4). */
    val CALENDAR_BACKOFF: Duration = Duration.ofHours(6)

    /** A server that answered "report not supported" is not asked again for this long (m12). */
    val UNSUPPORTED_REPORT_MEMORY: Duration = Duration.ofDays(7)

    /** A calendar that is missing from plausible lists is removed only if this much time lies between the first and the later observation (m14). */
    val MISSING_MIN_SPAN: Duration = Duration.ofHours(24)

    /** A subscription's empty listing over stored events is believed only this long after the first empty one (cache refresh at the server). */
    val EMPTY_LISTING_MIN_SPAN: Duration = Duration.ofMinutes(10)

    /** An object that fails to download in this many runs in a row (too large, bad encoding) stops holding back the token (M5). */
    const val PERMANENT_FAILURE_RUNS: Int = 3
}

/**
 * Creates the CalDAV client for one run. The engine asks for it after it has the credentials, so no client (and no
 * password in memory) exists without a usable account. [interactive] is true for a manual run (shorter time limits).
 */
fun interface DavClientFactory {
    fun create(baseUrl: String, credentials: Credentials, interactive: Boolean): DavClient
}

/** The production [DavClientFactory] over the `:remote` factory. [xmlParsers] is the platform parser on Android. */
class RemoteDavClientFactory(
    private val factory: RemoteApiFactory,
    private val xmlParsers: XmlParserFactory,
) : DavClientFactory {
    override fun create(baseUrl: String, credentials: Credentials, interactive: Boolean): DavClient =
        factory.davClient(
            baseUrl,
            RemoteCredentials(credentials.loginName, credentials.appPassword),
            xmlParsers,
            if (interactive) HttpTimeouts.INTERACTIVE else HttpTimeouts.BACKGROUND,
        )
}

/**
 * What the upload step (7.5 step 3, AP-13b) gets: the client of the run and the account. It reads the queue and the
 * calendars itself from the `LocalStore` it was built with.
 */
class UploadContext(
    val dav: DavClient,
    val account: AccountRecord,
    val trigger: SyncTrigger,
) {
    override fun toString(): String = "UploadContext(trigger=$trigger)"
}

/**
 * Result of the upload step. The numbers go into the [de.lulurobb.nckalender.model.sync.SyncReport].
 *
 * @property uploaded objects uploaded or deleted at the server.
 * @property newConflicts conflicts that appeared during the upload.
 * @property newRejected objects that became REJECTED during the upload.
 * @property problem a problem that ended only the upload phase (STORAGE_FULL, a failing object, 7.8); the download still runs and the run is PARTIAL.
 * @property lastUploadFailed the last upload attempt failed (SY-09), shown in the sync hint.
 * @property abort a run level failure (offline, 401, certificate, 429, 503): the whole run ends, no download.
 * @property changed objects that were removed or whose text changed during the upload (the reminder planning is told).
 * @property calendarsReset calendars where waiting changes were given up because write access is gone.
 */
class UploadResult(
    val uploaded: Int = 0,
    val newConflicts: Int = 0,
    val newRejected: Int = 0,
    val problem: SyncProblem? = null,
    val lastUploadFailed: Boolean = false,
    val abort: RemoteFailure? = null,
    val changed: Set<ObjectId> = emptySet(),
    val calendarsReset: Int = 0,
) {
    override fun toString(): String = "UploadResult(uploaded=$uploaded, abort=${abort != null})"
}

/**
 * The seam for step 3 of 7.5 (upload in queue order). AP-13a ships [None]; AP-13b replaces it. It runs after the calendar
 * list was synced and before the download, once per run.
 */
fun interface UploadPhase {
    suspend fun upload(context: UploadContext): UploadResult

    companion object {
        /** Uploads nothing (the queue keeps waiting). */
        val None: UploadPhase = UploadPhase { UploadResult() }
    }
}

/** Unwinds a run at a run level failure. Carries only the failure class, no message (SE-02). */
internal class RunAbort(val failure: RemoteFailure) : RuntimeException(null, null, false, false)

/** Counters and flags of one run, filled by the phases and turned into the report at the end. */
internal class RunState {
    val changed = LinkedHashSet<ObjectId>()

    /** ER-08: what the download created, changed or deleted in calendars with notifications on, per calendar. */
    val calendarChanges = ArrayList<CalendarChanges>()
    var downloaded = 0
    var uploaded = 0
    var newConflicts = 0
    var newRejected = 0
    /** Null: no upload was attempted in this run, the earlier value stays (m8). */
    var lastUploadFailed: Boolean? = null

    /** Something did not work for one calendar, one object or the upload phase, but the run went on. */
    var partial = false

    /** The problem to show for a partial run, null if none. */
    var problem: SyncProblem? = null
    var calendarsRemoved = 0
    var calendarsReset = 0

    /** The database may be closed (wipe): nothing may be reported to the reminder planning (B1). */
    var skipReminders = false

    fun partial(problem: SyncProblem?) {
        partial = true
        if (this.problem == null) this.problem = problem
    }
}

/** The problem class that goes with a failure (7.8). Null for plain offline and for classes that are handled. */
internal fun RemoteFailure.toProblem(): SyncProblem? =
    when (this) {
        RemoteFailure.Unreachable -> null
        RemoteFailure.Certificate -> SyncProblem.CERTIFICATE
        RemoteFailure.AuthInvalid -> SyncProblem.AUTH_INVALID
        RemoteFailure.Forbidden -> SyncProblem.FORBIDDEN
        RemoteFailure.NotFound -> null
        RemoteFailure.InvalidSyncToken -> null
        is RemoteFailure.Rejected -> SyncProblem.PROTOCOL
        is RemoteFailure.Throttled -> SyncProblem.THROTTLED
        is RemoteFailure.ServerError -> SyncProblem.SERVER_ERROR
        RemoteFailure.InsufficientStorage -> SyncProblem.STORAGE_FULL
        is RemoteFailure.Protocol -> SyncProblem.PROTOCOL
    }

/**
 * True for failures that end the whole run (7.8): the server cannot be reached or does not accept us, so asking more would
 * not help. The others concern one calendar or one request and let the run go on.
 */
internal fun RemoteFailure.endsRun(): Boolean =
    when (this) {
        RemoteFailure.Unreachable, RemoteFailure.Certificate, RemoteFailure.AuthInvalid, is RemoteFailure.Throttled,
        RemoteFailure.InsufficientStorage,
        -> true
        // 500, 502, 504 and the like concern one calendar (M4); 503 (maintenance) and 429 end the run.
        is RemoteFailure.ServerError -> status == 503
        RemoteFailure.Forbidden, RemoteFailure.NotFound, RemoteFailure.InvalidSyncToken, is RemoteFailure.Rejected, is RemoteFailure.Protocol -> false
    }

/**
 * Remembers the app version of the last sync run, so that a new version forces one full comparison of every calendar (M5):
 * a parser fix can then pick up objects that were unreadable before. `:platform` implements it with the preferences; the
 * default [InMemorySyncVersionStore] only knows the current process (every start counts as an update there).
 */
interface SyncVersionStore {
    /** The version the last run saw, null if none. */
    fun lastSeen(): String?

    /** Stores the version. */
    fun remember(version: String)
}

/** Keeps the version in memory only. For tests and until `:platform` has a real store. */
class InMemorySyncVersionStore(initial: String? = null) : SyncVersionStore {
    @Volatile
    private var stored: String? = initial

    override fun lastSeen(): String? = stored

    override fun remember(version: String) {
        stored = version
    }
}
