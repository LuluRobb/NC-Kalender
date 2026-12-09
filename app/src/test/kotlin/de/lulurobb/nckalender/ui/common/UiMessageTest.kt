package de.lulurobb.nckalender.ui.common

import de.lulurobb.nckalender.model.event.ChangeRejection
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class UiMessageTest {

    @Test
    fun `plain messages stay 4 seconds and have no action`() {
        val plain = listOf(
            UiMessage.EventCreated, UiMessage.EventCreatedInHiddenCalendar, UiMessage.UndoDone, UiMessage.Synced,
            UiMessage.ServerUnreachable, UiMessage.ChangeRejected(ChangeRejection.NOT_FOUND), UiMessage.Imported(1, 0),
        )
        for (message in plain) {
            assertFalse(message.hasAction, message.toString())
            assertEquals(UiMessage.PLAIN_MILLIS, message.durationMillis, message.toString())
        }
    }
}
