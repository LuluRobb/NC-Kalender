package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FormSessionId
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.ui.form.EVENT_REF
import de.lulurobb.nckalender.ui.form.FormTarget
import de.lulurobb.nckalender.ui.form.OWN
import de.lulurobb.nckalender.ui.form.SHARED
import de.lulurobb.nckalender.ui.form.TEST_CALENDARS
import de.lulurobb.nckalender.ui.form.detailOf
import de.lulurobb.nckalender.ui.form.eventTime
import de.lulurobb.nckalender.ui.form.testPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EventScreensTest {

    private class Env(val controller: AppController, val screens: EventScreens, val platform: de.lulurobb.nckalender.state.FakeAppPlatform) {
        val route: AppRoute get() = controller.state.value.route
    }

    private fun withScreens(
        onResolveConflict: ((de.lulurobb.nckalender.model.OccurrenceRef) -> Unit)? = null,
        block: suspend TestScope.(Env) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform().apply {
            account.value = TEST_ACCOUNT
            details.value = mapOf(EVENT_REF to detailOf())
        }
        val controller = AppController(platform, backgroundScope, eventTime())
        val screens = EventScreens(controller, backgroundScope, eventTime(), onResolveConflict)
        advanceUntilIdle()
        block(Env(controller, screens, platform))
    }

    private fun topSession(env: Env): FormSessionId = (env.controller.state.value.stack.last() as InAppScreen.Form).session

    @Test
    fun `a new form is a session on the stack with its own model`() = withScreens { env ->
        env.screens.openNewForm(LocalDateTime.of(2026, 12, 11, 8, 0), null, allDay = false)
        val route = assertIs<AppRoute.Form>(env.route)
        val model = env.screens.formModel(route.session)
        assertEquals(FormTarget.New(LocalDateTime.of(2026, 12, 11, 8, 0), null, false), model.target)
        assertTrue(model.state.value.loaded)
        assertSame(model, env.screens.formModel(route.session))
    }

    @Test
    fun `an edit form carries the event and the scope`() = withScreens { env ->
        env.screens.openForm(EVENT_REF, SeriesScope.THIS)
        val model = env.screens.formModel(topSession(env))
        assertEquals(FormTarget.Edit(EVENT_REF, SeriesScope.THIS), model.target)
    }

    @Test
    fun `the recurrence screen edits the model of the form below it`() = withScreens { env ->
        env.screens.openNewForm()
        val form = env.screens.formModel(topSession(env))
        env.screens.openRecurrence()
        assertEquals(AppRoute.Recurrence, env.route)
        assertSame(form, env.screens.currentForm())
        form.recurrence.setFrequency(Frequency.DAILY)
        env.screens.back()
        assertIs<AppRoute.Form>(env.route)
        assertEquals(Frequency.DAILY, form.state.value.recurrence.frequency)
    }

    @Test
    fun `TE-03 the map screen opens from the form with its text and back returns to the unchanged form`() = withScreens { env ->
        env.screens.openNewForm()
        val form = env.screens.formModel(topSession(env))
        form.setLocation("Rathausplatz 1")
        form.setTitle("x")
        env.screens.setFormDirty(form.state.value.dirty)
        assertEquals(1, env.screens.sessionCount)
        env.screens.openLocationPicker()
        assertEquals(AppRoute.LocationPicker, env.route)
        assertTrue(env.screens.handles(env.route))
        assertEquals(2, env.screens.sessionCount)
        assertEquals("Rathausplatz 1", env.screens.pickerModel()?.state?.value?.query)
        assertSame(env.screens.pickerModel(), env.screens.pickerModel())
        env.screens.back()
        assertNull(env.screens.pickerModel())
        assertIs<AppRoute.Form>(env.route)
        assertTrue(env.controller.state.value.formDirty)
        assertEquals("Rathausplatz 1", form.state.value.location)
        assertEquals(1, env.screens.sessionCount)
        assertNull(env.controller.state.value.dialog)
    }

    @Test
    fun `TE-03 applying a picked place replaces the location of the form and returns`() = withScreens { env ->
        env.screens.openNewForm()
        val form = env.screens.formModel(topSession(env))
        form.setLocation("Rathaus")
        env.screens.openLocationPicker()
        // What the route does on "Übernehmen".
        env.screens.currentForm()?.applyPickedLocation("Marktplatz 3, 12345 Musterstadt")
        env.screens.back()
        assertIs<AppRoute.Form>(env.route)
        assertEquals("Marktplatz 3, 12345 Musterstadt", form.state.value.location)
        assertTrue(form.state.value.dirty)
        assertEquals(1, env.screens.sessionCount)
    }

    @Test
    fun `TE-03 a second visit gets a new picker model with the current text`() = withScreens { env ->
        env.screens.openNewForm()
        val form = env.screens.formModel(topSession(env))
        env.screens.openLocationPicker()
        val first = env.screens.pickerModel()
        env.screens.back()
        form.setLocation("Bahnhof")
        env.screens.openLocationPicker()
        assertNotSame(first, env.screens.pickerModel())
        assertEquals("Bahnhof", env.screens.pickerModel()?.state?.value?.query)
    }

    @Test
    fun `TE-03 without a session there is no picker model and none is made while a screen is drawn`() = withScreens { env ->
        assertNull(env.screens.pickerModel())
        env.screens.openNewForm()
        assertNull(env.screens.pickerModel())
        assertEquals(1, env.screens.sessionCount)
        env.screens.openLocationPicker()
        val model = assertNotNull(env.screens.pickerModel())
        env.screens.back()
        // The screen is gone: asking again (as a drawing exit animation would) makes nothing new.
        assertNull(env.screens.pickerModel())
        assertNull(env.screens.pickerModel())
        assertEquals(1, env.screens.sessionCount)
        assertNotNull(model)
    }

    @Test
    fun `TE-03 a second tap on apply or back does not remove the form below`() = withScreens { env ->
        env.screens.openNewForm()
        env.screens.openLocationPicker()
        env.screens.backFrom(InAppScreen.LocationPicker)
        assertIs<AppRoute.Form>(env.route)
        // The exit animation of the map screen still reacts to a tap: it must not close the form.
        env.screens.backFrom(InAppScreen.LocationPicker)
        env.screens.backFrom(InAppScreen.LocationPicker)
        assertIs<AppRoute.Form>(env.route)
        assertEquals(1, env.screens.sessionCount)
    }

    @Test
    fun `TE-03 a second tap on back of the recurrence screen does not remove the form below`() = withScreens { env ->
        env.screens.openNewForm()
        env.screens.openRecurrence()
        env.screens.backFrom(InAppScreen.Recurrence)
        env.screens.backFrom(InAppScreen.Recurrence)
        assertIs<AppRoute.Form>(env.route)
    }

    @Test
    fun `TE-03 the start search runs once, only after the map screen is on the stack`() = withScreens { env ->
        env.platform.places = listOf(
            de.lulurobb.nckalender.model.place.PlaceHit("Rathaus, Musterstadt", "Rathaus", de.lulurobb.nckalender.model.place.GeoPoint(49.0, 8.0), null),
        )
        env.screens.openNewForm()
        env.screens.formModel(topSession(env)).setLocation("Rathausplatz 1")
        assertTrue(env.platform.placeQueries.isEmpty())
        env.screens.openLocationPicker()
        assertEquals(listOf("Rathausplatz 1"), env.platform.placeQueries)
        env.screens.back()
        env.screens.pickerModel()
        assertEquals(1, env.platform.placeQueries.size)
    }

    @Test
    fun `TE-03 the map screen does not open without a form on top`() = withScreens { env ->
        env.screens.openLocationPicker()
        assertIs<AppRoute.Main>(env.route)
        assertEquals(0, env.screens.sessionCount)
        env.screens.openDetail(EVENT_REF)
        env.screens.openLocationPicker()
        assertEquals(AppRoute.Detail(EVENT_REF), env.route)
        env.screens.back()
        // Above the recurrence screen the form is not on top either.
        env.screens.openNewForm()
        env.screens.openRecurrence()
        env.screens.openLocationPicker()
        assertEquals(AppRoute.Recurrence, env.route)
        assertEquals(1, env.screens.sessionCount)
    }

    @Test
    fun `TE-03 a form that is discarded under the map screen takes the picker with it`() = withScreens { env ->
        env.screens.openNewForm()
        env.screens.openLocationPicker()
        assertEquals(2, env.screens.sessionCount)
        env.controller.popScreen()
        env.controller.popScreen()
        assertIs<AppRoute.Main>(env.route)
        assertEquals(0, env.screens.sessionCount)
    }

    @Test
    fun `a form that leaves the stack ends its model`() = withScreens { env ->
        env.screens.openNewForm()
        val first = env.screens.formModel(topSession(env))
        env.screens.formDone()
        assertIs<AppRoute.Main>(env.route)
        val calendarsBefore = first.state.value.calendars
        env.platform.calendars.value = TEST_CALENDARS.filter { it.id == SHARED }
        // The model's flows ended with its screen: it no longer follows the platform.
        assertEquals(calendarsBefore, first.state.value.calendars)
        env.screens.openNewForm()
        assertNotSame(first, env.screens.formModel(topSession(env)))
        assertEquals(listOf(SHARED), env.screens.formModel(topSession(env)).state.value.calendars.map { it.id })
    }

    @Test
    fun `a session this object does not know gets a new event`() = withScreens { env ->
        env.controller.openForm(FormSessionId(77))
        val model = env.screens.formModel(FormSessionId(77))
        assertTrue(model.state.value.isNew)
        assertTrue(env.screens.handles(env.route))
    }

    @Test
    fun `the form reports changes and the close cross asks before it discards`() = withScreens { env ->
        env.screens.openNewForm()
        val model = env.screens.formModel(topSession(env))
        model.setTitle("x")
        env.screens.setFormDirty(model.state.value.dirty)
        env.screens.closeForm()
        assertNotNull(env.controller.state.value.dialog)
        assertIs<AppRoute.Form>(env.route)
        env.controller.cancelDialog()
        model.setTitle("")
        env.screens.setFormDirty(model.state.value.dirty)
        env.screens.closeForm()
        assertIs<AppRoute.Main>(env.route)
    }

    @Test
    fun `the detail routes are handled and others are not`() = withScreens { env ->
        assertFalse(env.screens.handles(env.route))
        env.screens.openDetail(EVENT_REF)
        assertEquals(AppRoute.Detail(EVENT_REF), env.route)
        assertTrue(env.screens.handles(env.route))
        env.screens.back()
        env.controller.openLicenses()
        assertFalse(env.screens.handles(env.route))
    }

    @Test
    fun `the sync details leave the detail screen for the settings`() = withScreens { env ->
        env.screens.openDetail(EVENT_REF)
        env.screens.openSyncDetails()
        assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.SYNC), env.route)
    }

    @Test
    fun `a conflict goes to the conflict handler or else to the sync details`() {
        val resolved = mutableListOf<de.lulurobb.nckalender.model.OccurrenceRef>()
        withScreens(onResolveConflict = { resolved += it }) { env ->
            env.screens.openDetail(EVENT_REF)
            env.screens.resolveConflict(EVENT_REF)
            assertEquals(listOf(EVENT_REF), resolved)
            assertEquals(AppRoute.Detail(EVENT_REF), env.route)
        }
        withScreens { env ->
            env.screens.openDetail(EVENT_REF)
            env.screens.resolveConflict(EVENT_REF)
            assertEquals(AppRoute.Main(MainTab.SETTINGS, SettingsPage.SYNC), env.route)
        }
    }

    @Test
    fun `a detail model survives while its entry is on the stack, also under a form`() = withScreens { env ->
        env.screens.openDetail(EVENT_REF)
        val model = env.screens.detailModel(EVENT_REF)
        // A "rotation" asks again for the model of the same entry: it is the same one, with its state.
        assertSame(model, env.screens.detailModel(EVENT_REF))
        env.screens.openForm(EVENT_REF, SeriesScope.ALL)
        assertSame(model, env.screens.detailModel(EVENT_REF))
        assertNotNull(model.state.value.view)
    }

    @Test
    fun `a dialog answer after a rotation reaches the same model and a delete keeps its snackbar`() = withScreens { env ->
        env.screens.openDetail(EVENT_REF)
        val before = env.screens.detailModel(EVENT_REF)
        val after = env.screens.detailModel(EVENT_REF)
        after.delete(SeriesScope.ALL)
        assertSame(before, after)
        assertEquals(listOf(EVENT_REF to SeriesScope.ALL), env.platform.deletedEvents)
        assertIs<de.lulurobb.nckalender.ui.common.UiMessage.EventDeleted>(env.controller.messages.message.value)
    }

    @Test
    fun `a detail model ends when its entry leaves the stack`() = withScreens { env ->
        env.screens.openDetail(EVENT_REF)
        val first = env.screens.detailModel(EVENT_REF)
        env.screens.back()
        env.platform.details.value = emptyMap()
        // Cancelled with its entry: it no longer follows the platform.
        assertNotNull(first.state.value.view)
        env.screens.openDetail(EVENT_REF)
        assertNotSame(first, env.screens.detailModel(EVENT_REF))
    }

    @Test
    fun `a push the controller refuses leaves no form session behind`() = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform()
        val controller = AppController(platform, backgroundScope, eventTime())
        val screens = EventScreens(controller, backgroundScope, eventTime())
        advanceUntilIdle()
        // No account: the setup screens show and a push is refused.
        screens.openNewForm()
        assertTrue(controller.state.value.stack.isEmpty())
        assertEquals(0, screens.sessionCount)
        platform.account.value = TEST_ACCOUNT
        advanceUntilIdle()
        screens.openNewForm()
        assertEquals(1, screens.sessionCount)
        assertIs<InAppScreen.Form>(controller.state.value.stack.single())
    }

    @Test
    fun `session ids are never reused while one is on the stack`() = withScreens { env ->
        env.controller.openForm(FormSessionId(1))
        env.screens.formModel(FormSessionId(1))
        env.screens.openNewForm()
        val ids = env.controller.state.value.stack.filterIsInstance<InAppScreen.Form>().map { it.session.value }
        assertEquals(2, ids.distinct().size)
    }

    @Test
    fun `the model of a form for an own calendar offers it`() = withScreens { env ->
        env.screens.openNewForm()
        assertEquals(OWN, env.screens.formModel(topSession(env)).state.value.calendarId)
        assertNull(env.controller.state.value.dialog)
    }
}
