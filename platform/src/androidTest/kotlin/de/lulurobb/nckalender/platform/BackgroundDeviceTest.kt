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
import de.lulurobb.nckalender.platform.install.ApkFacts
import de.lulurobb.nckalender.platform.install.ApkInspector
import de.lulurobb.nckalender.platform.install.PackageInstallerApkInstaller
import de.lulurobb.nckalender.platform.install.PackageManagerApkInspector
import de.lulurobb.nckalender.platform.install.UpdateCache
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
        assertTrue(channel.shouldVibrate())
    }

    @Test
    fun aReminderIsShownOnceUnderItsStableIdAndCancelAllRemovesIt() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val notifier = AndroidReminderNotifier(context, SystemTimeSource())
        val due = reminder()
        val id = NotificationIds.of(due.uid, due.ref.recurrenceKey, due.alarmKey)
        val tag = NotificationIds.tag(due.uid, due.ref.recurrenceKey, due.alarmKey)

        notifier.show(due)
        notifier.show(due)

        val shown = manager.awaitActive { a -> a.any { it.id == id && it.tag == tag } }.filter { it.id == id && it.tag == tag }
        assertEquals(1, shown.size)
        assertEquals("Besprechung", shown[0].notification.extras.getCharSequence("android.title")?.toString())
        assertEquals(NotificationContract.CHANNEL_REMINDERS, shown[0].notification.channelId)
        assertTrue(shown[0].notification.actions == null)

        notifier.cancelAll()

        assertTrue(manager.awaitActive { a -> a.none { it.id == id && it.tag == tag } }.none { it.id == id && it.tag == tag })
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

    private class FakeInspector(val archive: ApkFacts?, val installed: ApkFacts?) : ApkInspector {
        override fun archive(file: File): ApkFacts? = archive
        override fun installed(): ApkFacts? = installed
    }

    @Test
    fun theInstallerRefusesAnApkBeforeOpeningASession() = runBlocking {
        val apk = File(context.cacheDir, "nck_test_update.apk").apply { writeText("not really an apk") }
        val me = context.packageName
        val installed = ApkFacts(me, 10, setOf("aa11"))
        fun install(archive: ApkFacts?) = runBlocking { PackageInstallerApkInstaller(context, FakeInspector(archive, installed)).install(apk) }
        try {
            assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), PackageInstallerApkInstaller(context).install(File(context.cacheDir, "nck_test_missing.apk")))
            assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), install(null))
            assertEquals(InstallResult.Failed(UpdateFailure.WRONG_PACKAGE), install(ApkFacts("org.example.other", 11, setOf("aa11"))))
            assertEquals(InstallResult.Failed(UpdateFailure.NOT_NEWER), install(ApkFacts(me, 10, setOf("aa11"))))
            assertEquals(InstallResult.Failed(UpdateFailure.SIGNATURE_MISMATCH), install(ApkFacts(me, 11, setOf("bb22"))))
            // The real inspector cannot read a text file as an APK.
            assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), PackageInstallerApkInstaller(context).install(apk))
        } finally {
            apk.delete()
        }
    }

    @Test
    fun theInspectorReadsTheInstalledAppWithItsCertificate() {
        val facts = PackageManagerApkInspector(context).installed()!!

        assertEquals(context.packageName, facts.packageName)
        // The library test APK has no version code of its own (0); the inspector must report what the system reports.
        assertEquals(context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode, facts.versionCode)
        assertTrue(facts.signerDigests.isNotEmpty() && facts.signerDigests.all { it.length == 64 })
    }

    @Test
    fun theUpdateCacheCleanupRemovesLeftoverFiles() {
        val updates = UpdateCache.directory(context).apply { mkdirs() }
        File(updates, "nck_test_leftover.apk").writeText("x")

        assertTrue(UpdateCache.cleanUp(context))

        assertFalse(updates.exists())
    }

    @Test
    fun theInstallPermissionAnswerFollowsThePackageManager() {
        assertEquals(context.packageManager.canRequestPackageInstalls(), PackageInstallerApkInstaller(context).canRequestInstalls())
    }
}
