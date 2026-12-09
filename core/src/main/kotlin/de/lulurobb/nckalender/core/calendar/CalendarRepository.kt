package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.reminder.ReminderRefresher
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.toStoredColor
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ComponentType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * The calendars of the account as the UI uses them (KA-01 to KA-03, KA-07): the list as a flow, showing and
 * hiding (KA-02) and the colour override (KA-03). Both settings are device local and are never sent to the
 * server. Everything works offline (SY-03).
 *
 * [reminders] is the hook of 8.9; the final wiring passes the real planner, [de.lulurobb.nckalender.core.reminder.NoOpReminderRefresher]
 * is for tests and the UI-only phase.
 *
 * Hidden calendars keep syncing (KA-02) and keep their reminder rows, but their events and reminders are filtered
 * out by the queries (ER-06), so showing or hiding only has to tell the reminder planning to re-plan (8.9).
 */
class CalendarRepository(
    private val store: LocalStore,
    private val reminders: ReminderRefresher,
) {
    /** All calendars in display order. Emits now and after every change of a calendar or of the default calendar. */
    val calendars: Flow<List<CalendarInfo>> get() = store.observeCalendars()

    /** The current list, read once. */
    suspend fun list(): List<CalendarInfo> = withContext(store.ioDispatcher) { store.calendars() }

    /** One calendar, or null if it does not exist (any more). */
    suspend fun get(id: CalendarId): CalendarInfo? = withContext(store.ioDispatcher) { store.calendar(id) }

    /**
     * Shows or hides a calendar (KA-02). Events of a hidden calendar disappear from all views at once. If the value
     * changes, the reminder planning is told (ER-06, 8.9).
     * @return false if the calendar does not exist.
     */
    suspend fun setHidden(id: CalendarId, hidden: Boolean): Boolean =
        withContext(store.ioDispatcher) {
            val changed = store.transaction {
                val current = store.database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull()
                when {
                    current == null -> null
                    current.hidden == hidden -> false
                    else -> {
                        store.database.calendarQueries.updateCalendarHidden(hidden, id.value)
                        true
                    }
                }
            }
            if (changed == true) reminders.allChanged()
            changed != null
        }

    /**
     * Switches the change notifications of a shared or group calendar on or off on this device (ER-08, default off).
     * An own calendar never notifies (nobody else writes there by default), and neither does a subscription (its events are the
     * feed's), so both are refused.
     * @return false if the calendar does not exist, is an own calendar or a subscription.
     */
    suspend fun setNotifyChanges(id: CalendarId, enabled: Boolean): Boolean =
        withContext(store.ioDispatcher) {
            store.transaction {
                val current = store.database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull()
                val allowed = current != null && current.kind == CalendarKind.SHARED.name
                if (allowed) store.database.calendarQueries.updateCalendarNotifyChanges(enabled, id.value)
                allowed
            }
        }

    /**
     * Sets the colour of a calendar on this device (KA-03); null removes the override and the server colour (or the
     * palette colour) shows again. The alpha channel is ignored, colours are always opaque.
     * @return false if the calendar does not exist.
     */
    suspend fun setColorOverride(id: CalendarId, argb: Int?): Boolean =
        withContext(store.ioDispatcher) {
            store.transaction {
                val exists = store.database.calendarQueries.selectCalendarById(id.value).executeAsOneOrNull() != null
                if (exists) store.database.calendarQueries.updateCalendarColorOverride(argb?.toStoredColor(), id.value)
                exists
            }
        }
}

/**
 * True if new events can be created in this calendar (TE-14): the server allows creating and the calendar takes events.
 * A calendar that is read only for the user, or that holds only tasks, is not a target for new events.
 */
val CalendarInfo.acceptsNewEvents: Boolean
    get() = rights.canCreate && ComponentType.VEVENT in components
