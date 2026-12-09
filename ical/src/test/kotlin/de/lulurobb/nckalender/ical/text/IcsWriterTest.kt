package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.physicalLines
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IcsWriterTest {

    private fun octets(line: String): Int = line.toByteArray(Charsets.UTF_8).size

    private fun unfold(lines: List<String>): String =
        lines.mapIndexed { i, l -> if (i == 0) l else l.substring(1) }.joinToString("")

    private fun assertValidUtf8(line: String) {
        val bytes = line.toByteArray(Charsets.UTF_8)
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes))
    }

    @Test
    fun `a new property is written as name, parameters and value`() {
        val property = IcsProperty("dtstart", listOf(IcsParameter("TZID", "Europe/Berlin")), "20261209T140000")
        assertEquals("DTSTART;TZID=Europe/Berlin:20261209T140000\r\n", IcsWriter.writeProperty(property))
    }

    @Test
    fun `parameter values with colon, semicolon or comma are quoted`() {
        val property = IcsProperty(
            "ATTENDEE",
            listOf(IcsParameter("CN", "Doe, Jane"), IcsParameter("X-A", listOf("a;b", "plain")), IcsParameter("X-B", "c:d")),
            "mailto:user@example.org",
        )
        assertEquals(
            "ATTENDEE;CN=\"Doe, Jane\";X-A=\"a;b\",plain;X-B=\"c:d\":mailto:user@example.org\r\n",
            IcsWriter.writeProperty(property),
        )
    }

    @Test
    fun `a bare parameter and an empty parameter value are told apart`() {
        val property = IcsProperty("X-A", listOf(IcsParameter("FLAG", emptyList()), IcsParameter("EMPTY", "")), "v")
        assertEquals("X-A;FLAG;EMPTY=:v\r\n", IcsWriter.writeProperty(property))
    }

    @Test
    fun `a line break in a raw value is written as escaped line break`() {
        assertEquals("SUMMARY:a\\nb\\nc\r\n", IcsWriter.writeProperty(IcsProperty("SUMMARY", value = "a\nb\r\nc")))
    }

    @Test
    fun `short lines are not folded and long lines are folded at 75 octets`() {
        val short = "X".repeat(75)
        assertEquals(listOf(short), IcsWriter.fold(short))
        val long = "SUMMARY:" + "x".repeat(200)
        val lines = IcsWriter.fold(long)
        assertEquals(75, octets(lines[0]))
        assertTrue(lines.drop(1).all { it.startsWith(" ") && octets(it) <= 75 })
        assertEquals(long, unfold(lines))
    }

    @Test
    fun `folding never splits a multi-byte character`() {
        val samples = listOf("ä", "€", "日", "😀")
        for (sample in samples) {
            for (prefix in 0..6) {
                val line = "S".repeat(prefix) + sample.repeat(120)
                val lines = IcsWriter.fold(line)
                for (physical in lines) {
                    assertTrue(octets(physical) <= 75, "too long: $sample/$prefix")
                    assertValidUtf8(physical)
                }
                assertEquals(line, unfold(lines), "$sample/$prefix")
            }
        }
    }

    @Test
    fun `a long new property with umlauts is folded and parses back to the same value`() {
        val value = "Äpfel, Öl und Süßes für alle: ".repeat(20).trimEnd()
        val property = IcsProperty("DESCRIPTION", listOf(IcsParameter("LANGUAGE", "de")), value)
        val text = IcsWriter.writeProperty(property)
        text.physicalLines().forEach { assertTrue(octets(it) <= 75); assertValidUtf8(it) }
        val parsed = IcsParser.parse("BEGIN:VCALENDAR\r\n$text" + "END:VCALENDAR\r\n").root.property("DESCRIPTION")!!
        assertEquals(value, parsed.value)
        assertEquals("de", parsed.paramValue("LANGUAGE"))
    }

    @Test
    fun `an unchanged property is written with its original folding`() {
        val text = "BEGIN:VCALENDAR\r\nX-LONG:abc\r\n def\r\n\tghi\r\nEND:VCALENDAR\r\n"
        assertEquals(text, IcsWriter.write(IcsParser.parse(text)))
    }

    @Test
    fun `withValue keeps the original lines when the value is equal`() {
        val property = IcsParser.parse("BEGIN:VCALENDAR\r\nsummary:Old\r\nEND:VCALENDAR\r\n").root.property("SUMMARY")!!
        assertSame(property, property.withValue("Old"))
        val changed = property.withValue("New")
        assertTrue(!changed.isOriginal)
        // Name, parameters and the new value are serialized; the name is now upper case.
        assertEquals("SUMMARY:New\r\n", IcsWriter.writeProperty(changed))
    }

    @Test
    fun `withParam and withoutParam only change what they say`() {
        val property = IcsProperty("DTSTART", listOf(IcsParameter("TZID", "Europe/Berlin")), "20261209T140000")
        val same = property.withParam(IcsParameter("tzid", "Europe/Berlin"))
        assertSame(property, same)
        val other = property.withParam(IcsParameter("TZID", "UTC"))
        assertEquals(listOf(IcsParameter("TZID", "UTC")), other.params)
        assertEquals(emptyList(), other.withoutParam("TZID").params)
        assertSame(property, property.withoutParam("VALUE"))
        val withValue = property.withParam(IcsParameter("VALUE", "DATE"))
        assertEquals(listOf("TZID", "VALUE"), withValue.params.map { it.name })
    }

    @Test
    fun `a new document without original lines gets BEGIN and END lines`() {
        val event = IcsComponent("vevent")
        event.addProperty(IcsProperty("UID", value = "abc"))
        val root = IcsComponent("VCALENDAR")
        root.addProperty(IcsProperty("VERSION", value = "2.0"))
        root.children.add(event)
        assertEquals(
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:abc\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n",
            IcsWriter.write(IcsDocument(root)),
        )
    }

    @Test
    fun `new properties are inserted before sub-components and setProperty replaces in place`() {
        val doc = IcsParser.parse(
            "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:a\r\nSUMMARY:S\r\nBEGIN:VALARM\r\nACTION:DISPLAY\r\nEND:VALARM\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n",
        )
        val event = doc.events.single()
        event.addProperty(IcsProperty("LOCATION", value = "L"))
        event.setProperty(IcsProperty("SUMMARY", value = "T"))
        assertEquals(
            "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:a\r\nSUMMARY:T\r\nLOCATION:L\r\nBEGIN:VALARM\r\nACTION:DISPLAY\r\nEND:VALARM\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n",
            IcsWriter.write(doc),
        )
    }

    @Test
    fun `writeComponent gives the text of one alarm`() {
        val doc = IcsParser.parse("BEGIN:VCALENDAR\nBEGIN:VEVENT\nBEGIN:VALARM\nTRIGGER:-PT5M\nEND:VALARM\nEND:VEVENT\nEND:VCALENDAR\n")
        val alarm = doc.events.single().components("VALARM").single()
        assertEquals("BEGIN:VALARM\r\nTRIGGER:-PT5M\r\nEND:VALARM\r\n", IcsWriter.writeComponent(alarm))
    }
}
