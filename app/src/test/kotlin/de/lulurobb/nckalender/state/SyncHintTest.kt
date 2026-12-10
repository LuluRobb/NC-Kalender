package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.sync.SyncOverview
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The ranking of the sync hint (SY-09, 7.10). */
class SyncHintTest {

    private val now = TEST_NOW
    private val idle: SyncOverview = FakeAppPlatform.IDLE_OVERVIEW

    @Test
    fun `nothing to report gives no hint`() {
        assertNull(syncHint(idle, now))
    }

    @Test
    fun `a rejected login comes first`() {
        val overview = idle.copy(authInvalid = true, conflictCount = 2, offline = true, pendingCount = 3)
        assertEquals(SyncHint.AuthRejected, syncHint(overview, now))
    }

    @Test
    fun `a conflict comes before offline and waiting changes`() {
        val overview = idle.copy(conflictCount = 1, offline = true, pendingCount = 3)
        assertEquals(SyncHint.Conflict, syncHint(overview, now))
    }

    @Test
    fun `offline shows the number of waiting changes`() {
        assertEquals(SyncHint.Offline(0), syncHint(idle.copy(offline = true), now))
        assertEquals(SyncHint.Offline(3), syncHint(idle.copy(offline = true, pendingCount = 3), now))
    }

    @Test
    fun `waiting changes show only after 60 seconds`() {
        assertNull(syncHint(FakeAppPlatform.overviewWaiting(now, seconds = 59), now))
        assertNull(syncHint(FakeAppPlatform.overviewWaiting(now, seconds = 60), now))
        assertEquals(SyncHint.Waiting(2), syncHint(FakeAppPlatform.overviewWaiting(now, seconds = 61, pending = 2), now))
    }

    @Test
    fun `a failed upload shows the waiting changes at once`() {
        assertEquals(SyncHint.Waiting(1), syncHint(idle.copy(pendingCount = 1, lastUploadFailed = true), now))
    }

    @Test
    fun `waiting without a known age and without a failure shows nothing`() {
        assertNull(syncHint(idle.copy(pendingCount = 1, oldestPendingAt = null), now))
    }

    @Test
    fun `rejected objects are no hint`() {
        assertNull(syncHint(idle.copy(rejectedCount = 2), now))
    }

    @Test
    fun `only the warnings are warning coloured`() {
        assertTrue(SyncHint.AuthRejected.isWarning)
        assertTrue(SyncHint.Conflict.isWarning)
        assertFalse(SyncHint.Offline(1).isWarning)
        assertFalse(SyncHint.Waiting(1).isWarning)
    }
}
