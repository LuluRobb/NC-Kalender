package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** WH-01 to WH-04, WH-07, 6.5 step 8: RRULE to RecurrenceSpec and back. */
class RecurrenceCodecTest {

    private val berlin = Cal.berlin

    /** Tuesday 2026-12-08 (day 8, first Tuesday of the month), 14:00 in Berlin. */
    private val zonedStart = SeriesStart.of(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 8, 14, 0), "Europe/Berlin"), berlin, berlin)
    private val allDayStart = SeriesStart.of(IcsDateTime.Date(LocalDate.of(2026, 12, 8)), null, berlin)
    private val floatingStart = SeriesStart.of(IcsDateTime.Floating(LocalDateTime.of(2026, 12, 8, 14, 0)), null, berlin)
    private val utcStart = SeriesStart.of(IcsDateTime.Utc(LocalDateTime.of(2026, 12, 8, 13, 0).atZone(berlin).toInstant()), null, berlin)

    private fun parse(rule: String, start: SeriesStart = zonedStart) = RecurrenceCodec.parse(rule, start)

    private fun master(vararg lines: String) = IcsParser.parse(Cal.calendar(Cal.vevent("DTSTART:20261208T140000", *lines))).events.single()

    // ---- representable rules ----

    @Test
    fun `WH-01 daily weekly monthly yearly with and without interval`() {
        assertEquals(RecurrenceSpec(Frequency.DAILY), parse("FREQ=DAILY"))
        assertEquals(RecurrenceSpec(Frequency.DAILY, interval = 3), parse("FREQ=DAILY;INTERVAL=3"))
        assertEquals(RecurrenceSpec(Frequency.WEEKLY, interval = 2), parse("FREQ=WEEKLY;INTERVAL=2"))
        assertEquals(RecurrenceSpec(Frequency.MONTHLY), parse("FREQ=MONTHLY"))
        assertEquals(RecurrenceSpec(Frequency.YEARLY), parse("FREQ=YEARLY"))
        assertEquals(RecurrenceSpec(Frequency.YEARLY, interval = 2), parse("freq=yearly;interval=2"))
    }

    @Test
    fun `WH-02 weekly on given weekdays`() {
        assertEquals(
            RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)),
            parse("FREQ=WEEKLY;BYDAY=MO,TH"),
        )
        assertEquals(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY)), parse("FREQ=WEEKLY;BYDAY=TU"))
    }

    @Test
    fun `WH-03 monthly by date or by nth weekday`() {
        assertEquals(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByMonthDay), parse("FREQ=MONTHLY;BYMONTHDAY=8"))
        assertEquals(
            RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.TUESDAY)),
            parse("FREQ=MONTHLY;BYDAY=2TU"),
        )
        assertEquals(
            RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(-1, DayOfWeek.FRIDAY)),
            parse("FREQ=MONTHLY;BYDAY=-1FR"),
        )
        assertEquals(
            RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(1, DayOfWeek.MONDAY)),
            parse("FREQ=MONTHLY;BYDAY=+1MO"),
        )
    }

    @Test
    fun `WH-04 end by count by date or never`() {
        assertEquals(RecurrenceEnd.Count(10), parse("FREQ=DAILY;COUNT=10")!!.end)
        assertEquals(RecurrenceEnd.Never, parse("FREQ=DAILY")!!.end)
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 3, 31)), parse("FREQ=DAILY;UNTIL=20270331T225959Z")!!.end)
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 3, 31)), parse("FREQ=DAILY;UNTIL=20270331")!!.end)
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 3, 31)), parse("FREQ=DAILY;UNTIL=20270331T235959")!!.end)
    }

    @Test
    fun `an UNTIL before the time of the occurrences belongs to the previous day`() {
        // Occurrences at 14:00 Berlin = 13:00Z in winter. UNTIL 10:00Z on the 31st: the 31st at 13:00Z is excluded.
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 1, 30)), parse("FREQ=DAILY;UNTIL=20270131T100000Z")!!.end)
        // Exactly the time of the last occurrence: still that day (series split writes start minus one second).
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 1, 31)), parse("FREQ=DAILY;UNTIL=20270131T130000Z")!!.end)
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 1, 30)), parse("FREQ=DAILY;UNTIL=20270131T125959Z")!!.end)
        // An UNTIL date earlier than the start is not representable.
        assertNull(parse("FREQ=DAILY;UNTIL=20261207T235959Z"))
        assertNull(parse("FREQ=DAILY;UNTIL=20261208T100000Z"))
    }

    @Test
    fun `an UNTIL in UTC is read in the device zone`() {
        // 2027-01-01T00:30 Berlin is 2026-12-31T23:30Z: the day of the user is the 1st.
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2026, 12, 31)), parse("FREQ=DAILY;UNTIL=20261231T225959Z")!!.end)
        val start = SeriesStart.of(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 8, 0, 30), "Europe/Berlin"), berlin, berlin)
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 1, 1)), parse("FREQ=DAILY;UNTIL=20261231T233000Z", start)!!.end)
    }

    @Test
    fun `redundant parts that do not change the meaning are accepted`() {
        assertEquals(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY)), parse("FREQ=WEEKLY;BYDAY=TU;WKST=SU"))
        assertEquals(RecurrenceSpec(Frequency.WEEKLY, interval = 2), parse("FREQ=WEEKLY;INTERVAL=2;WKST=MO"))
        assertEquals(RecurrenceSpec(Frequency.DAILY), parse("FREQ=DAILY;WKST=SU"))
        assertEquals(RecurrenceSpec(Frequency.YEARLY), parse("FREQ=YEARLY;BYMONTH=12"))
        assertEquals(RecurrenceSpec(Frequency.YEARLY), parse("FREQ=YEARLY;BYMONTH=12;BYMONTHDAY=8"))
        assertEquals(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(5, DayOfWeek.MONDAY)), parse("FREQ=MONTHLY;BYDAY=5MO"))
    }

    // ---- custom rules (WH-07) ----

    @Test
    fun `WH-07 rules the form cannot show are not representable`() {
        val custom = listOf(
            "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1",   // BYSETPOS
            "FREQ=MONTHLY;BYMONTHDAY=15",                        // not the day of the start
            "FREQ=MONTHLY;BYMONTHDAY=8,22",                      // two days
            "FREQ=MONTHLY;BYMONTHDAY=-1",                        // last day
            "FREQ=MONTHLY;BYDAY=TU",                             // no ordinal
            "FREQ=MONTHLY;BYDAY=1MO,2TU",                        // two weekdays
            "FREQ=MONTHLY;BYDAY=6MO",                            // ordinal out of range
            "FREQ=MONTHLY;BYDAY=2TU;BYMONTHDAY=8",               // both
            "FREQ=WEEKLY;BYDAY=2MO",                             // ordinal in a weekly rule
            "FREQ=WEEKLY;BYMONTHDAY=8",
            "FREQ=WEEKLY;INTERVAL=2;WKST=SU",                    // WKST changes the result
            "FREQ=DAILY;BYDAY=MO,TU,WE,TH,FR",
            "FREQ=DAILY;BYHOUR=9",
            "FREQ=YEARLY;BYMONTH=3",                             // another month than the start
            "FREQ=YEARLY;BYMONTHDAY=8",                          // would repeat every month
            "FREQ=YEARLY;BYDAY=1MO",
            "FREQ=YEARLY;BYWEEKNO=20",
            "FREQ=HOURLY",
            "FREQ=DAILY;COUNT=3;UNTIL=20270101",
            "FREQ=DAILY;COUNT=0",
            "FREQ=DAILY;INTERVAL=0",
            "FREQ=DAILY;INTERVAL=x",
            "FREQ=DAILY;FREQ=WEEKLY",
            "RSCALE=HEBREW;FREQ=YEARLY",
            "INTERVAL=2",
            "FREQ",
            "FREQ=DAILY;X-FOO=1",
            "",
        )
        for (rule in custom) assertNull(parse(rule), rule)
    }

    @Test
    fun `read gives None, the form view or Custom with the raw rule`() {
        val start = zonedStart
        assertEquals(RecurrenceInfo.None, RecurrenceCodec.read(master(), start))
        assertEquals(RecurrenceInfo.None, RecurrenceCodec.read(master("EXDATE:20261215T140000"), start))
        assertEquals(RecurrenceInfo.None, RecurrenceCodec.read(master("RRULE:"), start))
        assertEquals(
            RecurrenceInfo.Representable(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY))),
            RecurrenceCodec.read(master("RRULE:FREQ=WEEKLY;BYDAY=TU", "EXDATE:20261215T140000"), start),
        )
        val bysetpos = "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1"
        assertEquals(RecurrenceInfo.Custom(bysetpos), RecurrenceCodec.read(master("RRULE:$bysetpos"), start))
    }

    @Test
    fun `an RDATE, several RRULE lines or an unreadable start make the recurrence custom`() {
        assertEquals(RecurrenceInfo.Custom("FREQ=DAILY"), RecurrenceCodec.read(master("RRULE:FREQ=DAILY", "RDATE:20270101T140000"), zonedStart))
        assertEquals(RecurrenceInfo.Custom(""), RecurrenceCodec.read(master("RDATE:20270101T140000"), zonedStart))
        assertEquals(
            RecurrenceInfo.Custom("FREQ=WEEKLY;BYDAY=MO"),
            RecurrenceCodec.read(master("RRULE:FREQ=WEEKLY;BYDAY=MO", "RRULE:FREQ=WEEKLY;BYDAY=WE"), zonedStart),
        )
        assertEquals(RecurrenceInfo.Custom("FREQ=DAILY"), RecurrenceCodec.read(master("RRULE:FREQ=DAILY"), null))
        assertEquals(true, RecurrenceCodec.isRecurring(master("RDATE:20270101T140000")))
        assertEquals(false, RecurrenceCodec.isRecurring(master("EXDATE:20270101T140000")))
    }

    @Test
    fun `weekday and day-of-month rules are custom if the user sees another day than the rule`() {
        // 2026-12-08T23:30Z is 00:30 on Wednesday the 9th in Berlin: BYDAY=TU would show the wrong day.
        val start = SeriesStart.of(IcsDateTime.Utc(LocalDateTime.of(2026, 12, 8, 23, 30).atZone(ZoneId.of("UTC")).toInstant()), null, berlin)
        assertNull(RecurrenceCodec.parse("FREQ=WEEKLY;BYDAY=TU", start))
        assertNull(RecurrenceCodec.parse("FREQ=MONTHLY;BYMONTHDAY=8", start))
        assertEquals(RecurrenceSpec(Frequency.DAILY), RecurrenceCodec.parse("FREQ=DAILY", start))
        assertEquals(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY)), RecurrenceCodec.parse("FREQ=WEEKLY;BYDAY=TU", utcStart))
    }

    // ---- writing ----

    @Test
    fun `format writes the parts in a fixed order`() {
        fun f(spec: RecurrenceSpec, start: SeriesStart = zonedStart) = RecurrenceCodec.format(spec, start)
        assertEquals("FREQ=DAILY", f(RecurrenceSpec(Frequency.DAILY)))
        assertEquals("FREQ=DAILY;INTERVAL=3;COUNT=5", f(RecurrenceSpec(Frequency.DAILY, 3, end = RecurrenceEnd.Count(5))))
        assertEquals(
            "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TH",
            f(RecurrenceSpec(Frequency.WEEKLY, 2, weekdays = setOf(DayOfWeek.THURSDAY, DayOfWeek.MONDAY))),
        )
        assertEquals("FREQ=WEEKLY", f(RecurrenceSpec(Frequency.WEEKLY)))
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=8", f(RecurrenceSpec(Frequency.MONTHLY)))
        assertEquals(
            "FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20271231T225959Z",
            f(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(-1, DayOfWeek.FRIDAY), end = RecurrenceEnd.Until(LocalDate.of(2027, 12, 31)))),
        )
        assertEquals("FREQ=YEARLY", f(RecurrenceSpec(Frequency.YEARLY, weekdays = setOf(DayOfWeek.MONDAY))))
    }

    @Test
    fun `UNTIL is written in the form of the start`() {
        val end = RecurrenceEnd.Until(LocalDate.of(2027, 6, 30))
        val spec = RecurrenceSpec(Frequency.DAILY, end = end)
        assertEquals("FREQ=DAILY;UNTIL=20270630T215959Z", RecurrenceCodec.format(spec, zonedStart))     // CEST
        assertEquals("FREQ=DAILY;UNTIL=20270630T215959Z", RecurrenceCodec.format(spec, utcStart))
        assertEquals("FREQ=DAILY;UNTIL=20270630T235959", RecurrenceCodec.format(spec, floatingStart))
        assertEquals("FREQ=DAILY;UNTIL=20270630", RecurrenceCodec.format(spec, allDayStart))
    }

    @Test
    fun `reading what was written gives the spec back for every form of the start`() {
        val specs = ArrayList<RecurrenceSpec>()
        for (frequency in Frequency.entries) {
            for (interval in listOf(1, 2, 7)) {
                for (end in listOf(RecurrenceEnd.Never, RecurrenceEnd.Count(4), RecurrenceEnd.Until(LocalDate.of(2027, 9, 14)))) {
                    specs.add(RecurrenceSpec(frequency, interval, end = end))
                    if (frequency == Frequency.WEEKLY) {
                        specs.add(RecurrenceSpec(frequency, interval, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY), end = end))
                    }
                    if (frequency == Frequency.MONTHLY) {
                        specs.add(RecurrenceSpec(frequency, interval, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.TUESDAY), end = end))
                        specs.add(RecurrenceSpec(frequency, interval, monthlyMode = MonthlyMode.ByNthWeekday(-1, DayOfWeek.SATURDAY), end = end))
                    }
                }
            }
        }
        for (start in listOf(zonedStart, allDayStart, floatingStart, utcStart)) {
            for (spec in specs) {
                val text = RecurrenceCodec.format(spec, start)
                assertEquals(spec, RecurrenceCodec.parse(text, start), "$text for ${start.value}")
            }
        }
    }

    @Test
    fun `format rejects values the form never produces`() {
        assertFailsWith<IllegalArgumentException> { RecurrenceCodec.format(RecurrenceSpec(Frequency.DAILY, interval = 0), zonedStart) }
        assertFailsWith<IllegalArgumentException> { RecurrenceCodec.format(RecurrenceSpec(Frequency.DAILY, end = RecurrenceEnd.Count(0)), zonedStart) }
        assertFailsWith<IllegalArgumentException> {
            RecurrenceCodec.format(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(6, DayOfWeek.MONDAY)), zonedStart)
        }
    }

    @Test
    fun `a written rule expands as the form says`() {
        // Every second week on Monday and Thursday, three times, from Tuesday 2026-12-08 14:00 Berlin.
        val spec = RecurrenceSpec(Frequency.WEEKLY, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), end = RecurrenceEnd.Count(4))
        val rule = RecurrenceCodec.format(spec, zonedStart)
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261208T140000", "DTEND;TZID=Europe/Berlin:20261208T150000", "RRULE:$rule")
        assertEquals(listOf("20261208T140000", "20261210T140000", "20261221T140000", "20261224T140000"), result.occurrences.map { it.recurrenceKey })
    }
}
