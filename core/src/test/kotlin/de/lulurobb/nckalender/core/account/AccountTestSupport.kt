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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
    override suspend fun check(address: String): DavResult<ServerStatus> {
        calls += address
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
    val checks = mutableListOf<Pair<String, String>>()
    val successes = mutableListOf<Pair<String, String>>()
    override suspend fun check(baseUrl: String, appPassword: String): DavResult<Boolean> {
        checks += baseUrl to appPassword
        return checkResult
    }

    override suspend fun success(baseUrl: String, appPassword: String): DavResult<Unit> {
        log.add("wipe-success")
        successes += baseUrl to appPassword
        return DavResult.Ok(Unit)
    }
}

class FakeAppPasswordApi(private val log: EventLog) {
    var revokeResult: DavResult<Unit> = DavResult.Ok(Unit)
    var hang = false
    val created = mutableListOf<Pair<String, Credentials>>()
    var revokes = 0

    fun create(baseUrl: String, credentials: Credentials): AppPasswordApi {
        created += baseUrl to credentials
        return object : AppPasswordApi {
            override suspend fun revoke(): DavResult<Unit> {
                log.add("revoke")
                revokes++
                if (hang) awaitCancellation()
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
    val principalCalls = mutableListOf<String>()

    override suspend fun currentUserPrincipal(): DavResult<String> = principalHref

    override suspend fun principal(principalHref: String): DavResult<PrincipalInfo> {
        principalCalls += principalHref
        return info
    }

    override suspend fun calendars(homeHref: String): DavResult<CalendarListing> = throw NotImplementedError()
    override suspend fun calendarRights(calendarHref: String): DavResult<RemoteRights> = throw NotImplementedError()
    override suspend fun syncCollection(calendarHref: String, syncToken: String?): DavResult<SyncDelta> = throw NotImplementedError()
    override suspend fun objectEtags(calendarHref: String): DavResult<List<HrefEtag>> = throw NotImplementedError()
    override suspend fun multiget(calendarHref: String, hrefs: List<String>): DavResult<List<FetchedObject>> = throw NotImplementedError()
    override suspend fun get(href: String): DavResult<FetchedObject?> = throw NotImplementedError()
    override suspend fun put(href: String, ics: String, precondition: Precondition, suppressScheduling: Boolean): DavResult<PutOutcome> = throw NotImplementedError()
    override suspend fun delete(href: String, etag: String): DavResult<DeleteOutcome> = throw NotImplementedError()
}

class RecordingSyncScheduler(private val log: EventLog) : SyncScheduler {
    val requests = mutableListOf<SyncTrigger>()
    var cancelAllCount = 0
    override fun requestSoon(trigger: SyncTrigger) {
        requests += trigger
    }

    override fun setInterval(interval: SyncInterval) = Unit

    override fun cancelAll() {
        log.add("cancel-sync-work")
        cancelAllCount++
    }
}

class RecordingSyncControl(private val log: EventLog) : SyncControl {
    var stopAndBlockCount = 0
    var blockCount = 0
    var unblockCount = 0
    override suspend fun stopAndBlock() {
        log.add("stop-sync")
        stopAndBlockCount++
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
    override fun scheduleNext(at: Instant?) {
        log.add("alarm-cancel")
        scheduled += at
    }

    override fun exactAllowed(): Boolean = true
}

class RecordingNotifier(private val log: EventLog) : ReminderNotifier {
    override fun show(reminder: DueReminder) = Unit
    override fun cancelAll() {
        log.add("notifications-cancel")
    }
}

class RecordingCredentials(private val log: EventLog, initial: Credentials? = null) : CredentialStore {
    var stored: Credentials? = initial
    override fun load(): Credentials? = stored
    override fun save(credentials: Credentials) {
        stored = credentials
    }

    override fun clear() {
        log.add("credentials-clear")
        stored = null
    }
}

class RecordingWiper(private val log: EventLog) : LocalDataWiper {
    var failWith: RuntimeException? = null
    override fun wipeFiles() {
        log.add("wipe-files")
        failWith?.let { throw it }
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

/** All parts of the account code over a real in-memory database and fakes for ports and `:remote`. */
class AccountHarness : AutoCloseable {
    val env = TestEnv()
    val clock = env.clock
    val log = EventLog()
    val status = FakeStatusApi()
    val loginFlow = FakeLoginFlowApi(clock)
    val wipe = FakeWipeApi(log)
    val appPassword = FakeAppPasswordApi(log)
    val dav = FakeDavClient()
    val remote = FakeAccountRemote(status, loginFlow, wipe, appPassword, dav)
    val accounts = AccountRepository(env.store)
    val credentials = RecordingCredentials(log)
    val pendingLogins = InMemoryPendingLoginStore()
    val scheduler = RecordingSyncScheduler(log)
    val control = RecordingSyncControl(log)
    val alarms = RecordingAlarms(log)
    val notifier = RecordingNotifier(log)
    val wiper = RecordingWiper(log)
    var databaseClosed = 0
    val closer = DatabaseCloser {
        log.add("db-close")
        databaseClosed++
    }
    val settingsStore = InMemorySettingsStore()
    val settings = SettingsService(settingsStore, scheduler)
    val teardown = AccountTeardown(control, scheduler, alarms, notifier, credentials, pendingLogins, closer, wiper)
    val accountService = AccountService(remote, accounts, credentials, settings, teardown)
    val logoutService = LogoutService(remote, env.store, accounts, credentials, teardown)

    /** A flow whose virtual time is the test scheduler's time (the 20 minute expiry runs on it too). */
    fun setupFlow(test: TestScope, scope: CoroutineScope = CoroutineScope(Job() + StandardTestDispatcher(test.testScheduler))): SetupFlow =
        SetupFlow(
            scope = scope, remote = remote, accounts = accounts, credentialStore = credentials, pendingLogins = pendingLogins,
            syncScheduler = scheduler, syncControl = control, time = clock,
            ticker = { test.testScheduler.currentTime * 1_000_000L },
            pollInterval = Duration.ofSeconds(2),
        )

    /** Writes an existing account the way a finished setup would (KO-01). */
    suspend fun existingAccount(userId: String = "alice", state: de.lulurobb.nckalender.model.account.AccountState = de.lulurobb.nckalender.model.account.AccountState.ACTIVE) {
        accounts.saveDiscovered(
            BASE, "alice-login",
            AccountDiscovery(userId, "/remote.php/dav/principals/users/$userId/", "/remote.php/dav/calendars/$userId/", "Alice Example", null, listOf("mailto:alice@example.org")),
            "30.0.1", clock.now(),
        )
        accounts.setState(state)
        credentials.save(Credentials(BASE, "alice-login", "old-app-password"))
    }

    override fun close() {
        env.close()
    }
}

/** Collects every value of the view in order, from the moment it is called. */
fun TestScope.recordViews(flow: SetupFlow): MutableList<SetupView> {
    val views = mutableListOf<SetupView>()
    flow.view.onEach { views += it }.launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
    return views
}
