package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.ui.common.UiMessage
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppMessagesTest {

    @Test
    fun `there is no message at first`() {
        assertNull(AppMessages().message.value)
    }

    @Test
    fun `a posted message is shown`() {
        val messages = AppMessages()
        messages.post(UiMessage.EventCreated)
        assertEquals(UiMessage.EventCreated, messages.message.value)
    }

    @Test
    fun `a new message replaces the current one`() {
        val messages = AppMessages()
        messages.post(UiMessage.EventCreated)
        messages.post(UiMessage.Synced)
        assertEquals(UiMessage.Synced, messages.message.value)
    }

    @Test
    fun `dismiss removes the message`() {
        val messages = AppMessages()
        messages.post(UiMessage.Synced)
        messages.dismiss()
        assertNull(messages.message.value)
    }

    @Test
    fun `the timeout of an old message does not remove a newer one`() {
        val messages = AppMessages()
        val first = UiMessage.EventChanged(UndoToken(1))
        messages.post(first)
        messages.post(UiMessage.Synced)
        messages.dismiss(first)
        assertEquals(UiMessage.Synced, messages.message.value)
        messages.dismiss(UiMessage.Synced)
        assertNull(messages.message.value)
    }
}
