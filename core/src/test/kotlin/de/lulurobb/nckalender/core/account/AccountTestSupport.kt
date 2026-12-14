@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.reminder.AlarmScheduler
import de.lulurobb.nckalender.core.reminder.DueReminder
import de.lulurobb.nckalender.core.reminder.ReminderNotifier
import de.lulurobb.nckalender.core.settings.InMemorySettingsStore
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.CalendarListing
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.DeleteOutcome
import de.lulurobb.nckalender.remote.dav.FetchedObject
import de.lulurobb.nckalender.remote.dav.HrefEtag
import de.lulurobb.nckalender.remote.dav.MultigetEntry
import de.lulurobb.nckalender.remote.dav.Precondition
import de.lulurobb.nckalender.remote.dav.PrincipalInfo
import de.lulurobb.nckalender.remote.dav.PutOutcome
import de.lulurobb.nckalender.remote.dav.RemoteRights
import de.lulurobb.nckalender.remote.dav.SyncDelta
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.AppPasswordApi
import de.lulurobb.nckalender.remote.login.LoginFlowApi
import de.lulurobb.nckalender.remote.login.LoginFlowStart
import de.lulurobb.nckalender.remote.login.LoginPollResult
import de.lulurobb.nckalender.remote.login.ServerStatus
import de.lulurobb.nckalender.remote.login.StatusApi
import de.lulurobb.nckalender.remote.login.WipeApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.time.Duration
import java.time.Instant

const val BASE = "https://cloud.example.org"

/** One ordered log that all recording fakes of a test write to, to check the order of steps. */
class EventLog {
    val events = mutableListOf<String>()
    fun add(event: String) {
        events += event
    }
}

fun ok(status: ServerStatus = ServerStatus(BASE, "30.0.2", maintenance = false, needsDbUpgrade = false, hostChanged = false)) = DavResult.Ok(status)

fun <T> failed(failure: RemoteFailure): DavResult<T> = DavResult.Failed(failure)

class FakeStatusApi : StatusApi {
    var result: DavResult<ServerStatus> = ok()
    val calls = mutableListOf<String>()

    /** Runs inside every check, e.g. to hold it (the view is "checking" meanwhile). */
    var onCheck: suspend () -> Unit = {}
    override suspend fun check(address: String): DavResult<ServerStatus> {
        calls += address
        onCheck()
        return result
    }
}

class FakeLoginFlowApi(private val clock: de.lulurobb.nckalender.core.time.TimeSource) : LoginFlowApi {
    var startResult: DavResult<LoginFlowStart>? = null
    val startCalls = mutableListOf<String>()
    val pollScript = ArrayDeque<DavResult<LoginPollResult>>()
    var pollWhenEmpty: DavResult<LoginPollResult> = DavResult.Ok(LoginPollResult.Pending)
    val polls = mutableListOf<Pair<String, String>>()

    override suspend fun start(baseUrl: String): DavResult<LoginFlowStart> {
        startCalls += baseUrl
        return startResult ?: DavResult.Ok(LoginFlowStart("$baseUrl/index.php/login/v2/flow/login-token", "poll-token-${startCalls.size}", clock.now()))
    }

    override suspend fun poll(baseUrl: String, pollToken: String): DavResult<LoginPollResult> {
        polls += baseUrl to pollToken
        return pollScript.removeFirstOrNull() ?: pollWhenEmpty
    }
}

class FakeWipeApi(private val log: EventLog) : WipeApi {
    var checkResult: DavResult<Boolean> = DavResult.Ok(false)
    val checks = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
    val successes = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()

    /** Runs inside every check, e.g. to hold it or to change state meanwhile. */
    var onCheck: suspend () -> Unit = {}

    /** Makes the confirmation hang until cancelled. */
    var successHangs = false
    override suspend fun check(baseUrl: String, appPassword: String): DavResult<Boolean> {
        checks += baseUrl to appPassword
        onCheck()
        return checkResult
    }

    override suspend fun success(baseUrl: String, appPassword: String): DavResult<Unit> {
        log.add("wipe-success")
        successes += baseUrl to appPassword
        if (successHangs) awaitCancellation()
        return DavResult.Ok(Unit)
    }
}

class FakeAppPasswordApi(private val log: EventLog) {
    var revokeResult: DavResult<Unit> = DavResult.Ok(Unit)
    var hang = false
    var throwOnRevoke: RuntimeException? = null
    val created = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Credentials>>()
    var revokes = 0

    fun create(baseUrl: String, credentials: Credentials): AppPasswordApi {
        created += baseUrl to credentials
        return object : AppPasswordApi {
            override suspend fun revoke(): DavResult<Unit> {
                log.add("revoke")
                revokes++
                if (hang) awaitCancellation()
                throwOnRevoke?.let { throw it }
                return revokeResult
            }
        }
    }
}

class FakeDavClient : DavClient {
    var principalHref: DavResult<String> = DavResult.Ok("/remote.php/dav/principals/users/alice/")
    var info: DavResult<PrincipalInfo> = DavResult.Ok(
        PrincipalInfo("/remote.php/dav/calendars/alice/", "Alice Example", "/remote.php/dav/calendars/alice/personal/", listOf("mailto:alice@example.org", "mailto:a.example@example.org")),
    )
    val principalLookups = mutableListOf<String>()

    /** Runs inside every discovery, e.g. to hold it (the view is "discovering" meanwhile). */
    var onPrincipal: suspend () -> Unit = {}
    var principalCalls = 0

    override suspend fun currentUserPrincipal(): DavResult<String> {
        principalCalls++
        onPrincipal()
        return principalHref
    }

    override suspend fun principal(principalHref: String): DavResult<PrincipalInfo> {
        principalLookups += principalHref
        return info
    }

    override suspend fun calendars(homeHref: String): DavResult<CalendarListing> = throw NotImplementedError()
    override suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights> = throw NotImplementedError()
    override suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta> = throw NotImplementedError()
    override suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>> = throw NotImplementedError()
    override suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<MultigetEntry>> = throw NotImplementedError()
    override suspend fun get(href: String): DavResult<FetchedObject?> = throw NotImplementedError()
    override suspend fun put(href: String, ics: String, precondition: Precondition, suppressScheduling: Boolean): DavResult<PutOutcome> = throw NotImplementedError()
    override suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome> = throw NotImplementedError()
}

class RecordingSyncScheduler(private val log: EventLog) : SyncScheduler {
    val requests = mutableListOf<SyncTrigger>()
    var cancelAllCount = 0

    /** Runs inside cancelAll, e.g. to cancel the caller like WorkManager cancels the running worker. */
    var onCancelAll: () -> Unit = {}
    override fun requestSoon(trigger: SyncTrigger) {
        requests += trigger
    }

    override fun setInterval(interval: SyncInterval) = Unit

    override fun cancelAll() {
        log.add("cancel-sync-work")
        cancelAllCount++
        onCancelAll()
    }
}

class RecordingSyncControl(private val log: EventLog) : SyncControl {
    @Volatile var stopAndBlockCount = 0
    @Volatile var blockCount = 0
    @Volatile var unblockCount = 0
    var stopFailure: RuntimeException? = null
    var stopHangs = false
    override suspend fun stopAndBlock() {
        log.add("stop-sync")
        stopAndBlockCount++
        stopFailure?.let { throw it }
        if (stopHangs) awaitCancellation()
    }

    override fun block() {
        log.add("block-sync")
        blockCount++
    }

    override fun unblock() {
        unblockCount++
    }
}

class RecordingAlarms(private val log: EventLog) : AlarmScheduler {
    val scheduled = mutableListOf<Instant?>()
    var failWith: RuntimeException? = null
    var onSchedule: () -> Unit = {}
    override fun scheduleNext(at: Instant?) {
        log.add("alarm-cancel")
        onSchedule()
        scheduled += at
        failWith?.let { throw it }
    }

    override fun exactAllowed(): Boolean = true
}

class RecordingNotifier(private val log: EventLog) : ReminderNotifier {
    override fun show(reminder: DueReminder) = Unit
    override fun cancelAll() {
        log.add("notifications-cancel")
    }
}

/** Credential store with a log and switchable failures. [unavailable] makes load throw the "try again later" exception. */
class RecordingCredentials(private val log: EventLog, initial: Credentials? = null) : CredentialStore {
    @Volatile var stored: Credentials? = initial
    var unavailable = false
    var saveFailure: RuntimeException? = null
    var clearFailure: RuntimeException? = null
    val saves = mutableListOf<Credentials>()
    @Volatile var loadCount = 0
    override fun load(): Credentials? {
        loadCount++
        if (unavailable) throw CredentialsUnavailableException()
        return stored
    }

    /** Runs at the start of every save, e.g. to queue another coroutine that runs before the caller goes on. */
    var onSave: () -> Unit = {}

    override fun save(credentials: Credentials) {
        onSave()
        saveFailure?.let { throw it }
        saves += credentials
        stored = credentials
    }

    override fun clear() {
        log.add("credentials-clear")
        clearFailure?.let { throw it }
        stored = null
    }
}

/** Pending-login store over an in-memory one, with a log and switchable failures. */
class FaultyPendingLoginStore(private val log: EventLog, private val delegate: InMemoryPendingLoginStore = InMemoryPendingLoginStore()) : PendingLoginStore {
    var loadFailure: RuntimeException? = null
    var saveFailure: RuntimeException? = null
    var clearFailure: RuntimeException? = null
    var saveCount = 0
    var clearCount = 0
    @Volatile var loadCount = 0
    override fun load(): PendingLogin? {
        loadCount++
        loadFailure?.let { throw it }
        return delegate.load()
    }

    var onSave: () -> Unit = {}
    override fun save(login: PendingLogin) {
        onSave()
        saveFailure?.let { throw it }
        saveCount++
        delegate.save(login)
    }

    override fun clear() {
        log.add("pending-clear")
        clearCount++
        clearFailure?.let { throw it }
        delegate.clear()
    }
}

class RecordingWiper(private val log: EventLog) : LocalDataWiper {
    var failWith: RuntimeException? = null
    var onWipe: () -> Unit = {}
    override fun wipeFiles() {
        log.add("wipe-files")
        onWipe()
        failWith?.let { throw it }
    }
}

/**
 * In-memory teardown marker with switchable failures. [kind] is what is pending (null = nothing); a remote wipe is never
 * downgraded to a logout, like in the registry marker.
 */
class FakeTeardownMarker : TeardownMarker {
    @Volatile var kind: TeardownKind? = null
    val pending: Boolean get() = kind != null
    var markFailure: RuntimeException? = null
    var completeFailure: RuntimeException? = null
    @Volatile var markCount = 0
    @Volatile var completeCount = 0

    /** Runs inside every mark, before it is stored. */
    var onMark: () -> Unit = {}

    override suspend fun pendingKind(): TeardownKind? = kind

    override suspend fun mark(kind: TeardownKind) {
        onMark()
        markFailure?.let { throw it }
        markCount++
        this.kind = if (this.kind == TeardownKind.REMOTE_WIPE || kind == TeardownKind.REMOTE_WIPE) TeardownKind.REMOTE_WIPE else kind
    }

    override suspend fun complete() {
        completeFailure?.let { throw it }
        completeCount++
        kind = null
    }
}

class FakeAccountRemote(
    val status: FakeStatusApi,
    val loginFlow: FakeLoginFlowApi,
    val wipe: FakeWipeApi,
    val appPassword: FakeAppPasswordApi,
    val dav: FakeDavClient,
) : AccountRemote {
    val davCredentials = mutableListOf<Pair<String, Credentials>>()
    override fun status(): StatusApi = status
    override fun loginFlow(): LoginFlowApi = loginFlow
    override fun wipe(): WipeApi = wipe
    override fun appPassword(baseUrl: String, credentials: Credentials): AppPasswordApi = appPassword.create(baseUrl, credentials)
    override fun dav(baseUrl: String, credentials: Credentials): DavClient {
        davCredentials += baseUrl to credentials
        return dav
    }
}

/** A database in a real file with an objects folder, so tests can check that the files are really gone after a wipe. */
class FileDb(private val clock: de.lulurobb.nckalender.core.time.TimeSource) : AutoCloseable {
    val dir: java.io.File = java.nio.file.Files.createTempDirectory("nck-account-files").toFile()
    val dbFile: java.io.File = dir.resolve("nckalender.db")
    val objectsDir: java.io.File = dir.resolve("objects")
    val driver = app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver(
        "jdbc:sqlite:" + dbFile.path,
        java.util.Properties().apply { put("foreign_keys", "true") },
    )
    val store = de.lulurobb.nckalender.core.store.LocalStore(
        de.lulurobb.nckalender.store.createDatabase(driver, initializeSchema = true), objectsDir, clock,
        de.lulurobb.nckalender.core.store.ObjectWriteListener.None, kotlinx.coroutines.Dispatchers.Unconfined,
    )

    /** What the platform wiper does: deletes the database file and the objects folder. */
    fun deleteFiles() {
        check(dbFile.delete()) { "database file not deleted" }
        objectsDir.mkdirs()
        objectsDir.resolve("large.ics").writeText("x")
        check(objectsDir.deleteRecursively())
    }

    override fun close() {
        runCatching { driver.close() }
        dir.deleteRecursively()
    }
}

/**
 * All parts of the account code over a real in-memory database and fakes for ports and `:remote`. The closer REALLY
 * closes the database (B1): any read after the teardown fails. [ioDispatcher] is what the services and the flow run on;
 * tests pass a virtual-time dispatcher ([TestScope.harness]) or a multi-threaded one.
 */
class AccountHarness(val ioDispatcher: CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Unconfined, val fileDb: FileDb? = null) : AutoCloseable {
    val env = TestEnv()
    val clock = env.clock
    val store = fileDb?.store ?: env.store
    val log = EventLog()
    val status = FakeStatusApi()
    val loginFlow = FakeLoginFlowApi(clock)
    val wipe = FakeWipeApi(log)
    val appPassword = FakeAppPasswordApi(log)
    val dav = FakeDavClient()
    val remote = FakeAccountRemote(status, loginFlow, wipe, appPassword, dav)
    val credentials = RecordingCredentials(log)
    val pendingStore = InMemoryPendingLoginStore()
    val pendingLogins = FaultyPendingLoginStore(log, pendingStore)
    val scheduler = RecordingSyncScheduler(log)
    val control = RecordingSyncControl(log)
    val alarms = RecordingAlarms(log)
    val notifier = RecordingNotifier(log)
    val wiper = RecordingWiper(log)
    val settingsStore = InMemorySettingsStore()
    val settings = SettingsService(settingsStore, scheduler)
    val marker = FakeTeardownMarker()
    var databaseClosed = 0
    val closer = DatabaseCloser {
        log.add("db-close")
        databaseClosed++
        if (fileDb != null) fileDb.driver.close() else env.driver.close()
    }
    lateinit var teardown: AccountTeardown
    lateinit var accounts: AccountRepository
    lateinit var accountService: AccountService
    lateinit var logoutService: LogoutService
    private val flows = mutableListOf<SetupFlow>()

    init {
        wire()
    }

    private fun newTeardown(): AccountTeardown =
        AccountTeardown(control, scheduler, alarms, notifier, credentials, pendingLogins, closer, wiper, settings, marker, remote, ioDispatcher)

    private fun wire() {
        teardown = newTeardown()
        accounts = AccountRepository(store, teardown::databaseClosed)
        accountService = AccountService(remote, accounts, credentials, teardown, ioDispatcher)
        logoutService = LogoutService(remote, store, accounts, credentials, teardown, settings, null, ioDispatcher)
    }

    /** A teardown object of "the next process": new in-memory state, same stores. */
    fun restartedTeardown(): AccountTeardown = newTeardown()

    /** A flow whose virtual time is the test scheduler's time (the 20 minute expiry runs on it too). */
    fun setupFlow(test: TestScope, isDuplicate: suspend (String, String) -> Boolean = { _, _ -> false }): SetupFlow {
        // an own dispatcher on the same virtual clock: a hop to the I/O dispatcher is a real suspension point
        val flow = SetupFlow(
            dispatcher = StandardTestDispatcher(test.testScheduler), remote = remote, accounts = accounts, credentialStore = credentials, pendingLogins = pendingLogins,
            syncScheduler = scheduler, syncControl = control, time = clock,
            ticker = { test.testScheduler.currentTime * 1_000_000L },
            pollInterval = Duration.ofSeconds(2), ioDispatcher = ioDispatcher, isDuplicate = isDuplicate,
        )
        flows += flow
        logoutService = LogoutService(remote, store, accounts, credentials, teardown, settings, flow, ioDispatcher)
        return flow
    }

    /** A flow on real threads (no virtual time), for the concurrency tests. */
    fun threadedSetupFlow(dispatcher: CoroutineDispatcher, pollMillis: Long = 5): SetupFlow {
        val flow = SetupFlow(
            dispatcher = dispatcher, remote = remote, accounts = accounts, credentialStore = credentials, pendingLogins = pendingLogins,
            syncScheduler = scheduler, syncControl = control, time = clock, pollInterval = Duration.ofMillis(pollMillis), ioDispatcher = ioDispatcher,
        )
        flows += flow
        logoutService = LogoutService(remote, store, accounts, credentials, teardown, settings, flow, ioDispatcher)
        return flow
    }

    /** Writes an existing account the way a finished setup would (KO-01). */
    suspend fun existingAccount(userId: String = "alice", state: de.lulurobb.nckalender.model.account.AccountState = de.lulurobb.nckalender.model.account.AccountState.ACTIVE) {
        accounts.saveDiscovered(
            BASE, "alice-login",
            AccountDiscovery(userId, "/remote.php/dav/principals/users/$userId/", "/remote.php/dav/calendars/$userId/", "Alice Example", null, listOf("mailto:alice@example.org")),
            "30.0.1", clock.now(),
        )
        accounts.setState(state)
        credentials.save(Credentials(BASE, "alice-login", "old-app-password"))
        credentials.saves.clear()
    }

    override fun close() {
        flows.forEach { it.close() }
        env.close()
        fileDb?.close()
    }
}

/** A harness whose services run on the virtual time of this test. */
fun TestScope.harness(fileDb: FileDb? = null): AccountHarness = AccountHarness(StandardTestDispatcher(testScheduler), fileDb)

/** Collects every value of the view in order, from the moment it is called. */
fun TestScope.recordViews(flow: SetupFlow): MutableList<SetupView> {
    val views = mutableListOf<SetupView>()
    flow.view.onEach { views += it }.launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
    return views
}
