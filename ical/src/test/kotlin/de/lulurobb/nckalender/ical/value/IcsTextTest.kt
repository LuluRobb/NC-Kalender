package de.lulurobb.nckalender.ical.value

import kotlin.test.Test
import kotlin.test.assertEquals

class IcsTextTest {

    @Test
    fun `special characters are escaped`() {
        assertEquals("a\\\\b\\;c\\,d\\ne", IcsText.escape("a\\b;c,d\ne"))
    }

    @Test
    fun `every line break form becomes backslash n`() {
        assertEquals("a\\nb\\nc\\nd", IcsText.escape("a\nb\r\nc\rd"))
    }

    @Test
    fun `escaped text is read back`() {
        assertEquals("a\\b;c,d\ne", IcsText.unescape("a\\\\b\\;c\\,d\\ne"))
        assertEquals("x\ny", IcsText.unescape("x\\Ny"))
    }

    @Test
    fun `an unknown escape is kept as written`() {
        assertEquals("C:\\temp", IcsText.unescape("C:\\temp"))
        assertEquals("end\\", IcsText.unescape("end\\"))
        assertEquals("quote \\\" here", IcsText.unescape("quote \\\" here"))
    }

    @Test
    fun `escape and unescape round trip for text with umlauts and symbols`() {
        val text = "Müller, Größe; 100 % \\o/\nZeile 2 mit 😀 und \"Anführungszeichen\""
        assertEquals(text, IcsText.unescape(IcsText.escape(text)))
    }

    @Test
    fun `text without special characters is not changed`() {
        assertEquals("plain text", IcsText.escape("plain text"))
        assertEquals("plain text", IcsText.unescape("plain text"))
        assertEquals("", IcsText.escape(""))
    }

    @Test
    fun `value lists split at unescaped commas only`() {
        assertEquals(listOf("Work", "Planning, Q4", "Review"), IcsText.splitList("Work,Planning\\, Q4,Review"))
        assertEquals(emptyList(), IcsText.splitList(""))
        assertEquals(listOf("a", ""), IcsText.splitList("a,"))
        assertEquals("Work,Planning\\, Q4", IcsText.joinList(listOf("Work", "Planning, Q4")))
    }
}
