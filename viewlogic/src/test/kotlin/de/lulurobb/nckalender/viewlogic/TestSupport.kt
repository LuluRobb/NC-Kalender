package de.lulurobb.nckalender.viewlogic

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Fixed zone for the tests: Europe/Berlin like the owner's device. */
val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")

/** Reference "today" of the tests: Wednesday 9 December 2026, KW 50. */
val TODAY: LocalDate = LocalDate.of(2026, 12, 9)

fun ref(id: Long, key: String = ""): OccurrenceRef = OccurrenceRef(ObjectId(id), key)

fun date(y: Int, m: Int, d: Int): LocalDate = LocalDate.of(y, m, d)

fun instant(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Instant =
    LocalDateTime.of(y, m, d, h, min).atZone(BERLIN).toInstant()

fun timed(start: Instant, end: Instant): EventTime.Timed = EventTime.Timed(start, end, "Europe/Berlin")

fun allDay(start: LocalDate, endInclusive: LocalDate = start): EventTime = EventTime.AllDay(start, endInclusive)

fun occurrence(
    id: Long,
    time: EventTime,
    title: String = "Event $id",
    location: String? = null,
    color: Int = 0xFF2D6FD6.toInt(),
    readOnly: Boolean = false,
    hasConflict: Boolean = false,
    key: String = "",
    recurring: Boolean = false,
): Occurrence = Occurrence(
    ref = ref(id, key),
    calendarId = CalendarId(1),
    title = title,
    location = location,
    time = time,
    color = color,
    isRecurring = recurring,
    readOnly = readOnly,
    hasConflict = hasConflict,
)

/** Timed occurrence on one day from hour:minute to hour:minute. */
fun onDay(
    id: Long,
    day: LocalDate,
    from: Pair<Int, Int>,
    to: Pair<Int, Int>,
    title: String = "Event $id",
    readOnly: Boolean = false,
    recurring: Boolean = false,
): Occurrence =
    occurrence(
        id,
        timed(
            instant(day.year, day.monthValue, day.dayOfMonth, from.first, from.second),
            instant(day.year, day.monthValue, day.dayOfMonth, to.first, to.second),
        ),
        title = title,
        readOnly = readOnly,
        recurring = recurring,
    )
