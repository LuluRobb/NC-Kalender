package de.lulurobb.nckalender.model.event

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class EventModelTest {

    private val day = LocalDate.of(2026, 12, 24)

    private fun fields(reminders: List<ReminderSpec>, recurrence: RecurrenceChoice = RecurrenceChoice.Unchanged) = EventFields(
        title = "Termin",
        time = EventTime.AllDay(day, day),
        calendarId = CalendarId(1),
        description = null,
        location = null,
        reminders = reminders,
        recurrence = recurrence,
    )

    private fun detail(reminders: List<ReminderSpec>) = EventDetail(
        ref = OccurrenceRef(ObjectId(7), ""),
        calendarId = CalendarId(1),
        title = "Termin",
        time = EventTime.AllDay(day, day),
        description = null,
        location = null,
        reminders = reminders,
        recurrence = RecurrenceInfo.None,
        canEdit = true,
        canDelete = true,
        isInvitation = false,
        hasConflict = false,
        uploadRejected = false,
    )

    @Test
    fun `reminder order is part of the identity of event fields`() {
        val five = ReminderSpec.BeforeStart(5)
        val atStart = ReminderSpec.BeforeStart(0)
        assertEquals(fields(listOf(five, atStart)), fields(listOf(five, atStart)))
        assertNotEquals(fields(listOf(five, atStart)), fields(listOf(atStart, five)))
    }

    @Test
    fun `kept reminders differ by key and by visibility`() {
        assertNotEquals(ReminderSpec.Kept("a", visible = true), ReminderSpec.Kept("a", visible = false))
        assertNotEquals(ReminderSpec.Kept("a", visible = true), ReminderSpec.Kept("b", visible = true))
        assertEquals(ReminderSpec.Kept("a", visible = true), ReminderSpec.Kept("a", visible = true))
    }

    @Test
    fun `all-day reminder compares days and local time`() {
        assertEquals(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)))
        assertNotEquals(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), ReminderSpec.AllDayAt(0, LocalTime.of(18, 0)))
    }

    @Test
    fun `weekdays of a recurrence compare as a set`() {
        val a = RecurrenceSpec(Frequency.WEEKLY, weekdays = linkedSetOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        val b = RecurrenceSpec(Frequency.WEEKLY, weekdays = linkedSetOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun `recurrence defaults repeat every unit forever on the day of the month`() {
        val spec = RecurrenceSpec(Frequency.MONTHLY)
        assertEquals(1, spec.interval)
        assertEquals(emptySet(), spec.weekdays)
        assertEquals(MonthlyMode.ByMonthDay, spec.monthlyMode)
        assertEquals(RecurrenceEnd.Never, spec.end)
    }

    @Test
    fun `nth weekday modes differ by position and day`() {
        assertNotEquals(MonthlyMode.ByNthWeekday(2, DayOfWeek.TUESDAY), MonthlyMode.ByNthWeekday(-1, DayOfWeek.TUESDAY))
        assertNotEquals(MonthlyMode.ByNthWeekday(2, DayOfWeek.TUESDAY), MonthlyMode.ByNthWeekday(2, DayOfWeek.MONDAY))
    }

    @Test
    fun `recurrence choice separates untouched, removed and set`() {
        val spec = RecurrenceSpec(Frequency.DAILY, interval = 2, end = RecurrenceEnd.Count(10))
        assertNotEquals<RecurrenceChoice>(RecurrenceChoice.Unchanged, RecurrenceChoice.None)
        assertEquals<RecurrenceChoice>(RecurrenceChoice.Set(spec), RecurrenceChoice.Set(spec.copy()))
        assertNotEquals<RecurrenceChoice>(RecurrenceChoice.Set(spec), RecurrenceChoice.Set(spec.copy(interval = 3)))
    }

    @Test
    fun `a custom recurrence keeps its raw rule`() {
        val info = RecurrenceInfo.Custom("FREQ=YEARLY;BYMONTH=2;BYDAY=-1SU")
        assertEquals("FREQ=YEARLY;BYMONTH=2;BYDAY=-1SU", info.rule)
    }

    @Test
    fun `event detail compares its reminder list`() {
        assertEquals(detail(listOf(ReminderSpec.BeforeStart(15))), detail(listOf(ReminderSpec.BeforeStart(15))))
        assertNotEquals(detail(listOf(ReminderSpec.BeforeStart(15))), detail(emptyList()))
    }

    @Test
    fun `a conflict may lack either side`() {
        val view = ConflictView(ObjectId(7), mine = null, server = detail(emptyList()))
        assertEquals(null, view.mine)
        assertEquals(ConflictView(ObjectId(7), null, detail(emptyList())), view)
    }

    @Test
    fun `change results carry the undo token or the reason`() {
        assertEquals(ChangeResult.Saved(UndoToken(3)), ChangeResult.Saved(UndoToken(3)))
        assertNotEquals<ChangeResult>(ChangeResult.Saved(null), ChangeResult.Saved(UndoToken(3)))
        assertNotEquals<ChangeResult>(
            ChangeResult.Rejected(ChangeRejection.READ_ONLY),
            ChangeResult.Rejected(ChangeRejection.NOT_FOUND),
        )
    }

    @Test
    fun `series scopes and rejections are the planned values`() {
        assertEquals(listOf("THIS", "THIS_AND_FOLLOWING", "ALL"), SeriesScope.entries.map { it.name })
        assertEquals(listOf("READ_ONLY", "NOT_FOUND", "END_BEFORE_START", "SCOPE_NOT_ALLOWED", "ATTENDEES_NOT_ALLOWED"), ChangeRejection.entries.map { it.name })
        assertEquals(listOf("KEEP_MINE", "TAKE_SERVER"), ConflictChoice.entries.map { it.name })
    }
}
