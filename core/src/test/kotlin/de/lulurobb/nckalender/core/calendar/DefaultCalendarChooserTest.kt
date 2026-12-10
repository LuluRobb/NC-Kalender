package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.addAccount
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** TE-15: last used, else the Nextcloud default, else the first own calendar. */
class DefaultCalendarChooserTest {

    private fun env(block: suspend (de.lulurobb.nckalender.core.TestEnv, DefaultCalendarChooser) -> Unit) = runTest {
        withEnv { env -> block(env, DefaultCalendarChooser(env.store)) }
    }

    @Test
    fun `the first time the server default calendar is chosen`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/a/", name = "A", sortOrder = 0)
        val b = env.db.addCalendar(href = "/cal/b/", name = "B", sortOrder = 1)
        env.db.addAccount(defaultCalendarHref = "/cal/b/")
        assertEquals(CalendarId(b), chooser.choose())
    }

    @Test
    fun `without a server default the first own calendar is chosen`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/shared/", sortOrder = 0, kind = "SHARED")
        val own = env.db.addCalendar(href = "/cal/own/", sortOrder = 1, kind = "OWN")
        env.db.addAccount()
        assertEquals(CalendarId(own), chooser.choose())
    }

    @Test
    fun `the calendar used last wins over the server default`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/a/", sortOrder = 0)
        val b = env.db.addCalendar(href = "/cal/b/", sortOrder = 1)
        val c = env.db.addCalendar(href = "/cal/c/", sortOrder = 2)
        env.db.addAccount(defaultCalendarHref = "/cal/b/")
        chooser.rememberUsed(CalendarId(c))
        assertEquals(CalendarId(c), chooser.choose())
        assertEquals("/cal/c/", env.store.lastUsedCalendarHref())
        chooser.rememberUsed(CalendarId(b))
        assertEquals(CalendarId(b), chooser.choose())
    }

    @Test
    fun `a last used calendar that was deleted gives way to the server default`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/a/", sortOrder = 0)
        val b = env.db.addCalendar(href = "/cal/b/", sortOrder = 1)
        val gone = env.db.addCalendar(href = "/cal/gone/", sortOrder = 2)
        env.db.addAccount(defaultCalendarHref = "/cal/b/")
        chooser.rememberUsed(CalendarId(gone))
        env.store.removeCalendar(CalendarId(gone))
        assertEquals(CalendarId(b), chooser.choose())
    }

    @Test
    fun `a hidden or read-only last used calendar is skipped`() = env { env, chooser ->
        val a = env.db.addCalendar(href = "/cal/a/", sortOrder = 0)
        val hidden = env.db.addCalendar(href = "/cal/hidden/", sortOrder = 1)
        val readOnly = env.db.addCalendar(href = "/cal/ro/", sortOrder = 2, canCreate = false, canModify = false, canDelete = false)
        env.db.addAccount()
        chooser.rememberUsed(CalendarId(hidden))
        env.db.calendarQueries.updateCalendarHidden(true, hidden)
        assertEquals(CalendarId(a), chooser.choose())
        chooser.rememberUsed(CalendarId(readOnly))
        assertEquals(CalendarId(a), chooser.choose())
    }

    @Test
    fun `an unusable server default gives way to the first own calendar`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/ro/", sortOrder = 0, canCreate = false, canModify = false, canDelete = false)
        val own = env.db.addCalendar(href = "/cal/own/", sortOrder = 1)
        env.db.addAccount(defaultCalendarHref = "/cal/ro/")
        assertEquals(CalendarId(own), chooser.choose())
    }

    @Test
    fun `calendars that take no events are never chosen`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/tasks/", sortOrder = 0, components = "VTODO")
        val events = env.db.addCalendar(href = "/cal/events/", sortOrder = 1, components = "VEVENT,VTODO")
        env.db.addAccount(defaultCalendarHref = "/cal/tasks/")
        assertEquals(CalendarId(events), chooser.choose())
    }

    @Test
    fun `with only a writable shared calendar that one is chosen`() = env { env, chooser ->
        env.db.addCalendar(href = "/cal/ro/", sortOrder = 0, kind = "SHARED", canCreate = false, canModify = false, canDelete = false)
        val shared = env.db.addCalendar(href = "/cal/team/", sortOrder = 1, kind = "SHARED")
        env.db.addAccount()
        assertEquals(CalendarId(shared), chooser.choose())
    }

    @Test
    fun `no usable calendar gives null`() = env { env, chooser ->
        assertNull(chooser.choose())
        env.db.addCalendar(href = "/cal/ro/", canCreate = false, canModify = false, canDelete = false)
        env.db.addCalendar(href = "/cal/hidden/", hidden = true)
        assertNull(chooser.choose())
    }

    @Test
    fun `remembering an unknown calendar changes nothing`() = env { env, chooser ->
        env.db.addAccount()
        chooser.rememberUsed(CalendarId(77))
        assertNull(env.store.lastUsedCalendarHref())
    }
}
