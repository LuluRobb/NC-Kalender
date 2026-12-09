package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.core.sync.ChangeKind
import de.lulurobb.nckalender.core.sync.ChangeNotice
import de.lulurobb.nckalender.model.EventTime
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** The notices of one calendar in one delivery (ER-08): shown one per event, with a summary when there are more than [SUMMARY_FROM]. */
internal class ChangeGroup(val calendarId: Long, val calendarName: String, val notices: List<ChangeNotice>) {
    val needsSummary: Boolean get() = notices.size > SUMMARY_FROM

    companion object {
        /** A summary is added above this many notifications of one calendar (DESIGN 6.12). */
        const val SUMMARY_FROM = 3
    }
}

/** Groups [notices] per calendar, in the order of first appearance. */
internal fun groupByCalendar(notices: List<ChangeNotice>): List<ChangeGroup> =
    notices.groupBy { it.calendarId.value }.map { (id, list) -> ChangeGroup(id, list.first().calendarName, list) }

/** What a tap on a change notification opens (ER-08, DESIGN 6.12). */
internal sealed interface ChangeTap {
    /** The detail of the event: the contract of the reminder notification ([NotificationContract.ACTION_OPEN_OCCURRENCE]). */
    data class Occurrence(val request: OpenOccurrenceRequest) : ChangeTap

    /** The day view of [epochDay] (a deleted event has no detail any more): [NotificationContract.ACTION_OPEN_DAY]. */
    data class Day(val epochDay: Long) : ChangeTap

    /** Only start the app. */
    data object App : ChangeTap
}

/** The tap target of [notice]: detail for a created or changed event, the day for a deleted one (or the app if no day is known). */
internal fun tapTargetOf(notice: ChangeNotice, zone: ZoneId): ChangeTap = when {
    notice.kind != ChangeKind.DELETED -> ChangeTap.Occurrence(OpenOccurrenceRequest(notice.objectId.value, notice.uid, notice.recurrenceKey))
    else -> notice.time?.let { ChangeTap.Day(dayOf(it, zone).toEpochDay()) } ?: ChangeTap.App
}

private fun dayOf(time: EventTime, zone: ZoneId): LocalDate = when (time) {
    is EventTime.AllDay -> time.start
    is EventTime.Timed -> time.start.atZone(time.zoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zone).toLocalDate()
}

/**
 * The words of a change notification (ER-08, DESIGN 6.12), built from the `platform_change_` templates, so it runs on the JVM.
 * Title: "&lt;calendar&gt;: Termin geändert". Text: "Anna hat „Elternabend“ geändert - Mi., 10. Dez., 19:00"; without a known author
 * "„Elternabend“ wurde geändert - Mi., 10. Dez., 19:00". Only the title and the time of the event are used (SE-*).
 *
 * @param titles templates with `%1$s` = calendar name, per kind.
 * @param withAuthor templates with `%1$s` = author, `%2$s` = event title, per kind.
 * @param withoutAuthor templates with `%1$s` = event title, per kind.
 * @param withTime template with `%1$s` = the text and `%2$s` = the time line, used when the event has a time.
 */
internal class ChangeTextFormatter(
    private val titles: Map<ChangeKind, String>,
    private val withAuthor: Map<ChangeKind, String>,
    private val withoutAuthor: Map<ChangeKind, String>,
    private val withTime: String,
    private val untitled: String,
    private val times: ReminderTextFormatter,
    private val locale: Locale,
) {
    fun title(notice: ChangeNotice): String = String.format(locale, titles.getValue(notice.kind), notice.calendarName)

    fun text(notice: ChangeNotice, today: LocalDate, zone: ZoneId): String {
        val name = notice.title.ifBlank { untitled }
        val author = notice.author?.takeIf { it.isNotBlank() }
        val body = if (author != null) {
            String.format(locale, withAuthor.getValue(notice.kind), author, name)
        } else {
            String.format(locale, withoutAuthor.getValue(notice.kind), name)
        }
        val time = notice.time ?: return body
        return String.format(locale, withTime, body, times.timeLine(time, today, zone))
    }
}
