package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-04 to TE-06, TE-09 in the form: colour, visibility, location suggestions and the copy of an event. */
@OptIn(ExperimentalCoroutinesApi::class)
class FormComfortTest {

    private fun withForm(target: FormTarget, setup: FakeAppPlatform.() -> Unit = {}, block: suspend TestScope.(FormModel, FakeAppPlatform) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val platform = testPlatform().apply(setup)
            val model = FormModel(platform, backgroundScope, eventTime(), AppMessages(), target)
            advanceUntilIdle()
            block(model, platform)
        }

    private fun existing(color: String? = "seagreen", visibility: EventVisibility = EventVisibility.BUSY, location: String? = "Raum 1"): FakeAppPlatform.() -> Unit = {
        val detail = detailOf(location = location).copy(color = color, visibility = visibility)
        details.value = mapOf(detail.ref to detail)
        occurrenceList.value = emptyList()
    }

    private val editAll = FormTarget.Edit(EVENT_REF, SeriesScope.ALL)

    @Test
    fun `TE-05 TE-06 the form of an event shows its colour and visibility and an unchanged form is not dirty`() = withForm(editAll, existing()) { model, _ ->
        assertEquals("seagreen", model.state.value.color)
        assertEquals(1, model.state.value.colorIndex)
        assertEquals(EventVisibility.BUSY, model.state.value.visibility)
        assertFalse(model.state.value.dirty)
    }

    @Test
    fun `TE-05 a foreign colour shows the nearest palette entry and is handed back unchanged`() = withForm(editAll, existing(color = "dodgerblue")) { model, platform ->
        assertEquals(0, model.state.value.colorIndex)
        model.setTitle("Neu")
        model.save()
        advanceUntilIdle()
        assertEquals("dodgerblue", platform.updatedEvents.single().third.color)
    }

    @Test
    fun `TE-05 TE-06 choosing a colour and a visibility makes the form dirty and is saved with the fields`() = withForm(editAll, existing(color = null, visibility = EventVisibility.PUBLIC)) { model, platform ->
        assertNull(model.state.value.colorIndex)
        model.setColor("crimson")
        model.setColor(null)
        assertNull(model.state.value.color, "back to the calendar colour: the value goes away")
        model.setColor("crimson")
        model.setVisibility(EventVisibility.PRIVATE)
        assertTrue(model.state.value.dirty)
        assertEquals(4, model.state.value.colorIndex)
        model.save()
        advanceUntilIdle()
        val fields = platform.updatedEvents.single().third
        assertEquals("crimson", fields.color)
        assertEquals(EventVisibility.PRIVATE, fields.visibility)
    }

    @Test
    fun `TE-05 a new event with a colour creates it with that colour`() = withForm(FormTarget.New()) { model, platform ->
        model.setTitle("Mit Farbe")
        model.setColor("teal")
        model.setVisibility(EventVisibility.BUSY)
        model.save()
        advanceUntilIdle()
        val fields = platform.createdEvents.single()
        assertEquals("teal", fields.color)
        assertEquals(EventVisibility.BUSY, fields.visibility)
    }

    @Test
    fun `TE-04 typing a location offers earlier locations, choosing one takes it and closes the list`() = withForm(FormTarget.New(), existing(location = "Besprechungsraum 2")) { model, _ ->
        model.setLocation("bes")
        advanceUntilIdle()
        assertEquals(listOf("Besprechungsraum 2"), model.state.value.locationSuggestions)
        model.chooseLocationSuggestion("Besprechungsraum 2")
        assertEquals("Besprechungsraum 2", model.state.value.location)
        assertTrue(model.state.value.locationSuggestions.isEmpty())
        assertEquals("Besprechungsraum 2", model.state.value.location)
    }

    @Test
    fun `TE-04 a blank location or leaving the field clears the suggestions`() = withForm(FormTarget.New(), existing(location = "Besprechungsraum 2")) { model, _ ->
        model.setLocation("b")
        advanceUntilIdle()
        assertEquals(1, model.state.value.locationSuggestions.size)
        model.dismissLocationSuggestions()
        assertTrue(model.state.value.locationSuggestions.isEmpty())
        model.setLocation("b")
        advanceUntilIdle()
        model.setLocation("")
        advanceUntilIdle()
        assertTrue(model.state.value.locationSuggestions.isEmpty())
    }

    @Test
    fun `TE-09 the form of a copy keeps an empty reminder list empty and is saved as a new event`() = withForm(
        FormTarget.New(),
        existing(),
    ) { _, platform ->
        val copy = platform.fieldsForDuplicate(EVENT_REF)!!.copy(reminders = emptyList())
        val model = FormModel(platform, backgroundScope, eventTime(), AppMessages(), FormTarget.New(prefill = copy, duplicate = true))
        advanceUntilIdle()
        assertTrue(model.state.value.reminders.isEmpty(), "no default reminder is added to a copy")
        assertEquals("seagreen", model.state.value.color)
        assertEquals(EventVisibility.BUSY, model.state.value.visibility)
        assertFalse(model.state.value.dirty, "an untouched copy is not a change")
        model.setAllDay(true)
        assertTrue(model.state.value.reminders.isEmpty(), "switching to all-day does not swap in a default reminder")
        model.save()
        advanceUntilIdle()
        assertEquals(1, platform.createdEvents.size)
    }
}
