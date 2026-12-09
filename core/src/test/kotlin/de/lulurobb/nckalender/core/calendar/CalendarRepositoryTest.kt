package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.RecordingReminderRefresher
import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.HOUR_MS
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.addOccurrence
import de.lulurobb.nckalender.core.reminder.NoOpReminderRefresher
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ComponentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarRepositoryTest {

    @Test
    fun `KA-01 the list holds own, shared and group calendars in order`() = runTest {
        withEnv { env ->
            env.db.addCalendar(href = "/cal/own/", name = "Own", sortOrder = 0, kind = "OWN")
            env.db.addCalendar(href = "/cal/shared/", name = "Shared", sortOrder = 1, kind = "SHARED", canModify = false, canCreate = false, canDelete = false)
            val repo = CalendarRepository(env.store, NoOpReminderRefresher)
            assertEquals(listOf("Own", "Shared"), repo.list().map { it.displayName })
            assertEquals(listOf("Own", "Shared"), repo.calendars.first().map { it.displayName })
            assertTrue(repo.list()[1].rights.readOnly)
        }
    }

    @Test
    fun `KA-02 hiding and showing is stored on the device and reaches the flow`() = runTest {
        withEnv { env ->
            val id = CalendarId(env.db.addCalendar())
            val repo = CalendarRepository(env.store, NoOpReminderRefresher)
            val hiddenStates = mutableListOf<Boolean>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { repo.calendars.collect { hiddenStates += it.single().hidden } }

            assertTrue(repo.setHidden(id, true))
            assertTrue(repo.setHidden(id, false))
            job.cancel()
            assertEquals(listOf(false, true, false), hiddenStates)
            assertFalse(repo.get(id)!!.hidden)
        }
    }

    @Test
    fun `ER-08 change notifications can be switched on for a shared calendar only, not for an own calendar or a subscription`() = runTest {
        withEnv { env ->
            val own = CalendarId(env.db.addCalendar(href = "/cal/own/", name = "Own", kind = "OWN"))
            val shared = CalendarId(env.db.addCalendar(href = "/cal/shared/", name = "Shared", kind = "SHARED"))
            val feed = CalendarId(env.db.addCalendar(href = "/cal/feed/", name = "Feed", kind = "SUBSCRIPTION"))
            val repo = CalendarRepository(env.store, NoOpReminderRefresher)

            assertTrue(repo.setNotifyChanges(shared, true))
            assertFalse(repo.setNotifyChanges(own, true))
            assertFalse(repo.setNotifyChanges(feed, true))

            assertTrue(repo.get(shared)!!.notifyChanges)
            assertFalse(repo.get(own)!!.notifyChanges)
            assertFalse(repo.get(feed)!!.notifyChanges)
        }
    }

    @Test
    fun `KA-02 a hidden calendar disappears from the views and comes back`() = runTest {
        withEnv { env ->
            val cal = env.db.addCalendar()
            val obj = env.store.insertServerObject(CalendarId(cal), "/cal/e.ics", "e", ComponentType.VEVENT, "\"e\"", "t", ObjectDerived(summary = "E"), T0)
            env.db.addOccurrence(obj.value, cal, T0.toEpochMilli(), T0.toEpochMilli() + HOUR_MS)
            val repo = CalendarRepository(env.store, NoOpReminderRefresher)
            fun visible() = env.store.occurrences(T0.minusSeconds(60), T0.plusSeconds(7200)).size

            assertEquals(1, visible())
            repo.setHidden(CalendarId(cal), true)
            assertEquals(0, visible())
            repo.setHidden(CalendarId(cal), false)
            assertEquals(1, visible())
        }
    }

    @Test
    fun `ER-06 the reminder planning is told only when the visibility really changed`() = runTest {
        withEnv { env ->
            val id = CalendarId(env.db.addCalendar())
            val reminders = RecordingReminderRefresher()
            val repo = CalendarRepository(env.store, reminders)

            repo.setHidden(id, false)
            assertEquals(0, reminders.allChangedCount, "already shown")
            repo.setHidden(id, true)
            assertEquals(1, reminders.allChangedCount)
            repo.setHidden(id, true)
            assertEquals(1, reminders.allChangedCount, "already hidden")
            repo.setHidden(id, false)
            assertEquals(2, reminders.allChangedCount)
        }
    }

    @Test
    fun `hiding an unknown calendar reports false`() = runTest {
        withEnv { env ->
            val reminders = RecordingReminderRefresher()
            val repo = CalendarRepository(env.store, reminders)
            assertFalse(repo.setHidden(CalendarId(99), true))
            assertFalse(repo.setColorOverride(CalendarId(99), 0xFF000000.toInt()))
            assertEquals(0, reminders.allChangedCount)
            assertNull(repo.get(CalendarId(99)))
        }
    }

    @Test
    fun `KA-03 the colour override wins, is opaque and can be removed`() = runTest {
        withEnv { env ->
            val id = CalendarId(env.db.addCalendar(serverColor = 0xFF3366CC))
            val repo = CalendarRepository(env.store, NoOpReminderRefresher)

            assertTrue(repo.setColorOverride(id, 0x00D6336C)) // alpha is ignored
            val overridden = repo.get(id)!!
            assertEquals(0xFFD6336C.toInt(), overridden.color)
            assertEquals(0xFFD6336C.toInt(), overridden.colorOverride)
            assertEquals(0xFF3366CC.toInt(), overridden.serverColor)

            assertTrue(repo.setColorOverride(id, null))
            val reset = repo.get(id)!!
            assertEquals(0xFF3366CC.toInt(), reset.color)
            assertNull(reset.colorOverride)
        }
    }

    @Test
    fun `KA-03 the override is device local and survives a calendar update from the server`() = runTest {
        withEnv { env ->
            val id = CalendarId(env.db.addCalendar(href = "/cal/a/", name = "Old name", serverColor = 0xFF111111))
            val repo = CalendarRepository(env.store, NoOpReminderRefresher)
            repo.setColorOverride(id, 0xFF222222.toInt())
            repo.setHidden(id, true)
            env.db.addCalendar(href = "/cal/a/", name = "New name", serverColor = 0xFF333333)
            val after = repo.get(id)!!
            assertEquals("New name", after.displayName)
            assertEquals(0xFF333333.toInt(), after.serverColor)
            assertEquals(0xFF222222.toInt(), after.color)
            assertTrue(after.hidden)
        }
    }

    @Test
    fun `calendars accept new events only with the right to create and event support`() {
        fun info(canCreate: Boolean, components: Set<ComponentType>) = CalendarInfo(
            id = CalendarId(1), displayName = "C", color = 0, serverColor = null, colorOverride = null,
            kind = de.lulurobb.nckalender.model.CalendarKind.OWN, shareKind = de.lulurobb.nckalender.model.ShareKind.NONE,
            ownerName = null, rights = de.lulurobb.nckalender.model.CalendarRights(canCreate, canCreate, canCreate),
            components = components, hidden = false, order = 0, isServerDefault = false,
        )
        assertTrue(info(true, setOf(ComponentType.VEVENT)).acceptsNewEvents)
        assertFalse(info(false, setOf(ComponentType.VEVENT)).acceptsNewEvents)
        assertFalse(info(true, setOf(ComponentType.VTODO)).acceptsNewEvents)
    }
}
