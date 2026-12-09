package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeAnnouncerTest {

    private fun notice(
        id: Long,
        kind: NoticeKind = NoticeKind.OBJECT_REJECTED,
        shown: Boolean = false,
        acknowledged: Boolean = false,
        ageSeconds: Long = 0,
    ) = Notice(
        id = id,
        kind = kind,
        calendarName = "Persönlich",
        eventTitle = "Teamrunde",
        count = 1,
        createdAt = TEST_NOW.minus(Duration.ofSeconds(ageSeconds)),
        snackbarShown = shown,
        acknowledged = acknowledged,
    )

    /** Removes the current snackbar and lets the announcer run before the test goes on. */
    private suspend fun TestScope.dismissCurrent(messages: AppMessages) {
        messages.dismiss(messages.slot.value!!)
        runCurrent()
    }

    private fun withAnnouncer(block: suspend TestScope.(FakeAppPlatform, AppMessages) -> Unit) = runTest {
        val platform = FakeAppPlatform(testTime())
        val messages = AppMessages()
        backgroundScope.launch { NoticeAnnouncer(platform, messages).run() }
        runCurrent()
        block(platform, messages)
    }

    @Test
    fun `a new notice appears once as a snackbar and is marked as shown`() = withAnnouncer { platform, messages ->
        val note = notice(1)
        platform.notices.value = listOf(note)
        runCurrent()

        assertEquals(UiMessage.SyncNotice(note), messages.message.value)
        assertTrue(platform.notices.value.single().snackbarShown)
        assertFalse(platform.notices.value.single().acknowledged, "it stays in the sync details until acknowledged")
    }

    @Test
    fun `a notice is not shown again after the snackbar left`() = withAnnouncer { platform, messages ->
        platform.notices.value = listOf(notice(1))
        runCurrent()
        dismissCurrent(messages)

        // Any later change of the list (a second notice, an acknowledgement) must not bring the first one back.
        platform.notices.value = platform.notices.value + notice(2, ageSeconds = -10)
        runCurrent()
        assertEquals(2L, (messages.message.value as UiMessage.SyncNotice).notice.id)
        dismissCurrent(messages)
        platform.acknowledgeNotice(1)
        runCurrent()

        assertNull(messages.message.value)
    }

    @Test
    fun `a notice that was shown before is not shown at all`() = withAnnouncer { platform, messages ->
        platform.notices.value = listOf(notice(1, shown = true))
        runCurrent()
        assertNull(messages.message.value)
    }

    @Test
    fun `an acknowledged notice is not shown`() = withAnnouncer { platform, messages ->
        platform.notices.value = listOf(notice(1, acknowledged = true))
        runCurrent()
        assertNull(messages.message.value)
    }

    @Test
    fun `a second announcer after a restart does not show a notice again`() = runTest {
        val platform = FakeAppPlatform(testTime())
        platform.notices.value = listOf(notice(1))
        val first = AppMessages()
        val job = backgroundScope.launch { NoticeAnnouncer(platform, first).run() }
        runCurrent()
        assertEquals(1L, first.slot.value?.sequence)
        job.cancel()

        val second = AppMessages()
        backgroundScope.launch { NoticeAnnouncer(platform, second).run() }
        runCurrent()

        assertNull(second.message.value)
    }

    @Test
    fun `several notices come one after another, oldest first, never replacing each other`() = withAnnouncer { platform, messages ->
        platform.notices.value = listOf(notice(2, ageSeconds = 10), notice(1, ageSeconds = 60), notice(3, ageSeconds = 5))
        runCurrent()

        assertEquals(1L, (messages.message.value as UiMessage.SyncNotice).notice.id)
        assertEquals(listOf(1L), platform.notices.value.filter { it.snackbarShown }.map { it.id })

        dismissCurrent(messages)
        assertEquals(2L, (messages.message.value as UiMessage.SyncNotice).notice.id)

        dismissCurrent(messages)
        assertEquals(3L, (messages.message.value as UiMessage.SyncNotice).notice.id)

        dismissCurrent(messages)
        assertNull(messages.message.value)
        assertTrue(platform.notices.value.all { it.snackbarShown })
    }

    @Test
    fun `a running undo snackbar is not replaced by a notice`() = withAnnouncer { platform, messages ->
        val undo = UiMessage.EventDeleted(de.lulurobb.nckalender.model.event.UndoToken(7))
        messages.post(undo)

        platform.notices.value = listOf(notice(1))
        runCurrent()

        assertEquals(undo, messages.message.value)
        assertFalse(platform.notices.value.single().snackbarShown, "still waiting")

        dismissCurrent(messages)
        assertEquals(UiMessage.SyncNotice(notice(1)), messages.message.value)
        assertTrue(platform.notices.value.single().snackbarShown)
    }

    @Test
    fun `pending notices are the ones without snackbar and acknowledgement, oldest first`() {
        val list = listOf(
            notice(1, ageSeconds = 5),
            notice(2, shown = true),
            notice(3, acknowledged = true),
            notice(4, ageSeconds = 50),
        )
        assertEquals(listOf(4L, 1L), pendingNotices(list).map { it.id })
    }

    @Test
    fun `each kind of notice becomes a message`() = withAnnouncer { platform, messages ->
        val kinds = NoticeKind.entries
        platform.notices.value = kinds.mapIndexed { index, kind -> notice(index + 1L, kind, ageSeconds = 100L - index) }
        runCurrent()
        val seen = mutableListOf<NoticeKind>()
        repeat(kinds.size) {
            seen += (messages.message.value as UiMessage.SyncNotice).notice.kind
            dismissCurrent(messages)
        }
        assertEquals(kinds.toList(), seen.toList())
    }
}
