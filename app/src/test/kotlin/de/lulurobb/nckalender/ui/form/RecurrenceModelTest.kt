package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecurrenceModelTest {

    private val texts = RecurrenceTexts(XmlTextSource(), DateTexts(XmlTextSource()))

    // Wednesday 9 December 2026: the 2nd Wednesday of the month, not in its last week.
    private val wed = LocalDate.of(2026, 12, 9)

    // Wednesday 30 December 2026: the 5th Wednesday, in the last week of the month.
    private val lastWed = LocalDate.of(2026, 12, 30)

    private fun model(start: LocalDate = wed, info: RecurrenceInfo = RecurrenceInfo.None) = RecurrenceModel(start).apply { load(info, start) }

    private fun RecurrenceModel.summary(start: LocalDate = this.start): String = texts.summary(state.value, start)

    // ---- Kinds ----

    @Test
    fun `a new model has no recurrence and saves none`() {
        val model = model()
        assertNull(model.state.value.frequency)
        assertEquals(RecurrenceInfo.None, model.info())
        assertEquals(RecurrenceChoice.None, model.choice(newEvent = true))
        assertEquals(RecurrenceChoice.Unchanged, model.choice(newEvent = false))
        assertEquals("Keine Wiederholung", model.summary())
    }

    @Test
    fun `daily`() {
        val model = model()
        model.setFrequency(Frequency.DAILY)
        assertEquals("Täglich", model.summary())
        model.setInterval(3)
        assertEquals("Alle 3 Tage", model.summary())
        assertEquals(RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY, interval = 3)), model.choice(newEvent = true))
    }

    @Test
    fun `weekly starts with the weekday of the start and lists several days`() {
        val model = model()
        model.setFrequency(Frequency.WEEKLY)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), model.state.value.weekdays)
        assertEquals("Jede Woche am Mittwoch", model.summary())
        model.toggleWeekday(DayOfWeek.MONDAY)
        assertEquals("Jede Woche am Montag und Mittwoch", model.summary())
        model.toggleWeekday(DayOfWeek.FRIDAY)
        assertEquals("Jede Woche am Montag, Mittwoch und Freitag", model.summary())
        model.setInterval(2)
        assertEquals("Alle 2 Wochen am Montag, Mittwoch und Freitag", model.summary())
    }

    @Test
    fun `the last weekday of a weekly rule cannot be switched off`() {
        val model = model()
        model.setFrequency(Frequency.WEEKLY)
        model.toggleWeekday(DayOfWeek.WEDNESDAY)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), model.state.value.weekdays)
        model.toggleWeekday(DayOfWeek.THURSDAY)
        model.toggleWeekday(DayOfWeek.WEDNESDAY)
        assertEquals(setOf(DayOfWeek.THURSDAY), model.state.value.weekdays)
    }

    @Test
    fun `monthly by date`() {
        val model = model()
        model.setFrequency(Frequency.MONTHLY)
        assertEquals("Jeden Monat am 9.", model.summary())
        model.setInterval(2)
        assertEquals("Alle 2 Monate am 9.", model.summary())
        assertEquals(MonthlyOption.DATE, model.selectedMonthly())
    }

    @Test
    fun `monthly by the n-th weekday`() {
        val model = model()
        model.setFrequency(Frequency.MONTHLY)
        model.setMonthly(MonthlyOption.NTH)
        assertEquals(MonthlyMode.ByNthWeekday(2, DayOfWeek.WEDNESDAY), model.state.value.monthly)
        assertEquals("Jeden Monat am zweiten Mittwoch", model.summary())
        assertEquals(MonthlyOption.NTH, model.selectedMonthly())
    }

    @Test
    fun `monthly by the last weekday is offered in the last week only`() {
        assertEquals(listOf(MonthlyOption.DATE, MonthlyOption.NTH), model(wed).monthlyOptions())
        // The 30th is the 5th Wednesday: no "n-th" row, but "last".
        assertEquals(listOf(MonthlyOption.DATE, MonthlyOption.LAST), model(lastWed).monthlyOptions())
        // The 25th is the 4th Friday and the last one of a 31-day month: all three rows.
        assertEquals(listOf(MonthlyOption.DATE, MonthlyOption.NTH, MonthlyOption.LAST), model(LocalDate.of(2026, 12, 25)).monthlyOptions())
        val model = model(lastWed)
        model.setFrequency(Frequency.MONTHLY)
        model.setMonthly(MonthlyOption.LAST)
        assertEquals(MonthlyMode.ByNthWeekday(RecurrenceModel.LAST, DayOfWeek.WEDNESDAY), model.state.value.monthly)
        assertEquals("Jeden Monat am letzten Mittwoch", model.summary())
        assertEquals(MonthlyOption.LAST, model.selectedMonthly())
    }

    @Test
    fun `yearly names the day and the month`() {
        val model = model()
        model.setFrequency(Frequency.YEARLY)
        assertEquals("Jedes Jahr am 9. Dezember", model.summary())
        model.setInterval(2)
        assertEquals("Alle 2 Jahre am 9. Dezember", model.summary())
    }

    // ---- End ----

    @Test
    fun `the end can be never, a date or a count`() {
        val model = model()
        model.setFrequency(Frequency.WEEKLY)
        assertEquals(EndKind.NEVER, model.endKind())
        model.setEndKind(EndKind.COUNT)
        assertEquals(RecurrenceEnd.Count(10), model.state.value.end)
        assertEquals("Jede Woche am Mittwoch, 10-mal", model.summary())
        model.stepCount(-1)
        assertEquals(RecurrenceEnd.Count(9), model.state.value.end)
        model.setEndKind(EndKind.UNTIL)
        assertEquals(RecurrenceEnd.Until(wed.plusDays(60)), model.state.value.end)
        model.setUntil(LocalDate.of(2027, 3, 31))
        assertEquals("Jede Woche am Mittwoch, bis 31. März 2027", model.summary())
        model.setEndKind(EndKind.NEVER)
        assertEquals("Jede Woche am Mittwoch", model.summary())
    }

    @Test
    fun `a yearly rule ends two years after the start by default`() {
        val model = model()
        model.setFrequency(Frequency.YEARLY)
        model.setEndKind(EndKind.UNTIL)
        assertEquals(RecurrenceEnd.Until(wed.plusDays(730)), model.state.value.end)
    }

    @Test
    fun `the end date is never before the start and the numbers stay in range`() {
        val model = model()
        model.setFrequency(Frequency.DAILY)
        model.setEndKind(EndKind.UNTIL)
        model.setUntil(LocalDate.of(2020, 1, 1))
        assertEquals(RecurrenceEnd.Until(wed), model.state.value.end)
        model.setInterval(0)
        assertEquals(1, model.state.value.interval)
        model.setInterval(500)
        assertEquals(99, model.state.value.interval)
        model.setEndKind(EndKind.COUNT)
        model.setCount(0)
        assertEquals(RecurrenceEnd.Count(1), model.state.value.end)
        model.setCount(5000)
        assertEquals(RecurrenceEnd.Count(999), model.state.value.end)
        model.stepCount(1)
        assertEquals(RecurrenceEnd.Count(999), model.state.value.end)
    }

    @Test
    fun `choosing another kind starts a fresh rule and the same kind changes nothing`() {
        val model = model()
        model.setFrequency(Frequency.WEEKLY)
        model.setInterval(3)
        model.setFrequency(Frequency.WEEKLY)
        assertEquals(3, model.state.value.interval)
        model.setFrequency(Frequency.MONTHLY)
        assertEquals(1, model.state.value.interval)
        assertEquals(emptySet(), model.state.value.weekdays)
    }

    @Test
    fun `never clears the rule`() {
        val model = model()
        model.setFrequency(Frequency.DAILY)
        model.setFrequency(null)
        assertEquals(RecurrenceState(), model.state.value)
        assertEquals(RecurrenceChoice.None, model.choice(newEvent = true))
    }

    // ---- Existing rules ----

    @Test
    fun `a rule of the event is loaded and saved as unchanged until the user changes it`() {
        val spec = RecurrenceSpec(Frequency.MONTHLY, interval = 2, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.WEDNESDAY), end = RecurrenceEnd.Count(6))
        val model = model(info = RecurrenceInfo.Representable(spec))
        assertEquals(spec, model.state.value.toSpec())
        assertFalse(model.changed)
        assertEquals(RecurrenceChoice.Unchanged, model.choice(newEvent = false))
        assertEquals("Alle 2 Monate am zweiten Mittwoch, 6-mal", model.summary())
        model.setInterval(3)
        assertTrue(model.changed)
        assertEquals(RecurrenceChoice.Set(spec.copy(interval = 3)), model.choice(newEvent = false))
        model.setInterval(2)
        assertFalse(model.changed)
        assertEquals(RecurrenceChoice.Unchanged, model.choice(newEvent = false))
    }

    @Test
    fun `a weekly rule without weekdays means the weekday of the start`() {
        val model = model(info = RecurrenceInfo.Representable(RecurrenceSpec(Frequency.WEEKLY)))
        assertEquals(setOf(DayOfWeek.WEDNESDAY), model.state.value.weekdays)
        assertEquals("Jede Woche am Mittwoch", model.summary())
        assertEquals(RecurrenceChoice.Unchanged, model.choice(newEvent = false))
    }

    @Test
    fun `a custom rule reads custom, saves as unchanged and is replaced by a new choice`() {
        val model = model(info = RecurrenceInfo.Custom("FREQ=DAILY;BYHOUR=9,17"))
        assertTrue(model.state.value.isCustom)
        assertEquals("Benutzerdefiniert", model.summary())
        assertEquals(RecurrenceInfo.Custom("FREQ=DAILY;BYHOUR=9,17"), model.info())
        assertEquals(RecurrenceChoice.Unchanged, model.choice(newEvent = false))
        assertFalse(model.removesSeries())
        model.setFrequency(Frequency.DAILY)
        assertFalse(model.state.value.isCustom)
        assertIs<RecurrenceChoice.Set>(model.choice(newEvent = false))
    }

    @Test
    fun `never on a custom rule removes it`() {
        val model = model(info = RecurrenceInfo.Custom("FREQ=DAILY;BYHOUR=9,17"))
        model.setFrequency(null)
        assertFalse(model.state.value.isCustom)
        assertEquals(RecurrenceChoice.None, model.choice(newEvent = false))
        assertTrue(model.removesSeries())
    }

    // ---- Start date ----

    @Test
    fun `a moved start moves a weekly rule that followed it and keeps one the user set`() {
        val following = model()
        following.setFrequency(Frequency.WEEKLY)
        following.setStart(LocalDate.of(2026, 12, 11))
        assertEquals(setOf(DayOfWeek.FRIDAY), following.state.value.weekdays)

        val custom = model()
        custom.setFrequency(Frequency.WEEKLY)
        custom.toggleWeekday(DayOfWeek.MONDAY)
        custom.setStart(LocalDate.of(2026, 12, 11))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), custom.state.value.weekdays)
    }

    @Test
    fun `a moved start moves the n-th weekday of a monthly rule`() {
        val model = model()
        model.setFrequency(Frequency.MONTHLY)
        model.setMonthly(MonthlyOption.NTH)
        model.setStart(LocalDate.of(2026, 12, 17))
        assertEquals(MonthlyMode.ByNthWeekday(3, DayOfWeek.THURSDAY), model.state.value.monthly)
        // The 30th is the 5th Wednesday: the rule turns into "last".
        model.setStart(lastWed)
        assertEquals(MonthlyMode.ByNthWeekday(RecurrenceModel.LAST, DayOfWeek.WEDNESDAY), model.state.value.monthly)
    }

    @Test
    fun `an end date the start moves past moves with it`() {
        val model = model()
        model.setFrequency(Frequency.DAILY)
        model.setEndKind(EndKind.UNTIL)
        model.setUntil(LocalDate.of(2026, 12, 20))
        model.setStart(LocalDate.of(2026, 12, 25))
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2026, 12, 25)), model.state.value.end)
        model.setStart(LocalDate.of(2026, 12, 12))
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2026, 12, 25)), model.state.value.end)
    }

    @Test
    fun `a rule of the fifth weekday shows a selected row and keeps its meaning`() {
        val spec = RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(5, DayOfWeek.WEDNESDAY))
        val model = model(lastWed, RecurrenceInfo.Representable(spec))
        assertEquals(listOf(MonthlyOption.DATE, MonthlyOption.NTH, MonthlyOption.LAST), model.monthlyOptions())
        assertEquals(MonthlyOption.NTH, model.selectedMonthly())
        assertEquals("Jeden Monat am fünften Mittwoch", model.summary())
        // The start stays a 5th Wednesday: still the 5th, not the last.
        model.setStart(LocalDate.of(2027, 3, 31))
        assertEquals(MonthlyMode.ByNthWeekday(5, DayOfWeek.WEDNESDAY), model.state.value.monthly)
    }

    @Test
    fun `the ordinals of the n-th weekday`() {
        assertEquals("ersten", texts.ordinal(1))
        assertEquals("vierten", texts.ordinal(4))
        assertEquals("fünften", texts.ordinal(5))
        assertEquals("letzten", texts.ordinal(RecurrenceModel.LAST))
    }

    @Test
    fun `the n-th weekday of a date`() {
        assertEquals(1, RecurrenceModel.nthOfMonth(LocalDate.of(2026, 12, 7)))
        assertEquals(2, RecurrenceModel.nthOfMonth(LocalDate.of(2026, 12, 8)))
        assertEquals(5, RecurrenceModel.nthOfMonth(LocalDate.of(2026, 12, 29)))
        assertTrue(RecurrenceModel.isLastWeek(LocalDate.of(2026, 12, 25)))
        assertFalse(RecurrenceModel.isLastWeek(LocalDate.of(2026, 12, 24)))
    }
}
