package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import kotlinx.coroutines.withContext

/**
 * Chooses the calendar that is preselected for a new event (TE-15, GE-02, GE-08, IM-02).
 *
 * Order (the first usable one wins):
 * 1. the calendar used last,
 * 2. the default calendar of Nextcloud (`schedule-default-calendar-URL`),
 * 3. the first own calendar,
 * 4. as an assumption, the first calendar of any kind that accepts new events (a user who only has shared
 *    calendars with write access still gets a target).
 *
 * "Usable" means: exists, is shown (not hidden), and accepts new events ([acceptsNewEvents], TE-14). Null if no
 * calendar is usable, so the form shows no preselection and cannot save.
 */
class DefaultCalendarChooser(private val store: LocalStore) {

    /** Reads the calendars and the last used calendar and chooses. */
    suspend fun choose(): CalendarId? =
        withContext(store.ioDispatcher) {
            val calendars = store.calendars()
            val lastUsed = store.lastUsedCalendarHref()?.let(store::calendarIdByHref)
            choose(calendars, lastUsed)
        }

    /** Remembers [id] as the calendar used last, called when an event was saved in it (TE-15). */
    suspend fun rememberUsed(id: CalendarId) {
        withContext(store.ioDispatcher) {
            store.transaction {
                val calendar = store.database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull()
                if (calendar != null) store.database.accountQueries.updateLastUsedCalendar(calendar.href)
            }
        }
    }

    companion object {
        /** The rule alone, on a list. [lastUsed] is null if none was recorded or it is not in [calendars] any more. */
        fun choose(calendars: List<CalendarInfo>, lastUsed: CalendarId?): CalendarId? {
            val usable = calendars.filter { !it.hidden && it.acceptsNewEvents }
            return (
                usable.firstOrNull { it.id == lastUsed }
                    ?: usable.firstOrNull { it.isServerDefault }
                    ?: usable.firstOrNull { it.kind == CalendarKind.OWN }
                    ?: usable.firstOrNull()
                )?.id
        }
    }
}
