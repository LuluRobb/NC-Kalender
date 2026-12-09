package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.ui.drawer.testDetail
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConflictFormatTest {

    private val texts = ConflictTexts(
        untitled = "(Ohne Titel)",
        allDay = "Ganztägig",
        noValue = "-",
        weekdaysShort = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"),
        monthsShort = listOf("Jan.", "Feb.", "März", "Apr.", "Mai", "Juni", "Juli", "Aug.", "Sep.", "Okt.", "Nov.", "Dez."),
    )
    private val utc = ZoneId.of("UTC")

    @Test
    fun `a timed event shows title, date, time and location`() {
        val fields = texts.describe(testDetail(1, "Teamrunde", startHour = 10, endHour = 11, location = "Raum 5"), utc)
        assertEquals(VersionFields("Teamrunde", "Mi., 9. Dez. 2026", "10:00 - 11:00", "Raum 5"), fields)
    }

    @Test
    fun `the time is shown in the zone of the device`() {
        val fields = texts.describe(testDetail(1, "Teamrunde", startHour = 10, endHour = 11), ZoneId.of("Europe/Berlin"))
        assertEquals("11:00 - 12:00", fields.time)
    }

    @Test
    fun `an empty title and an empty location get placeholders`() {
        val fields = texts.describe(testDetail(1, "  ", location = "  "), utc)
        assertEquals("(Ohne Titel)", fields.title)
        assertEquals("-", fields.location)
        assertEquals("-", texts.describe(testDetail(1, "x", location = null), utc).location)
    }

    @Test
    fun `an all day event shows the day and the word all day`() {
        val detail = testDetail(1, "Geburtstag").copy(time = EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 24)))
        val fields = texts.describe(detail, utc)
        assertEquals("Do., 24. Dez. 2026", fields.date)
        assertEquals("Ganztägig", fields.time)
    }

    @Test
    fun `a several day all day event shows the period`() {
        val detail = testDetail(1, "Urlaub").copy(time = EventTime.AllDay(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 2)))
        assertEquals("Mo., 28. Dez. 2026 - Sa., 2. Jan. 2027", texts.describe(detail, utc).date)
    }

    @Test
    fun `a timed event over midnight shows both days`() {
        val time = EventTime.Timed(Instant.parse("2026-12-11T22:00:00Z"), Instant.parse("2026-12-12T02:00:00Z"), "UTC")
        val fields = texts.describe(testDetail(1, "Nachtwanderung").copy(time = time), utc)
        assertEquals("Fr., 11. Dez. 2026 - Sa., 12. Dez. 2026", fields.date)
        assertEquals("22:00 - 02:00", fields.time)
    }

    @Test
    fun `an end exactly at midnight reads 24 00 on the day before`() {
        val time = EventTime.Timed(Instant.parse("2026-12-11T20:00:00Z"), Instant.parse("2026-12-12T00:00:00Z"), "UTC")
        val fields = texts.describe(testDetail(1, "Feier").copy(time = time), utc)
        assertEquals("Fr., 11. Dez. 2026", fields.date)
        assertEquals("20:00 - 24:00", fields.time)
    }

    @Test
    fun `only the fields that differ are marked`() {
        val a = VersionFields("Teamrunde", "Mi., 9. Dez. 2026", "10:00 - 11:00", "-")
        val b = VersionFields("Teamrunde (Server)", "Mi., 9. Dez. 2026", "11:00 - 12:00", "Raum 5")
        assertEquals(FieldDifferences(title = true, date = false, time = true, location = true), a.differences(b))
        assertEquals(FieldDifferences(title = true, date = false, time = true, location = true), b.differences(a))
    }

    @Test
    fun `a location that is absent on one side and blank on the other is no change`() {
        val mine = texts.describe(testDetail(1, "Teamrunde", location = null), utc)
        val server = texts.describe(testDetail(1, "Teamrunde", location = "  "), utc)
        assertEquals("-", mine.location)
        assertEquals(false, mine.differences(server).location)
        assertEquals(false, server.differences(mine).location)
    }

    @Test
    fun `identical versions have no difference and a missing other side marks nothing`() {
        val a = VersionFields("Teamrunde", "Mi., 9. Dez. 2026", "10:00 - 11:00", "-")
        assertEquals(FieldDifferences.NONE, a.differences(a.copy()))
        assertEquals(FieldDifferences.NONE, a.differences(null))
    }

    @Test
    fun `every combination of kind and choice has its own snackbar text except the shared server one`() {
        val ids = ConflictKind.entries.flatMap { kind -> ConflictChoice.entries.map { conflictMessageRes(kind, it) } }
        assertEquals(6, ids.size)
        // "Server-Version übernommen" is the answer for both kinds that show a server version.
        assertEquals(5, ids.toSet().size)
        assertTrue(ids.all { it != 0 })
    }
}
