package de.lulurobb.nckalender.servercheck

import de.lulurobb.nckalender.remote.avatar.AvatarAnswer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Offline: the a2c result line names kind, type and the 304 outcome only, never bytes, ETag or user id. */
class AvatarSummaryTest {

    private val image = DavResult.Ok<AvatarAnswer>(AvatarAnswer.Image(byteArrayOf(1, 2, 3), "image/png", "\"abc123\"", true))
    private val notModified = DavResult.Ok<AvatarAnswer>(AvatarAnswer.NotModified)

    @Test
    fun `an own picture with 304 on the second request`() {
        val text = AvatarSummary.describe(image, notModified)
        assertEquals("eigenes Bild, Typ image/png, 304 mit ETag ja", text)
        assertFalse(text.contains("abc123"))
        assertEquals("\"abc123\"", AvatarSummary.etagOf(image))
        assertTrue(AvatarSummary.hasEtag(image))
    }

    @Test
    fun `a second answer other than 304 or no second request says nein`() {
        val again = DavResult.Ok<AvatarAnswer>(AvatarAnswer.Image(byteArrayOf(1), "image/jpeg", null, true))
        assertEquals("eigenes Bild, Typ image/png, 304 mit ETag nein", AvatarSummary.describe(image, again))
        assertEquals("eigenes Bild, Typ image/png, 304 mit ETag nein", AvatarSummary.describe(image, null))
    }

    @Test
    fun `a generated picture has no type and a missing ETag allows no second request`() {
        val generated = DavResult.Ok<AvatarAnswer>(AvatarAnswer.Generated(null))
        assertEquals("erzeugt, Typ -, 304 mit ETag nein", AvatarSummary.describe(generated, null))
        assertFalse(AvatarSummary.hasEtag(generated))
        assertNull(AvatarSummary.etagOf(generated))
        assertTrue(AvatarSummary.hasEtag(DavResult.Ok(AvatarAnswer.Generated("W/\"x\""))))
    }

    @Test
    fun `no picture and a failure are told apart`() {
        val none = DavResult.Ok<AvatarAnswer>(AvatarAnswer.NotFound)
        assertEquals("keins, Typ -, 304 mit ETag nein", AvatarSummary.describe(none, null))
        assertTrue(AvatarSummary.reachable(none))
        val failed = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
        assertTrue(AvatarSummary.describe(failed, null).startsWith("Abruf fehlgeschlagen"))
        assertFalse(AvatarSummary.reachable(failed))
    }

    @Test
    fun `the image bytes never appear in the line`() {
        val text = AvatarSummary.describe(image, notModified)
        assertFalse(text.contains("[B"))
        assertFalse(text.contains("size="))
    }
}
