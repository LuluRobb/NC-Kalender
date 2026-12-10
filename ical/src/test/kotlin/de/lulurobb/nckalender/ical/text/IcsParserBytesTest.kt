package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.withCrlf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Byte level parsing (TE-13): unfolding happens on bytes, every logical line is decoded on its own, so one
 * damaged line cannot turn the rest of the file into mojibake.
 */
class IcsParserBytesTest {

    private fun bytesOf(vararg parts: Any): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (part in parts) {
            when (part) {
                is String -> out.write(part.toByteArray(Charsets.UTF_8))
                is Int -> out.write(part)
                else -> error("unsupported part")
            }
        }
        return out.toByteArray()
    }

    private fun calendarBytes(vararg parts: Any): ByteArray =
        bytesOf("BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:one\r\n", *parts, "END:VEVENT\r\nEND:VCALENDAR\r\n")

    private fun summaryOf(document: IcsDocument): String = document.events.single().property("SUMMARY")!!.text()

    @Test
    fun `a fold inside a 2-byte character is repaired`() {
        // "Mueller" with u-umlaut = C3 BC, split between the two bytes.
        val bytes = calendarBytes("SUMMARY:M", 0xC3, "\r\n ", 0xBC, "ller\r\nLOCATION:Café\r\n")
        val doc = IcsParser.parse(bytes)
        assertEquals("Müller", summaryOf(doc))
        // The other property keeps its original lines, the repaired one is written correctly.
        assertFalse(doc.events.single().property("SUMMARY")!!.isOriginal)
        assertTrue(doc.events.single().property("LOCATION")!!.isOriginal)
        assertEquals(
            "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:one\r\nSUMMARY:Müller\r\nLOCATION:Café\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n",
            IcsWriter.write(doc),
        )
    }

    @Test
    fun `a fold inside a 3-byte character is repaired at both positions`() {
        // The euro sign is E2 82 AC.
        for (split in 1..2) {
            val euro = intArrayOf(0xE2, 0x82, 0xAC)
            val parts = ArrayList<Any>()
            parts.add("SUMMARY:Price ")
            euro.take(split).forEach { parts.add(it) }
            parts.add("\r\n ")
            euro.drop(split).forEach { parts.add(it) }
            parts.add(" 5\r\n")
            val doc = IcsParser.parse(calendarBytes(*parts.toTypedArray()))
            assertEquals("Price € 5", summaryOf(doc), "split after $split")
        }
    }

    @Test
    fun `a fold inside a 4-byte character is repaired at all positions`() {
        // U+1F600 is F0 9F 98 80.
        for (split in 1..3) {
            val smiley = intArrayOf(0xF0, 0x9F, 0x98, 0x80)
            val parts = ArrayList<Any>()
            parts.add("SUMMARY:Party ")
            smiley.take(split).forEach { parts.add(it) }
            parts.add("\r\n ")
            smiley.drop(split).forEach { parts.add(it) }
            parts.add("\r\n")
            val doc = IcsParser.parse(calendarBytes(*parts.toTypedArray()))
            assertEquals("Party 😀", summaryOf(doc), "split after $split")
        }
    }

    @Test
    fun `a repaired property is written with valid folding`() {
        val long = "x".repeat(60) + "ü".repeat(30)
        val bytes = calendarBytes("SUMMARY:", "x".repeat(60), 0xC3, "\r\n ", 0xBC, "ü".repeat(29), "\r\n")
        val written = IcsWriter.writeBytes(IcsParser.parse(bytes))
        val text = String(written, Charsets.UTF_8)
        assertEquals(long, IcsParser.parse(text).events.single().property("SUMMARY")!!.value)
        // Every physical line is valid UTF-8 on its own and at most 75 octets.
        for (line in text.removeSuffix("\r\n").split("\r\n")) assertTrue(line.toByteArray(Charsets.UTF_8).size <= 75)
    }

    @Test
    fun `a single windows-1252 byte does not damage the other properties`() {
        for ((byte, expected) in listOf(0x96 to "–", 0x80 to "€")) {
            val bytes = calendarBytes("SUMMARY:Jan ", byte, " Feb\r\nLOCATION:Müller-Straße\r\nDESCRIPTION:Größe\r\n")
            val doc = IcsParser.parse(bytes)
            val event = doc.events.single()
            assertEquals("Jan $expected Feb", summaryOf(doc))
            assertEquals("Müller-Straße", event.property("LOCATION")!!.value)
            assertEquals("Größe", event.property("DESCRIPTION")!!.value)
            assertFalse(event.property("SUMMARY")!!.isOriginal)
            assertTrue(event.property("LOCATION")!!.isOriginal)
            // The written text is valid UTF-8 with the correct characters.
            val rewritten = IcsParser.parse(IcsWriter.writeBytes(doc))
            assertEquals("Jan $expected Feb", summaryOf(rewritten))
            assertEquals("Müller-Straße", rewritten.events.single().property("LOCATION")!!.value)
        }
    }

    @Test
    fun `a file in ISO-8859-1 is read line by line`() {
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:one\r\nSUMMARY:Grüße\r\nLOCATION:Köln\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val doc = IcsParser.parse(text.toByteArray(Charsets.ISO_8859_1))
        assertEquals("Grüße", summaryOf(doc))
        assertEquals("Köln", doc.events.single().property("LOCATION")!!.value)
        assertEquals(text, IcsWriter.write(doc))
    }

    @Test
    fun `undefined windows-1252 bytes keep their ISO-8859-1 meaning`() {
        val doc = IcsParser.parse(calendarBytes("SUMMARY:a", 0x81, "b\r\n"))
        assertEquals("a\u0081b", summaryOf(doc))
    }

    @Test
    fun `a byte order mark is removed from bytes`() {
        val doc = IcsParser.parse(bytesOf(0xEF, 0xBB, 0xBF, "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nSUMMARY:x\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"))
        assertEquals("x", summaryOf(doc))
        assertTrue(IcsWriter.writeBytes(doc)[0] == 'B'.code.toByte())
    }

    @Test
    fun `every fixture round trips from real CRLF bytes`() {
        for (name in IcsFixtures.names()) {
            val expected = IcsFixtures.read(name).withCrlf().toByteArray(Charsets.UTF_8)
            val written = IcsWriter.writeBytes(IcsParser.parse(expected))
            assertEquals(expected.toList(), written.toList(), name)
        }
    }

    @Test
    fun `every fixture round trips from LF and CR only bytes`() {
        for (name in IcsFixtures.names()) {
            val lf = IcsFixtures.read(name)
            val expected = lf.withCrlf().toByteArray(Charsets.UTF_8).toList()
            assertEquals(expected, IcsWriter.writeBytes(IcsParser.parse(lf.toByteArray(Charsets.UTF_8))).toList(), "$name LF")
            assertEquals(expected, IcsWriter.writeBytes(IcsParser.parse(lf.replace("\n", "\r").toByteArray(Charsets.UTF_8))).toList(), "$name CR")
        }
    }

    @Test
    fun `a bytes parse and a text parse of valid UTF-8 agree`() {
        for (name in IcsFixtures.names()) {
            val text = IcsFixtures.read(name)
            assertEquals(IcsWriter.write(IcsParser.parse(text)), IcsWriter.write(IcsParser.parse(text.toByteArray(Charsets.UTF_8))), name)
        }
    }

    @Test
    fun `a lone CR is content when the text has LF line ends`() {
        val text = "BEGIN:VCALENDAR\nBEGIN:VEVENT\nDESCRIPTION:one\rtwo\nSUMMARY:x\nEND:VEVENT\nEND:VCALENDAR\n"
        for (doc in listOf(IcsParser.parse(text), IcsParser.parse(text.toByteArray(Charsets.UTF_8)))) {
            val event = doc.events.single()
            assertEquals("one\rtwo", event.property("DESCRIPTION")!!.value)
            assertEquals("x", event.property("SUMMARY")!!.value)
            assertEquals(text.replace("\n", "\r\n"), IcsWriter.write(doc))
        }
    }

    @Test
    fun `a lone CR is a line end in a file without any LF`() {
        val text = "BEGIN:VCALENDAR\rBEGIN:VEVENT\rSUMMARY:x\rEND:VEVENT\rEND:VCALENDAR\r"
        assertEquals("x", IcsParser.parse(text).events.single().property("SUMMARY")!!.value)
        assertEquals("x", IcsParser.parse(text.toByteArray(Charsets.UTF_8)).events.single().property("SUMMARY")!!.value)
    }

    @Test
    fun `a CR inside a changed value is written escaped`() {
        val doc = IcsParser.parse("BEGIN:VCALENDAR\nBEGIN:VEVENT\nDESCRIPTION:one\rtwo\nEND:VEVENT\nEND:VCALENDAR\n")
        val event = doc.events.single()
        event.setProperty(event.property("DESCRIPTION")!!.withValue("a\rb"))
        assertTrue(IcsWriter.write(doc).contains("DESCRIPTION:a\\nb\r\n"))
    }
}
