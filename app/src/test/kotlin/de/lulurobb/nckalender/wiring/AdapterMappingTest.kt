package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.core.event.ScopeIntent
import de.lulurobb.nckalender.core.sync.RejectedSummary
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.notify.OpenOccurrenceRequest
import de.lulurobb.nckalender.platform.settings.PrefsSettingsStore
import de.lulurobb.nckalender.platform.startup.StartupState
import de.lulurobb.nckalender.state.ScopePurpose
import de.lulurobb.nckalender.ui.theme.ThemeBootstrap
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure decisions of the adapter and the activity (AP-21, AP-26). */
class AdapterMappingTest {

    @Test
    fun `the scope purpose maps to the core's scope intent`() {
        assertEquals(ScopeIntent.EDIT, ScopePurpose.EDIT.toScopeIntent())
        assertEquals(ScopeIntent.DELETE, ScopePurpose.DELETE.toScopeIntent())
    }

    @Test
    fun `the setup flow starts without an account or for a running re-login only`() {
        assertTrue(shouldStartSetupFlow(null, loginPending = false))
        assertTrue(shouldStartSetupFlow(null, loginPending = true))
        assertTrue(shouldStartSetupFlow(AccountState.AUTH_INVALID, loginPending = true))
        // A rejected account without a running login waits for the tap on the sync hint (KO-04).
        assertFalse(shouldStartSetupFlow(AccountState.AUTH_INVALID, loginPending = false))
        assertFalse(shouldStartSetupFlow(AccountState.ACTIVE, loginPending = false))
        assertFalse(shouldStartSetupFlow(AccountState.ACTIVE, loginPending = true))
    }

    @Test
    fun `only the change from offline to online counts as the network coming back`() {
        assertTrue(networkRegained(previous = false, online = true))
        assertFalse(networkRegained(previous = null, online = true))
        assertFalse(networkRegained(previous = true, online = true))
        assertFalse(networkRegained(previous = true, online = false))
        assertFalse(networkRegained(previous = false, online = false))
    }

    @Test
    fun `a notification intent opens its occurrence`() {
        val extras = OpenOccurrenceRequest(42, "uid-1", "20261209T100000").toExtras()

        val ref = openOccurrenceRef(NotificationContract.ACTION_OPEN_OCCURRENCE, extras::get)

        assertEquals(OccurrenceRef(ObjectId(42), "20261209T100000"), ref)
    }

    @Test
    fun `other intents and missing extras open nothing`() {
        val extras = OpenOccurrenceRequest(42, "uid-1", "").toExtras()
        assertNull(openOccurrenceRef("android.intent.action.MAIN", extras::get))
        assertNull(openOccurrenceRef(null, extras::get))
        assertNull(openOccurrenceRef(NotificationContract.ACTION_OPEN_OCCURRENCE) { key -> if (key == NotificationContract.EXTRA_UID) null else extras[key] })
        assertNull(openOccurrenceRef(NotificationContract.ACTION_OPEN_OCCURRENCE) { key -> if (key == NotificationContract.EXTRA_OBJECT_ID) "42" else extras[key] })
    }

    @Test
    fun `every start-up state has its screen`() {
        assertEquals(StartupScreen.LOADING, startupScreen(StartupState.NotStarted))
        assertEquals(StartupScreen.LOADING, startupScreen(StartupState.Starting))
        assertEquals(StartupScreen.APP, startupScreen(StartupState.Running))
        assertEquals(StartupScreen.TEARDOWN_INCOMPLETE, startupScreen(StartupState.TeardownIncomplete))
        assertEquals(StartupScreen.NOTHING, startupScreen(StartupState.Restarting))
        assertEquals(StartupScreen.UNSUPPORTED_VERSION, startupScreen(StartupState.UnsupportedRegistry))
        assertEquals(StartupScreen.UNSUPPORTED_VERSION, startupScreen(StartupState.UnsupportedRegistry, startFailed = true))
    }

    @Test
    fun `a start-up that threw shows the error screen until the next attempt runs`() {
        // The platform falls back to NotStarted after a failure; only the flag of the app tells it from "not begun yet".
        assertEquals(StartupScreen.START_FAILED, startupScreen(StartupState.NotStarted, startFailed = true))
        // "Erneut versuchen": the attempt runs (Starting) and the background shows again.
        assertEquals(StartupScreen.LOADING, startupScreen(StartupState.Starting, startFailed = false))
        assertEquals(StartupScreen.LOADING, startupScreen(StartupState.Starting, startFailed = true))
        // Other states win over a stale flag.
        assertEquals(StartupScreen.APP, startupScreen(StartupState.Running, startFailed = true))
        assertEquals(StartupScreen.TEARDOWN_INCOMPLETE, startupScreen(StartupState.TeardownIncomplete, startFailed = true))
        assertEquals(StartupScreen.NOTHING, startupScreen(StartupState.Restarting, startFailed = true))
    }

    private val summary = RejectedSummary(
        objectId = ObjectId(9),
        calendarId = CalendarId(3),
        calendarName = "Arbeit",
        title = "Teamrunde",
        status = 403,
        knownToServer = false,
        updatedAt = Instant.parse("2026-12-08T23:30:00Z"),
    )

    @Test
    fun `a rejected object without a readable occurrence still has a row`() {
        val detail = rejectedFallbackDetail(summary, ZoneId.of("Europe/Berlin"))

        assertEquals(OccurrenceRef(ObjectId(9), ""), detail.ref)
        assertEquals(CalendarId(3), detail.calendarId)
        assertEquals("Teamrunde", detail.title)
        // 23:30 UTC is already the next day in Berlin.
        val day = LocalDate.of(2026, 12, 9)
        assertEquals(EventTime.AllDay(day, day), detail.time)
        assertTrue(detail.uploadRejected)
        assertFalse(detail.canEdit)
    }

    @Test
    fun `the rejected event carries whether the server knows the object`() {
        val detail = rejectedFallbackDetail(summary, ZoneId.of("UTC"))
        assertFalse(rejectedEventOf(summary, detail).knownToServer)
        assertTrue(rejectedEventOf(summary.copy(knownToServer = true), detail).knownToServer)
        assertEquals(detail, rejectedEventOf(summary, detail).detail)
    }

    @Test
    fun `the settings store writes the file the theme bootstrap reads`() {
        // DA-02: the theme set in the settings reaches the window before the first frame of the next start.
        assertEquals(ThemeBootstrap.PREFS_NAME, PrefsSettingsStore.FILE_NAME)
    }

    @Test
    fun `the overview before the start reports nothing`() {
        assertEquals(0, EMPTY_SYNC_OVERVIEW.pendingCount)
        assertFalse(EMPTY_SYNC_OVERVIEW.authInvalid)
        assertFalse(EMPTY_SYNC_OVERVIEW.offline)
    }

    @Test
    fun `the app shows only when the account is read, and a broken account stream shows the error screen`() {
        assertEquals(StartupScreen.LOADING, startupScreen(StartupState.Running, accountLoaded = false))
        assertEquals(StartupScreen.APP, startupScreen(StartupState.Running, accountLoaded = true))
        assertEquals(StartupScreen.START_FAILED, startupScreen(StartupState.Running, accountLoaded = false, accountFailed = true))
        // the account signal does not change the other states
        assertEquals(StartupScreen.LOADING, startupScreen(StartupState.Starting, accountLoaded = true))
        assertEquals(StartupScreen.TEARDOWN_INCOMPLETE, startupScreen(StartupState.TeardownIncomplete, accountLoaded = false))
    }

    @Test
    fun `the account signal is set after the first value, a null account counts as loaded`() = kotlinx.coroutines.test.runTest {
        val loaded = kotlinx.coroutines.flow.MutableStateFlow(false)
        val failed = kotlinx.coroutines.flow.MutableStateFlow(false)
        val seenWhenLoaded = mutableListOf<Boolean>()
        kotlinx.coroutines.flow.flowOf<String?>(null).signalLoaded(loaded, failed).collect { seenWhenLoaded += loaded.value }
        // the value was handed on before the flag changed
        assertEquals(listOf(false), seenWhenLoaded)
        assertTrue(loaded.value)
        assertFalse(failed.value)
    }

    @Test
    fun `a failing or empty account stream sets the failed signal and never the loaded one`() = kotlinx.coroutines.test.runTest {
        for (source in listOf(
            kotlinx.coroutines.flow.flow<String?> { throw IllegalStateException("db") },
            kotlinx.coroutines.flow.emptyFlow<String?>(),
        )) {
            val loaded = kotlinx.coroutines.flow.MutableStateFlow(false)
            val failed = kotlinx.coroutines.flow.MutableStateFlow(false)
            source.signalLoaded(loaded, failed).collect { }
            assertFalse(loaded.value)
            assertTrue(failed.value)
        }
    }

    @Test
    fun `an empty slot of an account being added starts the setup flow like a first setup (KO-08)`() {
        // Add mode: the slot has no account row and no stored login, the entry is shown at once.
        assertTrue(shouldStartSetupFlow(null, loginPending = false))
    }

}
