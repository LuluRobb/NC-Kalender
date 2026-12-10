package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeCandidate
import de.lulurobb.nckalender.model.event.AttendeeSource
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * TN-01 in the form: the attendee chips, the debounced search, the typed mail address offline, the warning and what is saved. The search runs in the background
 * scope, so the tests move the virtual clock over the debounce explicitly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AttendeeFormTest {

    private val directory = listOf(
        AttendeeCandidate("jan@example.org", "Jan Beispiel", AttendeeSource.USER),
        AttendeeCandidate("anja@example.org", "Anja Kontakt", AttendeeSource.CONTACT),
    )

    private val stored = listOf(
        Attendee("hannah@example.org", "Hannah", AttendeeStatus.ACCEPTED),
        Attendee("gast@example.org", null, AttendeeStatus.NEEDS_ACTION),
    )

    private fun withForm(target: FormTarget, setup: FakeAppPlatform.() -> Unit = {}, block: suspend TestScope.(FormModel, FakeAppPlatform) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val platform = testPlatform().apply {
                attendeeDirectory = directory
                setup()
            }
            val model = FormModel(platform, backgroundScope, eventTime(), AppMessages(), target)
            advanceUntilIdle()
            block(model, platform)
        }

    private val withAttendees: FakeAppPlatform.() -> Unit = {
        val organizer = Attendee("ich@example.org", "Ich", AttendeeStatus.ACCEPTED, isOrganizer = true, isUser = true)
        val detail = detailOf().copy(attendees = listOf(organizer) + stored)
        details.value = mapOf(detail.ref to detail)
    }

    private val editAll = FormTarget.Edit(EVENT_REF, SeriesScope.ALL)

    @Test
    fun `TN-01 the stored attendees show as chips, unchanged they keep the form clean and are handed back as they were`() =
        withForm(editAll, withAttendees) { model, platform ->
            assertEquals(stored, model.attendees.state.value.attendees)
            assertFalse(model.state.value.dirty)
            model.setTitle("Neu")
            model.save()
            advanceUntilIdle()
            assertEquals(stored, platform.updatedEvents.single().third.attendees)
        }

    @Test
    fun `TN-01 the search runs after the pause with at least two characters and hides chosen people`() = withForm(FormTarget.New()) { model, platform ->
        val attendees = model.attendees
        attendees.openPicker()
        attendees.setQuery("a")
        advanceTimeBy(AttendeeModel.DEBOUNCE_MILLIS + 1)
        runCurrent()
        assertTrue(platform.attendeeQueries.isEmpty(), "one character does not search")
        attendees.setQuery("an")
        attendees.setQuery("anj")
        advanceTimeBy(AttendeeModel.DEBOUNCE_MILLIS - 1)
        assertTrue(platform.attendeeQueries.isEmpty(), "nothing before the pause")
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf("anj"), platform.attendeeQueries, "only the last text is searched")
        assertEquals(listOf("anja@example.org"), attendees.state.value.contacts.map { it.address })
        attendees.add(attendees.state.value.contacts.single())
        assertTrue(attendees.state.value.contacts.isEmpty())
        assertEquals(listOf("anja@example.org"), attendees.state.value.attendees.map { it.address })
        assertTrue(model.state.value.dirty)
        assertTrue(attendees.state.value.externalWarning, "a contact may be outside Nextcloud: the warning shows")
    }

    @Test
    fun `TN-01 a Nextcloud user gives no warning, removing it again leaves the form clean`() = withForm(FormTarget.New()) { model, _ ->
        val attendees = model.attendees
        attendees.setQuery("jan")
        advanceTimeBy(AttendeeModel.DEBOUNCE_MILLIS + 1)
        runCurrent()
        attendees.add(attendees.state.value.users.single())
        assertFalse(attendees.state.value.externalWarning)
        attendees.remove("jan@example.org")
        assertTrue(attendees.state.value.attendees.isEmpty())
        assertNull(attendees.result(isNew = true))
    }

    @Test
    fun `TN-01 offline the hint shows and a typed mail address can be added, a broken one cannot`() =
        withForm(FormTarget.New(), { attendeeSearchOffline = true; syncOverview.value = syncOverview.value.copy(offline = true) }) { model, platform ->
            val attendees = model.attendees
            attendees.openPicker()
            assertTrue(attendees.state.value.offline)
            attendees.setQuery("lea@example")
            assertNull(attendees.state.value.mailCandidate)
            attendees.setQuery("Lea@Example.org")
            advanceUntilIdle()
            assertEquals("Lea@Example.org", attendees.state.value.mailCandidate)
            attendees.addTypedAddress()
            assertEquals("", attendees.state.value.query)
            assertEquals(listOf("lea@example.org"), attendees.state.value.attendees.map { it.key })
            assertTrue(attendees.state.value.externalWarning)
            // The same address again is no candidate.
            attendees.setQuery("lea@example.org")
            assertNull(attendees.state.value.mailCandidate)
            attendees.closePicker()
            assertFalse(attendees.state.value.pickerOpen)

            model.setTitle("Treffen")
            model.save()
            advanceUntilIdle()
            assertEquals(listOf("lea@example.org"), platform.createdEvents.single().attendees!!.map { it.key })
        }

    @Test
    fun `TN-01 removing a stored attendee is saved as the new list, the stored ones give no warning`() = withForm(editAll, withAttendees) { model, platform ->
        model.attendees.remove("gast@example.org")
        assertTrue(model.state.value.dirty)
        assertFalse(model.attendees.state.value.externalWarning)
        model.save()
        advanceUntilIdle()
        assertEquals(listOf("hannah@example.org"), platform.updatedEvents.single().third.attendees!!.map { it.key })
    }

    @Test
    fun `TN-01 the field shows only for own events in own calendars, otherwise the attendees go back unchanged`() =
        withForm(editAll, {
            val foreign = Attendee("jan@example.org", "Jan", AttendeeStatus.ACCEPTED, isOrganizer = true)
            val detail = detailOf().copy(attendees = listOf(foreign) + stored)
            details.value = mapOf(detail.ref to detail)
        }) { model, platform ->
            assertFalse(model.state.value.attendeesOffered, "foreign organizer")
            model.setTitle("Neu")
            model.save()
            advanceUntilIdle()
            assertNull(platform.updatedEvents.single().third.attendees)
        }

    @Test
    fun `TN-01 a shared calendar hides the field, an own one shows it`() = withForm(editAll, withAttendees) { model, platform ->
        assertTrue(model.state.value.attendeesOffered)
        model.attendees.remove("gast@example.org")
        model.setCalendar(SHARED)
        assertFalse(model.state.value.attendeesOffered)
        model.save()
        advanceUntilIdle()
        assertEquals(stored, platform.updatedEvents.single().third.attendees, "a hidden field changes nothing")
    }

    @Test
    fun `TN-01 a new event without attendees hands back none`() = withForm(FormTarget.New()) { model, platform ->
        model.setTitle("Allein")
        model.save()
        advanceUntilIdle()
        assertNull(platform.createdEvents.single().attendees)
    }
}
