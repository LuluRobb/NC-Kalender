package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.core.sync.ChangeKind
import de.lulurobb.nckalender.core.sync.ChangeNotice
import de.lulurobb.nckalender.model.EventTime
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The notices of one calendar in one delivery (ER-08): shown one per event, with a summary when more than [SUMMARY_FROM] are
 * active, and only one summary "N Änderungen in <Kalender>" when the run brought more than [COLLAPSE_ABOVE].
 */
internal class ChangeGroup(val calendarId: Long, val calendarName: String, val notices: List<ChangeNotice>) {
    val collapsed: Boolean get() = notices.size > COLLAPSE_ABOVE

    companion object {
        /** A summary is added above this many notifications of one calendar (DESIGN 6.12). */
        const val SUMMARY_FROM = 3

        /** A run with more changes than this in one calendar shows only the summary. */
        const val COLLAPSE_ABOVE = 5
    }
}

/**
 * What to do for one calendar after a run: cancel [cancel] (tags of single notifications that go into the summary), post the
 * single notifications or not, and the summary with [total] changes ([collapsed] of them only inside the summary).
 */
internal class GroupPlan(val cancel: Set<String>, val postIndividually: Boolean, val collapsed: Int, val total: Int, val summary: Boolean)

/**
 * The plan for [group] given what is on screen: [previousCollapsed] changes held only by the summary, and the tags of the active
 * single notifications. The count of the summary so reflects the active notifications of the calendar, and a later small run
 * updates it.
 */
internal fun planGroup(group: ChangeGroup, previousCollapsed: Int, activeTags: Set<String>, tagOf: (ChangeNotice) -> String): GroupPlan {
    if (group.collapsed) {
        val collapsed = previousCollapsed + activeTags.size + group.notices.size
        return GroupPlan(activeTags, false, collapsed, collapsed, true)
    }
    val after = activeTags + group.notices.map(tagOf)
    val total = previousCollapsed + after.size
    return GroupPlan(emptySet(), true, previousCollapsed, total, previousCollapsed > 0 || total > ChangeGroup.SUMMARY_FROM)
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
 * Title: "&lt;calendar&gt;: Termin geändert". Text: "Anna hat „Elternabend“ geändert", then a middle dot (U+00B7) and the time
 * "Mi., 10. Dez., 19:00"; without a known author "„Elternabend“ wurde geändert" and the time likewise. The hyphen stays for the
 * time range. Only the title and the time of the event are used (SE-*).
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
