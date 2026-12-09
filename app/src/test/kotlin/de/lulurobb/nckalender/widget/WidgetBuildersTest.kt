package de.lulurobb.nckalender.widget

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.WeekStart
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The content of the month and week widget (WI-01, WI-02) from synthetic occurrences. */
class WidgetBuildersTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val locale = Locale.GERMANY
    private val texts = WidgetTexts(allDay = "Ganztägig", untilFormat = "bis %1\$s")

    // Wednesday 9 December 2026.
    private val today = LocalDate.of(2026, 12, 9)
    private val now = ZonedDateTime.of(today, LocalTime.of(10, 0), zone).toInstant()

    private var nextId = 1L

    private fun timed(day: LocalDate, from: String, to: String, color: Int, title: String = "Termin"): Occurrence = Occurrence(
        ref = OccurrenceRef(ObjectId(nextId++), ""),
        calendarId = CalendarId(1),
        title = title,
        location = null,
        time = EventTime.Timed(
            ZonedDateTime.of(day, LocalTime.parse(from), zone).toInstant(),
            ZonedDateTime.of(day, LocalTime.parse(to), zone).toInstant(),
            zone.id,
        ),
        color = color,
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    private fun allDay(from: LocalDate, to: LocalDate, color: Int, title: String = "Ganztag"): Occurrence = Occurrence(
        ref = OccurrenceRef(ObjectId(nextId++), ""),
        calendarId = CalendarId(1),
        title = title,
        location = null,
        time = EventTime.AllDay(from, to),
        color = color,
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    private fun month(occurrences: List<Occurrence> = emptyList(), weekStart: WeekStart = WeekStart.MONDAY) =
        MonthWidgetBuilder.build(today, weekStart, occurrences, zone, locale)

    private fun MonthWidgetModel.cell(day: LocalDate): MonthCell = weeks.flatten().first { it.date == day }

    @Test
    fun `the month grid has six weeks of seven days from the week start and marks today`() {
        val model = month()
        assertEquals("Dezember 2026", model.title)
        assertEquals(6, model.weeks.size)
        assertTrue(model.weeks.all { it.size == 7 })
        // 1 December 2026 is a Tuesday: the grid starts on Monday 30 November.
        assertEquals(LocalDate.of(2026, 11, 30), model.weeks.first().first().date)
        assertEquals(listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"), model.weekdays)
        assertEquals(listOf(today), model.weeks.flatten().filter { it.isToday }.map { it.date })
        assertFalse(model.cell(LocalDate.of(2026, 11, 30)).inMonth)
        assertTrue(model.cell(LocalDate.of(2026, 12, 31)).inMonth)
        assertFalse(model.cell(LocalDate.of(2027, 1, 1)).inMonth)
        assertEquals(LocalDate.of(2027, 1, 10), model.weeks.last().last().date)
    }

    @Test
    fun `the week start setting moves the grid`() {
        val sunday = month(weekStart = WeekStart.SUNDAY)
        assertEquals(LocalDate.of(2026, 11, 29), sunday.weeks.first().first().date)
        assertEquals("So", sunday.weekdays.first())
    }

    @Test
    fun `a day with up to two events shows one dot each and no more`() {
        val model = month(listOf(timed(today, "09:00", "10:00", 0xFF112233.toInt()), timed(today, "11:00", "12:00", 0xFF445566.toInt())))
        val cell = model.cell(today)
        assertEquals(listOf(0xFF112233.toInt(), 0xFF445566.toInt()), cell.dotColors)
        assertEquals(0, cell.more)
        assertEquals(emptyList(), model.cell(today.plusDays(1)).dotColors)
    }

    @Test
    fun `more than two events show two dots and the rest as a count`() {
        val events = (1..5).map { timed(today, "0$it:00", "0$it:30", 0xFF000000.toInt() + it) }
        val cell = month(events).cell(today)
        assertEquals(2, cell.dotColors.size)
        assertEquals(3, cell.more)
        // Ordered by start.
        assertEquals(listOf(0xFF000000.toInt() + 1, 0xFF000000.toInt() + 2), cell.dotColors)
    }

    @Test
    fun `all-day and multi-day events come before events with times and count on every day they span`() {
        val bar = allDay(today.minusDays(1), today.plusDays(1), 0xFFAA0000.toInt())
        val early = timed(today, "06:00", "07:00", 0xFF00AA00.toInt())
        val model = month(listOf(early, bar))
        assertEquals(listOf(0xFFAA0000.toInt(), 0xFF00AA00.toInt()), model.cell(today).dotColors)
        assertEquals(listOf(0xFFAA0000.toInt()), model.cell(today.minusDays(1)).dotColors)
        assertEquals(listOf(0xFFAA0000.toInt()), model.cell(today.plusDays(1)).dotColors)
        assertEquals(emptyList(), model.cell(today.plusDays(2)).dotColors)
    }

    @Test
    fun `an event ending at midnight does not count for the next day`() {
        val night = Occurrence(
            ref = OccurrenceRef(ObjectId(99), ""), calendarId = CalendarId(1), title = "Spät", location = null,
            time = EventTime.Timed(
                ZonedDateTime.of(today, LocalTime.of(22, 0), zone).toInstant(),
                ZonedDateTime.of(today.plusDays(1), LocalTime.MIDNIGHT, zone).toInstant(),
                zone.id,
            ),
            color = 0xFF123456.toInt(), isRecurring = false, readOnly = false, hasConflict = false,
        )
        val model = month(listOf(night))
        assertEquals(1, model.cell(today).dotColors.size)
        assertEquals(0, model.cell(today.plusDays(1)).dotColors.size)
    }

    @Test
    fun `no events give a grid without dots`() {
        assertTrue(month().weeks.flatten().all { it.dotColors.isEmpty() && it.more == 0 })
    }

    // ---- week ----

    private fun week(occurrences: List<Occurrence>, weekStart: WeekStart = WeekStart.MONDAY) =
        WeekWidgetBuilder.build(today, now, weekStart, occurrences, zone, locale, texts)

    @Test
    fun `the week has seven days from the week start with today marked`() {
        val model = week(emptyList())
        assertEquals(7, model.days.size)
        assertEquals(LocalDate.of(2026, 12, 7), model.days.first().date)
        assertEquals(LocalDate.of(2026, 12, 13), model.days.last().date)
        assertEquals(listOf(today), model.days.filter { it.isToday }.map { it.date })
        assertTrue(model.days.all { it.entries.isEmpty() })
        assertEquals(LocalDate.of(2026, 12, 6), week(emptyList(), WeekStart.SUNDAY).days.first().date)
    }

    @Test
    fun `the week lists all-day events first and then events with times by start with time and colour`() {
        val late = timed(today, "15:30", "16:30", 0xFF0000FF.toInt(), "Spät")
        val early = timed(today, "08:05", "09:00", 0xFF00FF00.toInt(), "Früh")
        val bar = allDay(today, today, 0xFFFF0000.toInt(), "Feiertag")
        val entries = week(listOf(late, early, bar)).days.first { it.isToday }.entries
        assertEquals(listOf("Feiertag", "Früh", "Spät"), entries.map { it.title })
        assertEquals(listOf("Ganztägig", "08:05", "15:30"), entries.map { it.time })
        assertEquals(listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt()), entries.map { it.color })
        assertEquals(listOf(late.ref), entries.filter { it.title == "Spät" }.map { it.ref })
    }

    @Test
    fun `an event that ended is marked as past and a multi-day event shows its end on the last day`() {
        val done = timed(today, "08:00", "09:00", 0xFF010101.toInt(), "Vorbei")
        val running = Occurrence(
            ref = OccurrenceRef(ObjectId(77), ""), calendarId = CalendarId(1), title = "Reise", location = null,
            time = EventTime.Timed(
                ZonedDateTime.of(today.minusDays(1), LocalTime.of(20, 0), zone).toInstant(),
                ZonedDateTime.of(today, LocalTime.of(14, 15), zone).toInstant(),
                zone.id,
            ),
            color = 0xFF020202.toInt(), isRecurring = false, readOnly = false, hasConflict = false,
        )
        val entries = week(listOf(done, running)).days.first { it.isToday }.entries
        assertTrue(entries.first { it.title == "Vorbei" }.isPast)
        assertEquals("bis 14:15", entries.first { it.title == "Reise" }.time)
        assertEquals("20:00", week(listOf(running)).days.first { it.date == today.minusDays(1) }.entries.single().time)
    }

    @Test
    fun `events outside the week are not listed`() {
        val other = timed(today.plusDays(10), "10:00", "11:00", 0xFF030303.toInt())
        assertTrue(week(listOf(other)).days.all { it.entries.isEmpty() })
    }

    @Test
    fun `the day label has the weekday and the date`() {
        val label = week(emptyList()).days.first { it.isToday }.label
        assertTrue(label.startsWith("Mi") && "9." in label && "Dez" in label, label)
    }
}
