package de.lulurobb.nckalender.core.ports

import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.InMemoryCredentialStore
import de.lulurobb.nckalender.core.account.InMemoryPendingLoginStore
import de.lulurobb.nckalender.core.account.NoOpCredentialStore
import de.lulurobb.nckalender.core.account.NoOpLocalDataWiper
import de.lulurobb.nckalender.core.account.NoOpPendingLoginStore
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.core.reminder.DueReminder
import de.lulurobb.nckalender.core.reminder.NoOpAlarmScheduler
import de.lulurobb.nckalender.core.reminder.NoOpPermissionReader
import de.lulurobb.nckalender.core.reminder.NoOpReminderNotifier
import de.lulurobb.nckalender.core.reminder.NoOpReminderRefresher
import de.lulurobb.nckalender.core.settings.InMemorySettingsStore
import de.lulurobb.nckalender.core.sync.NoOpConnectivityMonitor
import de.lulurobb.nckalender.core.sync.NoOpSyncScheduler
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.core.update.NoOpApkInstaller
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.update.UpdateFailure
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The no-op and in-memory implementations of the ports (M1): they do nothing harmful and answer neutrally. */
class PortsTest {

    @Test
    fun `no-op sync and reminder ports accept every call`() {
        NoOpSyncScheduler.requestSoon(SyncTrigger.MANUAL)
        NoOpSyncScheduler.setInterval(SyncInterval.MANUAL)
        NoOpSyncScheduler.cancelAll()
        NoOpAlarmScheduler.scheduleNext(Instant.parse("2026-01-01T00:00:00Z"))
        NoOpAlarmScheduler.scheduleNext(null)
        NoOpReminderNotifier.cancelAll()
        NoOpReminderRefresher.objectsChanged(listOf(ObjectId(1)))
        NoOpReminderRefresher.allChanged()
        NoOpLocalDataWiper.wipeFiles()
    }

    @Test
    fun `no-op ports answer neutrally`() {
        assertTrue(NoOpAlarmScheduler.exactAllowed())
        assertTrue(NoOpConnectivityMonitor.online.value)
        assertTrue(NoOpPermissionReader.read().notificationsAllowed)
        assertTrue(NoOpPermissionReader.read().exactAlarmsAllowed)
        assertNull(NoOpCredentialStore.load())
        assertNull(NoOpPendingLoginStore.load())
        assertFalse(NoOpApkInstaller.canRequestInstalls())
    }

    @Test
    fun `the no-op installer fails with INSTALL_FAILED`() = runTest {
        assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), NoOpApkInstaller.install(File("update.apk")))
    }

    @Test
    fun `the no-op credential store forgets what it is given`() {
        NoOpCredentialStore.save(Credentials("https://cloud.example.org", "user", "app-password"))
        assertNull(NoOpCredentialStore.load())
    }

    @Test
    fun `the in-memory stores keep and clear their value`() {
        val credentials = InMemoryCredentialStore()
        val login = InMemoryPendingLoginStore()
        val saved = Credentials("https://cloud.example.org", "user", "app-password")
        credentials.save(saved)
        assertEquals(saved, credentials.load())
        credentials.clear()
        assertNull(credentials.load())

        val pending = PendingLogin("https://cloud.example.org", "https://cloud.example.org/login/v2/flow/x", "poll-token", Instant.EPOCH)
        login.save(pending)
        assertEquals(pending, login.load())
        login.clear()
        assertNull(login.load())
    }

    @Test
    fun `the in-memory settings store applies updates to its flow`() {
        val store = InMemorySettingsStore()
        store.update { it.copy(weekStart = WeekStart.SUNDAY) }
        assertEquals(WeekStart.SUNDAY, store.settings.value.weekStart)
    }

    @Test
    fun `SE-02 secrets and event content stay out of toString`() {
        val credentials = Credentials("https://cloud.example.org", "login-name-1", "secret-app-password")
        val login = PendingLogin("https://cloud.example.org", "https://cloud.example.org/flow", "secret-poll-token", Instant.EPOCH)
        val due = DueReminder(
            ref = OccurrenceRef(ObjectId(7), ""),
            uid = "uid-1",
            alarmKey = "alarm-1",
            triggerAt = Instant.parse("2026-01-01T09:45:00Z"),
            title = "Private dentist appointment",
            location = "Example street 1",
            time = EventTime.Timed(Instant.parse("2026-01-01T10:00:00Z"), Instant.parse("2026-01-01T11:00:00Z"), null),
        )
        val texts = listOf(credentials.toString(), login.toString(), due.toString())
        for (secret in listOf("secret-app-password", "login-name-1", "secret-poll-token", "cloud.example.org", "dentist", "Example street")) {
            assertTrue(texts.none { secret in it }, "toString leaks $secret")
        }
    }
}
