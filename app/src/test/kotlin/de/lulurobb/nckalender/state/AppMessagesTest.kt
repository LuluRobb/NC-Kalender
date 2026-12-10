package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.ui.common.UiMessage
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun `an equal message posted again is a new slot`() {
        val messages = AppMessages()
        messages.post(UiMessage.Synced)
        val first = messages.slot.value!!
        messages.post(UiMessage.Synced)
        val second = messages.slot.value!!
        assertNotEquals(first, second)
        assertEquals(first.message, second.message)
        assertTrue(second.sequence > first.sequence)
        // The timeout of the first slot must not remove the second one.
        messages.dismiss(first)
        assertEquals(second, messages.slot.value)
    }

    @Test
    fun `a slot is claimed exactly once`() {
        val messages = AppMessages()
        messages.post(UiMessage.EventChanged(UndoToken(1)))
        val slot = messages.slot.value!!
        assertTrue(messages.consume(slot))
        assertFalse(messages.consume(slot))
        assertNull(messages.slot.value)
        assertNull(messages.message.value)
    }

    @Test
    fun `a replaced slot cannot be claimed`() {
        val messages = AppMessages()
        messages.post(UiMessage.Synced)
        val old = messages.slot.value!!
        messages.post(UiMessage.EventCreated)
        assertFalse(messages.consume(old))
        assertEquals(UiMessage.EventCreated, messages.message.value)
    }
}
