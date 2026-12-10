package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.event.KeptTrigger
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventTextsTest {

    private val source = XmlTextSource()
    private val dates = DateTexts(source)
    private val reminders = ReminderTexts(source, dates) { EVENT_ZONE }
    private val today = date(2026, 12, 9)

    // ---- Dates ----

    @Test
    fun `pills show the weekday, the day and the month and the year only for another year`() {
        assertEquals("Mi., 9. Dez.", dates.pillDate(date(2026, 12, 9), today))
        assertEquals("Fr., 1. Jan. 2027", dates.pillDate(date(2027, 1, 1), today))
        assertEquals("Sa., 21. März", dates.pillDate(date(2026, 3, 21), today))
    }

    @Test
    fun `long and numeric dates`() {
        assertEquals("Mittwoch, 9. Dezember 2026", dates.longDate(date(2026, 12, 9)))
        assertEquals("9. Dez. 2026", dates.numericDate(date(2026, 12, 9)))
        assertEquals("09:05", dates.clock(LocalTime.of(9, 5)))
    }

    @Test
    fun `all weekday and month names are there in week order`() {
        assertEquals(listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"), DayOfWeek.entries.map { dates.weekdayCircle(it) })
        assertEquals("Sonntag", dates.weekdayLong(DayOfWeek.SUNDAY))
        assertTrue((1..12).all { dates.monthLong(it).isNotBlank() && dates.monthShort(it).isNotBlank() })
        assertEquals("Dezember", dates.monthLong(12))
    }

    // ---- Reminder texts ----

    @Test
    fun `reminders before the start`() {
        assertEquals("Zu Beginn", reminders.text(ReminderSpec.BeforeStart(0)))
        assertEquals("1 Minute vorher", reminders.text(ReminderSpec.BeforeStart(1)))
        assertEquals("15 Minuten vorher", reminders.text(ReminderSpec.BeforeStart(15)))
        assertEquals("1 Stunde vorher", reminders.text(ReminderSpec.BeforeStart(60)))
        assertEquals("2 Stunden vorher", reminders.text(ReminderSpec.BeforeStart(120)))
        assertEquals("90 Minuten vorher", reminders.text(ReminderSpec.BeforeStart(90)))
        assertEquals("1 Tag vorher", reminders.text(ReminderSpec.BeforeStart(1440)))
        assertEquals("2 Tage vorher", reminders.text(ReminderSpec.BeforeStart(2880)))
        assertEquals("1 Woche vorher", reminders.text(ReminderSpec.BeforeStart(10080)))
        assertEquals("2 Wochen vorher", reminders.text(ReminderSpec.BeforeStart(20160)))
    }

    @Test
    fun `all-day reminders`() {
        assertEquals("Am selben Tag um 9 Uhr", reminders.text(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0))))
        assertEquals("Am Vortag um 18 Uhr", reminders.text(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))))
        assertEquals("Am Vortag um 9:30 Uhr", reminders.text(ReminderSpec.AllDayAt(1, LocalTime.of(9, 30))))
        assertEquals("2 Tage vorher um 9 Uhr", reminders.text(ReminderSpec.AllDayAt(2, LocalTime.of(9, 0))))
        assertEquals("1 Woche vorher um 9 Uhr", reminders.text(ReminderSpec.AllDayAt(7, LocalTime.of(9, 0))))
    }

    @Test
    fun `an alarm the form cannot edit reads custom and a fixed time is dated`() {
        assertEquals("Benutzerdefinierte Erinnerung", reminders.text(ReminderSpec.Kept("a", true)))
        assertEquals("Am 10. Dez. 2026 um 08:15", reminders.text(ReminderSpec.Absolute(instantOf(2026, 12, 10, 8, 15))))
    }

    @Test
    fun `a custom alarm is described by its trigger`() {
        fun kept(seconds: Long, end: Boolean = false) = reminders.text(ReminderSpec.Kept("k", true, KeptTrigger.Relative(seconds, end)))
        assertEquals("3 Stunden 30 Minuten vorher", kept(-12_600))
        assertEquals("1 Tag 2 Stunden vorher", kept(-93_600))
        assertEquals("10 Minuten nach Beginn", kept(600))
        assertEquals("15 Minuten vor Ende", kept(-900, end = true))
        assertEquals("5 Minuten nach Ende", kept(300, end = true))
        assertEquals("30 Sekunden vorher", kept(-30))
        assertEquals("1 Minute 1 Sekunde vorher", kept(-61))
        assertEquals("Zum Ende", kept(0, end = true))
        assertEquals("Zu Beginn", kept(0))
        val absolute = ReminderSpec.Kept("k", true, KeptTrigger.Absolute(instantOf(2026, 12, 12, 8, 0)))
        assertEquals("Am 12. Dez. 2026 um 08:00", reminders.text(absolute))
    }

    // ---- Reminder options ----

    @Test
    fun `the presets of both kinds are of their kind`() {
        assertTrue(ReminderOptions.presets(allDay = false).all { it is ReminderSpec.BeforeStart })
        assertTrue(ReminderOptions.presets(allDay = true).all { it is ReminderSpec.AllDayAt })
        // The values of ES-05 and ES-06 are all on offer.
        val timed = ReminderOptions.presets(false)
        assertTrue(listOf(0, 5, 10, 15, 30, 60, 1440).all { ReminderSpec.BeforeStart(it) in timed })
        val allDay = ReminderOptions.presets(true)
        assertTrue(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)) in allDay)
        assertTrue(ReminderSpec.AllDayAt(1, LocalTime.of(9, 0)) in allDay)
        assertTrue(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)) in allDay)
    }

    @Test
    fun `available presets leave out what is already there`() {
        val present = listOf(ReminderSpec.BeforeStart(15), ReminderSpec.Kept("x", true))
        val offered = ReminderOptions.available(false, present)
        assertFalse(ReminderSpec.BeforeStart(15) in offered)
        assertEquals(ReminderOptions.presets(false).size - 1, offered.size)
    }

    @Test
    fun `every default of the settings maps to a reminder or to none`() {
        val none = AppSettings(defaultTimedReminder = DefaultTimedReminder.NONE, defaultAllDayReminder = DefaultAllDayReminder.NONE)
        assertEquals(emptyList(), ReminderOptions.defaults(none, false))
        assertEquals(emptyList(), ReminderOptions.defaults(none, true))
        val expectedTimed = mapOf(
            DefaultTimedReminder.AT_START to 0,
            DefaultTimedReminder.MINUTES_5 to 5,
            DefaultTimedReminder.MINUTES_10 to 10,
            DefaultTimedReminder.MINUTES_15 to 15,
            DefaultTimedReminder.MINUTES_30 to 30,
            DefaultTimedReminder.HOUR_1 to 60,
            DefaultTimedReminder.DAY_1 to 1440,
        )
        for ((setting, minutes) in expectedTimed) {
            assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(minutes)), ReminderOptions.defaults(AppSettings(defaultTimedReminder = setting), false))
        }
        val expectedAllDay = mapOf(
            DefaultAllDayReminder.SAME_DAY_9 to (0 to 9),
            DefaultAllDayReminder.DAY_BEFORE_9 to (1 to 9),
            DefaultAllDayReminder.DAY_BEFORE_18 to (1 to 18),
        )
        for ((setting, spec) in expectedAllDay) {
            assertEquals(
                listOf<ReminderSpec>(ReminderSpec.AllDayAt(spec.first, LocalTime.of(spec.second, 0))),
                ReminderOptions.defaults(AppSettings(defaultAllDayReminder = setting), true),
            )
        }
        assertEquals(DefaultTimedReminder.entries.size - 1, expectedTimed.size)
        assertEquals(DefaultAllDayReminder.entries.size - 1, expectedAllDay.size)
    }

    @Test
    fun `reminder kinds`() {
        assertTrue(ReminderOptions.fits(ReminderSpec.BeforeStart(5), allDay = false))
        assertFalse(ReminderOptions.fits(ReminderSpec.BeforeStart(5), allDay = true))
        assertTrue(ReminderOptions.fits(ReminderSpec.AllDayAt(1, LocalTime.NOON), allDay = true))
        assertFalse(ReminderOptions.fits(ReminderSpec.AllDayAt(1, LocalTime.NOON), allDay = false))
        assertTrue(ReminderOptions.fits(ReminderSpec.Kept("k", false), allDay = true))
        assertTrue(ReminderOptions.isShown(ReminderSpec.Kept("k", true)))
        assertFalse(ReminderOptions.isShown(ReminderSpec.Kept("k", false)))
    }

    // ---- Map ----

    @Test
    fun `the map link is a geo address with the location as the search`() {
        assertEquals("geo:0,0?q=Rathausplatz%201", MapLinks.geoUri("  Rathausplatz 1  "))
        assertEquals("geo:0,0?q=Beispielstra%C3%9Fe%201%2C%2012345%20Musterstadt", MapLinks.geoUri("Beispielstraße 1, 12345 Musterstadt"))
        assertEquals("geo:0,0?q=A%26B%3Dc%2Bd", MapLinks.geoUri("A&B=c+d"))
    }
}
