package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.form.DateTexts
import de.lulurobb.nckalender.ui.form.EVENT_REF
import de.lulurobb.nckalender.ui.form.XmlTextSource
import de.lulurobb.nckalender.ui.form.detailOf
import de.lulurobb.nckalender.ui.form.eventTime
import de.lulurobb.nckalender.ui.form.testPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-05, TE-06, TE-09, TE-10 in the detail: colour and visibility in the view, the "Mehr" actions and the text to share. */
@OptIn(ExperimentalCoroutinesApi::class)
class DetailComfortTest {

    private class Env(val platform: FakeAppPlatform, val messages: AppMessages, val effects: MutableList<DetailEffect>, val model: DetailModel)

    private fun withDetail(color: String? = "seagreen", visibility: EventVisibility = EventVisibility.BUSY, block: suspend TestScope.(Env) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val detail = detailOf().copy(color = color, visibility = visibility)
            val platform = testPlatform().apply { details.value = mapOf(detail.ref to detail) }
            val messages = AppMessages()
            val model = DetailModel(platform, backgroundScope, eventTime(), messages, EVENT_REF)
            val effects = mutableListOf<DetailEffect>()
            backgroundScope.launch { model.effects.toList(effects) }
            advanceUntilIdle()
            block(Env(platform, messages, effects, model))
        }

    @Test
    fun `TE-05 TE-06 the view carries the palette colour and the visibility`() = withDetail { env ->
        val view = requireNotNull(env.model.state.value.view)
        assertEquals(0xFF23824A.toInt(), view.eventColor)
        assertEquals(EventVisibility.BUSY, view.visibility)
    }

    @Test
    fun `TE-05 without an own colour the view has none`() = withDetail(color = null, visibility = EventVisibility.PUBLIC) { env ->
        assertNull(env.model.state.value.view?.eventColor)
    }

    @Test
    fun `TE-09 Duplizieren asks the platform for the copy and opens the form with it`() = withDetail { env ->
        env.model.onDuplicate()
        advanceUntilIdle()
        val effect = assertIs<DetailEffect.OpenDuplicate>(env.effects.single())
        assertEquals("Teamrunde", effect.fields.title)
        assertEquals("seagreen", effect.fields.color)
        assertEquals(EventVisibility.BUSY, effect.fields.visibility)
        assertTrue(env.platform.createdEvents.isEmpty(), "nothing is saved before the form")
    }

    @Test
    fun `TE-10 sharing as a file hands the ics text to the screen, as text asks the screen to build it`() = withDetail { env ->
        env.model.shareAsFile()
        env.model.shareAsText()
        advanceUntilIdle()
        val file = assertIs<DetailEffect.ShareFile>(env.effects[0])
        assertEquals("Teamrunde", file.title)
        assertTrue(file.ics.contains("BEGIN:VCALENDAR"))
        assertEquals(DetailEffect.ShareText, env.effects[1])
    }

    @Test
    fun `TE-10 sharing an event that is gone says so`() = withDetail { env ->
        env.platform.details.value = emptyMap()
        advanceUntilIdle()
        env.model.shareAsFile()
        env.model.onDuplicate()
        advanceUntilIdle()
        assertTrue(env.effects.isEmpty())
    }

    @Test
    fun `TE-10 a share that cannot be started shows the snackbar and not a system toast`() = withDetail { env ->
        env.model.onShareFailed()
        assertEquals(UiMessage.ShareFailed, env.messages.slot.value?.message)
    }

    @Test
    fun `TE-10 the text to share has title, date and time, location and description`() = withDetail { env ->
        val source = XmlTextSource()
        val view = requireNotNull(env.model.state.value.view)
        val text = ShareText.build(view, DetailTexts(source, DateTexts(source)), source)
        assertEquals("Teamrunde\nDonnerstag, 10. Dezember 2026, 14:00 - 15:00\nOrt: Beispielstraße 1\n\nWochenplanung", text)
        val plain = ShareText.build(view.copy(location = null, description = null, title = "X"), DetailTexts(source, DateTexts(source)), source)
        assertEquals("X\nDonnerstag, 10. Dezember 2026, 14:00 - 15:00", plain)
    }

    @Test
    fun `TE-10 the file name keeps letters and digits and ends with ics`() {
        assertEquals("Teamrunde_Q4.ics", EventShare.fileName("Teamrunde: Q4"))
        assertEquals("Termin.ics", EventShare.fileName("  ///  "))
        assertEquals("Zähne_putzen.ics", EventShare.fileName("Zähne putzen"))
        assertEquals(40 + ".ics".length, EventShare.fileName("a".repeat(100)).length)
    }
}
