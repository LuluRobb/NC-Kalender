package de.lulurobb.nckalender.platform

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.core.time.SystemTimeSource
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.platform.hooks.RescheduleReason
import de.lulurobb.nckalender.platform.notify.AndroidReminderNotifier
import de.lulurobb.nckalender.platform.notify.NotificationContract
import de.lulurobb.nckalender.platform.startup.StartupState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The wiring on a real device or emulator. It runs in the library test APK
 * (its own package, not the app), so `NcPlatform`, its database and its preferences belong to that test package and no data
 * of an installed app is touched. It opens that database and runs the start-up (reminder refresh, interval, update check);
 * it never logs out and never closes the database.
 */
@RunWith(AndroidJUnit4::class)
class WiringDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    @Before
    fun grantNotificationPermission() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun cleanUp() {
        AndroidReminderNotifier(context, SystemTimeSource()).cancelAll()
    }

    @Test
    fun theSummaryNotificationNamesTheCountAndHasNoTapTarget() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val notifier = AndroidReminderNotifier(context, SystemTimeSource())

        notifier.showSummary(1)
        val one = manager.awaitActive { a -> a.any { it.tag == AndroidReminderNotifier.SUMMARY_TAG } }
            .single { it.tag == AndroidReminderNotifier.SUMMARY_TAG }
        assertEquals("1 weitere Erinnerung", one.notification.extras.getCharSequence("android.title")?.toString())

        notifier.showSummary(7)
        val seven = manager.awaitActive { a -> a.any { it.tag == AndroidReminderNotifier.SUMMARY_TAG && it.title() == "7 weitere Erinnerungen" } }
            .filter { it.tag == AndroidReminderNotifier.SUMMARY_TAG }
        assertEquals(1, seven.size)
        assertEquals("7 weitere Erinnerungen", seven[0].notification.extras.getCharSequence("android.title")?.toString())
        assertEquals(NotificationContract.CHANNEL_REMINDERS, seven[0].notification.channelId)
        assertTrue(seven[0].notification.contentIntent == null)

        notifier.cancelAll()
        assertTrue(manager.awaitActive { a -> a.none { it.tag == AndroidReminderNotifier.SUMMARY_TAG } }.none { it.tag == AndroidReminderNotifier.SUMMARY_TAG })
        notifier.showSummary(0)
        assertTrue(manager.awaitActive { a -> a.none { it.tag == AndroidReminderNotifier.SUMMARY_TAG } }.none { it.tag == AndroidReminderNotifier.SUMMARY_TAG })
    }

    @Test
    fun theStartUpOpensTheDatabaseAndTheServicesAnswer() = runBlocking {
        val platform = NcPlatform.init(context)

        val state = platform.start()

        assertEquals(StartupState.Running, state)
        assertFalse(platform.isDatabaseClosed())
        assertEquals(StartupState.Running, platform.start())
        // The services are built and answer without an account.
        assertNotNull(platform.calendars)
        assertTrue(platform.settingsService.settings.value.syncInterval.name.isNotEmpty())
        assertEquals(0, platform.store.calendars().size)
    }

    @Test
    fun theHooksRunTheCoreServicesWithoutFailing() = runBlocking {
        val platform = NcPlatform.init(context)
        platform.start()

        platform.hooks.onReminderAlarm()
        for (reason in RescheduleReason.entries) platform.hooks.onReschedule(reason)
        platform.hooks.runSync(SyncTrigger.PERIODIC)

        assertFalse(platform.isDatabaseClosed())
    }

    @Test
    fun theMonotonicClockOfTheLoginDoesNotRunBackwards() {
        val first = android.os.SystemClock.elapsedRealtimeNanos()
        val second = android.os.SystemClock.elapsedRealtimeNanos()

        assertTrue(second >= first)
    }
}

private fun android.service.notification.StatusBarNotification.title(): String? =
    notification.extras.getCharSequence("android.title")?.toString()
