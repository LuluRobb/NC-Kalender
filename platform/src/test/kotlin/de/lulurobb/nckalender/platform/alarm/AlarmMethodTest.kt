package de.lulurobb.nckalender.platform.alarm

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AlarmMethodTest {

    @Test
    fun `ER-03 an exact alarm is used when the system allows it`() {
        assertEquals(AlarmMethod.EXACT_ALLOW_WHILE_IDLE, AlarmMethod.choose(exactAllowed = true))
    }

    @Test
    fun `8-3 the inexact while-idle alarm is the fallback when exact alarms are not allowed`() {
        assertEquals(AlarmMethod.INEXACT_ALLOW_WHILE_IDLE, AlarmMethod.choose(exactAllowed = false))
    }

    @Test
    fun `there is exactly one fixed request code and the alarm action is namespaced`() {
        assertEquals(0x4E43, AndroidAlarmScheduler.REQUEST_CODE)
        assertEquals("de.lulurobb.nckalender.platform.REMINDER_ALARM", ReminderAlarmReceiver.ACTION_ALARM)
    }

    @Test
    fun `the receiver gives up well below the ten seconds of a receiver`() {
        assertEquals(true, ReminderAlarmReceiver.BUDGET_MILLIS in 1_000..9_000)
    }
}
