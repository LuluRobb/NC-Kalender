package de.lulurobb.nckalender.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import de.lulurobb.nckalender.core.reminder.DueReminder
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.core.time.SystemTimeSource
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.platform.alarm.AndroidAlarmScheduler
import de.lulurobb.nckalender.platform.install.PackageInstallerApkInstaller
import de.lulurobb.nckalender.platform.notify.AndroidReminderNotifier
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.notify.NotificationIds
import de.lulurobb.nckalender.platform.work.SyncWork
import de.lulurobb.nckalender.platform.work.WorkManagerSyncScheduler
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant

/**
 * Alarm, notification channel, WorkManager scheduling and installer checks on a real device or emulator (AP-18):
 * 8.3, 8.4, 7.9, 10.3. The alarm test uses the app's own fixed alarm (the app under test has no real reminder planned
 * during tests); the notification test only touches notifications of the reminder channel.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    @Before
    fun grantNotificationPermission() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun cleanUp() {
        AndroidAlarmScheduler(context).scheduleNext(null)
        AndroidReminderNotifier(context, SystemTimeSource()).cancelAll()
        WorkManager.getInstance(context).cancelAllWorkByTag(SyncWork.TAG)
    }

    // ---- alarm (8.3) ----

    @Test
    fun theOneAlarmIsScheduledReplacedAndCancelled() {
        val scheduler = AndroidAlarmScheduler(context)
        assertFalse(scheduler.isScheduled())

        scheduler.scheduleNext(Instant.now().plusSeconds(3600))
        assertTrue(scheduler.isScheduled())

        scheduler.scheduleNext(Instant.now().plusSeconds(7200))
        assertTrue(scheduler.isScheduled())

        scheduler.scheduleNext(null)
        assertFalse(scheduler.isScheduled())
    }

    @Test
    fun exactAllowedFollowsTheAlarmManager() {
        val expected = context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

        assertEquals(expected, AndroidAlarmScheduler(context).exactAllowed())
    }

    // ---- notifications (8.4) ----

    private fun reminder(uid: String = "uid-1@example.org", title: String = "Besprechung") = DueReminder(
        ref = OccurrenceRef(ObjectId(5L), ""),
        uid = uid,
        alarmKey = "alarm-0",
        triggerAt = Instant.now(),
        title = title,
        location = "Raum 4",
        time = EventTime.Timed(Instant.now().plusSeconds(900), Instant.now().plusSeconds(4500), null),
    )

    @Test
    fun theChannelIsCreatedWithGermanNameAndHighImportance() {
        AndroidReminderNotifier(context, SystemTimeSource())

        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(NotificationContract.CHANNEL_REMINDERS)
        assertEquals("Erinnerungen", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
    }

    @Test
    fun aReminderIsShownOnceUnderItsStableIdAndCancelAllRemovesIt() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val notifier = AndroidReminderNotifier(context, SystemTimeSource())
        val due = reminder()
        val id = NotificationIds.of(due.uid, due.ref.recurrenceKey, due.alarmKey)

        notifier.show(due)
        notifier.show(due)

        val shown = manager.activeNotifications.filter { it.id == id }
        assertEquals(1, shown.size)
        assertEquals("Besprechung", shown[0].notification.extras.getCharSequence("android.title")?.toString())
        assertEquals(NotificationContract.CHANNEL_REMINDERS, shown[0].notification.channelId)
        assertTrue(shown[0].notification.actions == null)

        notifier.cancelAll()

        assertTrue(manager.activeNotifications.none { it.id == id })
    }

    // ---- WorkManager (7.9) ----

    private fun states(name: String): List<WorkInfo.State> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get().map { it.state }

    @Test
    fun theIntervalCreatesUpdatesAndRemovesThePeriodicWork() {
        val scheduler = WorkManagerSyncScheduler(context)

        scheduler.setInterval(SyncInterval.HOUR_1)
        assertEquals(listOf(WorkInfo.State.ENQUEUED), states(SyncWork.PERIODIC_NAME))

        scheduler.setInterval(SyncInterval.MIN_15)
        assertEquals(listOf(WorkInfo.State.ENQUEUED), states(SyncWork.PERIODIC_NAME))

        scheduler.setInterval(SyncInterval.MANUAL)
        assertTrue(states(SyncWork.PERIODIC_NAME).all { it == WorkInfo.State.CANCELLED })
    }

    @Test
    fun syncSoonQueuesOneUniqueWorkAndCancelAllRemovesEverything() {
        val scheduler = WorkManagerSyncScheduler(context)
        scheduler.setInterval(SyncInterval.HOUR_1)

        scheduler.requestSoon(SyncTrigger.LOCAL_CHANGE)
        scheduler.requestSoon(SyncTrigger.LOCAL_CHANGE)
        assertEquals(1, WorkManager.getInstance(context).getWorkInfosForUniqueWork(SyncWork.ONE_TIME_NAME).get().size)

        scheduler.cancelAll()
        assertTrue(states(SyncWork.PERIODIC_NAME).all { it == WorkInfo.State.CANCELLED })
        assertTrue(states(SyncWork.ONE_TIME_NAME).all { it.isFinished })
    }

    // ---- installer (10.3) ----

    @Test
    fun theInstallerRejectsAMissingFileAndAnApkOfAnotherPackageBeforeOpeningASession() = runBlocking {
        val missing = File(context.cacheDir, "nck_test_missing.apk")
        assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), PackageInstallerApkInstaller(context).install(missing))

        val other = File(context.cacheDir, "nck_test_other.apk").apply { writeText("not really an apk") }
        try {
            val foreign = PackageInstallerApkInstaller(context) { "org.example.other" }
            assertEquals(InstallResult.Failed(UpdateFailure.WRONG_PACKAGE), foreign.install(other))
            // A file that is no APK cannot be read at all.
            assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), PackageInstallerApkInstaller(context).install(other))
        } finally {
            other.delete()
        }
    }

    @Test
    fun theInstallPermissionAnswerFollowsThePackageManager() {
        assertEquals(context.packageManager.canRequestPackageInstalls(), PackageInstallerApkInstaller(context).canRequestInstalls())
    }
}
