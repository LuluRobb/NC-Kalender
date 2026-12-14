package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.ocs.ServerTheming
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Offline: the a2b result line names presence and validity only, never the color value. */
class ThemeSummaryTest {

    @Test
    fun `a valid color is reported as present without its value`() {
        val text = ThemeSummary.describe(DavResult.Ok(ServerTheming(0xFF00679E.toInt())))
        assertEquals(ThemeSummary.PRESENT, text)
        assertFalse(text.contains("00679E", ignoreCase = true))
        assertFalse(text.contains("#"))
    }

    @Test
    fun `a block without a valid color and a missing block are told apart`() {
        assertEquals(ThemeSummary.NO_COLOR, ThemeSummary.describe(DavResult.Ok(ServerTheming(null))))
        assertEquals(ThemeSummary.NO_BLOCK, ThemeSummary.describe(DavResult.Ok(null)))
    }

    @Test
    fun `a failure is named by class and is not reachable`() {
        val failed = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
        assertTrue(ThemeSummary.describe(failed).startsWith("Abruf fehlgeschlagen"))
        assertFalse(ThemeSummary.reachable(failed))
        assertTrue(ThemeSummary.reachable(DavResult.Ok(null)))
    }
}
