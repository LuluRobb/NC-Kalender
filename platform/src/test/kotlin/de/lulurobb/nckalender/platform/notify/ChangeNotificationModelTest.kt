package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.core.sync.ChangeKind
import de.lulurobb.nckalender.core.sync.ChangeNotice
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ER-08, DESIGN 6.12: texts, grouping and tap targets of the change notifications (synthetic data). */
class ChangeNotificationModelTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 9)

    private val formatter = ChangeTextFormatter(
        titles = mapOf(
            ChangeKind.CREATED to "%1\$s: Neuer Termin",
            ChangeKind.CHANGED to "%1\$s: Termin ge\u00e4ndert",
            ChangeKind.DELETED to "%1\$s: Termin gel\u00f6scht",
        ),
        withAuthor = mapOf(
            ChangeKind.CREATED to "%1\$s hat \u201e%2\$s\u201c angelegt",
            ChangeKind.CHANGED to "%1\$s hat \u201e%2\$s\u201c ge\u00e4ndert",
            ChangeKind.DELETED to "%1\$s hat \u201e%2\$s\u201c gel\u00f6scht",
        ),
        withoutAuthor = mapOf(
            ChangeKind.CREATED to "\u201e%1\$s\u201c wurde angelegt",
            ChangeKind.CHANGED to "\u201e%1\$s\u201c wurde ge\u00e4ndert",
            ChangeKind.DELETED to "\u201e%1\$s\u201c wurde gel\u00f6scht",
        ),
        withTime = "%1\$s - %2\$s",
        untitled = "(Ohne Titel)",
        times = ReminderTextFormatter("Heute", "Morgen", "EEE, d. MMM", "HH:mm", "%1\$s, ganzt\u00e4gig", "%1\$s - %2\$s, ganzt\u00e4gig", Locale.GERMAN),
        locale = Locale.GERMAN,
    )

    private fun notice(
        kind: ChangeKind = ChangeKind.CHANGED,
        author: String? = "Anna",
        title: String = "Elternabend",
        time: EventTime? = EventTime.Timed(Instant.parse("2026-12-10T18:00:00Z"), Instant.parse("2026-12-10T19:00:00Z"), "Europe/Berlin"),
        calendar: Long = 1,
        uid: String = "u1",
    ) = ChangeNotice(CalendarId(calendar), "Familie $calendar", kind, author, ObjectId(7), uid, "", title, time)

    @Test
    fun `the title names the calendar and the kind`() {
        assertEquals("Familie 1: Termin ge\u00e4ndert", formatter.title(notice()))
        assertEquals("Familie 1: Neuer Termin", formatter.title(notice(ChangeKind.CREATED)))
        assertEquals("Familie 1: Termin gel\u00f6scht", formatter.title(notice(ChangeKind.DELETED)))
    }

    @Test
    fun `the text says who did what with title and time`() {
        assertEquals("Anna hat \u201eElternabend\u201c ge\u00e4ndert - Morgen, 19:00 - 20:00", formatter.text(notice(), today, zone))
        assertEquals("Anna hat \u201eElternabend\u201c angelegt - Morgen, 19:00 - 20:00", formatter.text(notice(ChangeKind.CREATED), today, zone))
        assertEquals("Anna hat \u201eElternabend\u201c gel\u00f6scht - Morgen, 19:00 - 20:00", formatter.text(notice(ChangeKind.DELETED), today, zone))
    }

    @Test
    fun `without a known author the text is passive, a blank author counts as unknown`() {
        assertEquals("\u201eElternabend\u201c wurde ge\u00e4ndert - Morgen, 19:00 - 20:00", formatter.text(notice(author = null), today, zone))
        assertEquals("\u201eElternabend\u201c wurde gel\u00f6scht - Morgen, 19:00 - 20:00", formatter.text(notice(ChangeKind.DELETED, author = " "), today, zone))
    }

    @Test
    fun `an event without time or title still gives a text`() {
        assertEquals("Anna hat \u201e(Ohne Titel)\u201c ge\u00e4ndert", formatter.text(notice(title = "", time = null), today, zone))
        val allDay = EventTime.AllDay(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 11))
        assertEquals("Anna hat \u201eElternabend\u201c ge\u00e4ndert - Fr., 11. Dez., ganzt\u00e4gig", formatter.text(notice(time = allDay), today, zone))
    }

    @Test
    fun `a summary is added above three notifications of one calendar and groups are per calendar`() {
        val groups = groupByCalendar(
            (1..4).map { notice(uid = "a$it", calendar = 1) } + (1..3).map { notice(uid = "b$it", calendar = 2) },
        )
        assertEquals(listOf(1L, 2L), groups.map { it.calendarId })
        assertEquals(listOf(4, 3), groups.map { it.notices.size })
        assertTrue(groups[0].needsSummary)
        assertFalse(groups[1].needsSummary)
    }

    @Test
    fun `a tap opens the detail, for a deleted event the day, and the app without a day`() {
        val changed = tapTargetOf(notice(), zone)
        assertEquals(ChangeTap.Occurrence(OpenOccurrenceRequest(7, "u1", "")), changed)
        // 2026-12-10 19:00 in Berlin is the 10th.
        assertEquals(ChangeTap.Day(LocalDate.of(2026, 12, 10).toEpochDay()), tapTargetOf(notice(ChangeKind.DELETED), zone))
        val late = EventTime.Timed(Instant.parse("2026-12-10T23:30:00Z"), Instant.parse("2026-12-11T00:00:00Z"), "Europe/Berlin")
        assertEquals(ChangeTap.Day(LocalDate.of(2026, 12, 11).toEpochDay()), tapTargetOf(notice(ChangeKind.DELETED, time = late), zone))
        assertEquals(ChangeTap.App, tapTargetOf(notice(ChangeKind.DELETED, time = null), zone))
    }

    @Test
    fun `the channel and the day action keep the names the app reads`() {
        assertEquals("changes", NotificationContract.CHANNEL_CHANGES)
        assertEquals("de.lulurobb.nckalender.OPEN_DAY", NotificationContract.ACTION_OPEN_DAY)
        assertEquals("de.lulurobb.nckalender.extra.EPOCH_DAY", NotificationContract.EXTRA_EPOCH_DAY)
    }
}
