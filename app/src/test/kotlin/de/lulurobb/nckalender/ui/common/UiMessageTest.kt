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

    @Test
    fun `the snackbar stays at least as long as the system recommends`() {
        assertEquals(4_000, snackbarTimeoutMillis(4_000, 0))
        assertEquals(4_000, snackbarTimeoutMillis(4_000, 2_000))
        assertEquals(12_000, snackbarTimeoutMillis(4_000, 12_000))
        assertEquals(8_000, snackbarTimeoutMillis(UiMessage.UNDO_MILLIS, 5_000))
    }
}
