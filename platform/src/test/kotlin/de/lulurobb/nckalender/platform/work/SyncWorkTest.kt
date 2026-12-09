package de.lulurobb.nckalender.platform.work

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import android.content.Intent
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.platform.hooks.RescheduleReason
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncWorkTest {

    @Test
    fun `SY-06 the intervals map to a 15 minute or hourly period or to no work`() {
        assertEquals(SyncWork.PeriodicPlan.Every(15), SyncWork.periodicPlan(SyncInterval.MIN_15))
        assertEquals(SyncWork.PeriodicPlan.Every(60), SyncWork.periodicPlan(SyncInterval.HOUR_1))
        assertEquals(SyncWork.PeriodicPlan.Cancel, SyncWork.periodicPlan(SyncInterval.MANUAL))
    }

    @Test
    fun `15 minutes is the smallest period Android allows`() {
        assertEquals(15L, SyncWork.MIN_PERIOD_MINUTES)
        for (interval in SyncInterval.entries) {
            val plan = SyncWork.periodicPlan(interval)
            if (plan is SyncWork.PeriodicPlan.Every) assertEquals(true, plan.minutes >= 15)
        }
    }

    @Test
    fun `7-9 the unique work names are the documented ones`() {
        assertEquals("sync-periodic", SyncWork.PERIODIC_NAME)
        assertEquals("sync-now", SyncWork.ONE_TIME_NAME)
        assertEquals("reschedule", SyncWork.RESCHEDULE_NAME)
    }

    @Test
    fun `7-9 the policies update the periodic work, keep a queued sync and append reschedules`() {
        assertEquals(ExistingPeriodicWorkPolicy.UPDATE, SyncWork.PERIODIC_POLICY)
        assertEquals(ExistingWorkPolicy.KEEP, SyncWork.ONE_TIME_POLICY)
        assertEquals(ExistingWorkPolicy.APPEND_OR_REPLACE, SyncWork.RESCHEDULE_POLICY)
    }

    @Test
    fun `the trigger of the input data is read and unknown or missing values mean periodic`() {
        for (trigger in SyncTrigger.entries) assertEquals(trigger, SyncWork.triggerOf(trigger.name))
        assertEquals(SyncTrigger.PERIODIC, SyncWork.triggerOf(null))
        assertEquals(SyncTrigger.PERIODIC, SyncWork.triggerOf("NOPE"))
    }

    @Test
    fun `the reason of the input data is read and unknown or missing values mean a full re-plan`() {
        for (reason in RescheduleReason.entries) assertEquals(reason, SyncWork.reasonOf(reason.name))
        assertEquals(RescheduleReason.BOOT, SyncWork.reasonOf(null))
        assertEquals(RescheduleReason.BOOT, SyncWork.reasonOf("NOPE"))
    }

    @Test
    fun `ER-05 the four system actions route to their reason and others are ignored`() {
        assertEquals(RescheduleReason.BOOT, SystemEventRouting.reasonFor(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(RescheduleReason.TIME_SET, SystemEventRouting.reasonFor("android.intent.action.TIME_SET"))
        assertEquals(RescheduleReason.TIMEZONE_CHANGED, SystemEventRouting.reasonFor("android.intent.action.TIMEZONE_CHANGED"))
        assertEquals(RescheduleReason.PACKAGE_REPLACED, SystemEventRouting.reasonFor("android.intent.action.MY_PACKAGE_REPLACED"))
        assertNull(SystemEventRouting.reasonFor("android.intent.action.DATE_CHANGED"))
        assertNull(SystemEventRouting.reasonFor("de.lulurobb.nckalender.platform.REMINDER_ALARM"))
        assertNull(SystemEventRouting.reasonFor(null))
    }
}
