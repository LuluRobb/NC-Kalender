package de.lulurobb.nckalender.platform.hooks

import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CorePlatformHooksTest {

    private val calls = mutableListOf<String>()
    private var available = true

    private val hooks = CorePlatformHooks(
        available = { available },
        sync = { calls += "sync:${it.name}" },
        deliver = { calls += "deliver" },
        refresh = { calls += "refresh" },
        zoneChanged = { calls += "zone" },
        dispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun `7-9 a sync worker runs the coordinator with its trigger`() = runTest {
        hooks.runSync(SyncTrigger.PERIODIC)
        hooks.runSync(SyncTrigger.LOCAL_CHANGE)

        assertEquals(listOf("sync:PERIODIC", "sync:LOCAL_CHANGE"), calls)
    }

    @Test
    fun `8-4 the alarm delivers what is due`() = runTest {
        hooks.onReminderAlarm()

        assertEquals(listOf("deliver"), calls)
    }

    @Test
    fun `8-5 boot, time change, app update and a hand-off refresh and schedule`() = runTest {
        for (reason in listOf(RescheduleReason.BOOT, RescheduleReason.TIME_SET, RescheduleReason.PACKAGE_REPLACED, RescheduleReason.ALARM_HANDOFF)) {
            hooks.onReschedule(reason)
        }

        assertEquals(List(4) { "refresh" }, calls)
    }

    @Test
    fun `ER-05 a zone change first lets the materializer follow, then re-plans`() = runTest {
        hooks.onReschedule(RescheduleReason.TIMEZONE_CHANGED)

        assertEquals(listOf("zone"), calls)
    }

    @Test
    fun `B1 nothing runs while a teardown is pending or the database is closed`() = runTest {
        available = false

        hooks.runSync(SyncTrigger.PERIODIC)
        hooks.onReminderAlarm()
        for (reason in RescheduleReason.entries) hooks.onReschedule(reason)

        assertEquals(emptyList(), calls)
    }
}
