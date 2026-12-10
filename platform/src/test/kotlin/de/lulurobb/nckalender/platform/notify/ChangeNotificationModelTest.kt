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

    private fun group(n: Int, calendar: Long = 1) = groupByCalendar((1..n).map { notice(uid = "e$it", calendar = calendar) }).single()

    private val tagOf = { n: ChangeNotice -> "t-${n.uid}" }

    @Test
    fun `groups are per calendar`() {
        val groups = groupByCalendar((1..4).map { notice(uid = "a$it", calendar = 1) } + (1..3).map { notice(uid = "b$it", calendar = 2) })
        assertEquals(listOf(1L, 2L), groups.map { it.calendarId })
        assertEquals(listOf(4, 3), groups.map { it.notices.size })
    }

    @Test
    fun `up to three changes are single notifications, a summary comes above three`() {
        val three = planGroup(group(3), 0, emptySet(), tagOf)
        assertTrue(three.postIndividually)
        assertFalse(three.summary)
        val four = planGroup(group(4), 0, emptySet(), tagOf)
        assertTrue(four.postIndividually)
        assertTrue(four.summary)
        assertEquals(4, four.total)
    }

    @Test
    fun `a large delta of more than five shows only the summary and takes the active ones into it`() {
        val five = planGroup(group(5), 0, emptySet(), tagOf)
        assertTrue(five.postIndividually)
        val large = planGroup(group(40), 0, setOf("t-old1", "t-old2"), tagOf)
        assertFalse(large.postIndividually)
        assertTrue(large.summary)
        assertEquals(setOf("t-old1", "t-old2"), large.cancel)
        assertEquals(42, large.total)
        assertEquals(42, large.collapsed)
    }

    @Test
    fun `a later small run updates the count of the summary and the same event does not count twice`() {
        val next = planGroup(group(2), 42, emptySet(), tagOf)
        assertTrue(next.postIndividually)
        assertTrue(next.summary)
        assertEquals(44, next.total)
        assertEquals(42, next.collapsed)
        // e1 is on screen already and comes again: it replaces itself.
        val again = planGroup(group(2), 0, setOf("t-e1"), tagOf)
        assertEquals(2, again.total)
        assertFalse(again.summary)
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
