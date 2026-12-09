package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.withCrlf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Several VCALENDAR components in one text (concatenated exports, IM-02). */
class IcsParseAllTest {

    private fun calendar(uid: String): String =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:$uid\r\nSUMMARY:Event $uid\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

    @Test
    fun `parseAll returns every calendar as its own document`() {
        val text = calendar("a") + "between\r\n" + calendar("b") + calendar("c") + "after\r\n"
        for (documents in listOf(IcsParser.parseAll(text), IcsParser.parseAll(text.toByteArray(Charsets.UTF_8)))) {
            assertEquals(listOf("a", "b", "c"), documents.map { it.events.single().property("UID")!!.value })
            // Every document writes its own text; the pieces together give the original.
            assertEquals(text, documents.joinToString("") { IcsWriter.write(it) })
        }
    }

    @Test
    fun `parse keeps the first calendar and the rest as trailing lines`() {
        val text = calendar("a") + calendar("b")
        val document = IcsParser.parse(text)
        assertEquals(1, document.events.size)
        assertEquals(text, IcsWriter.write(document))
    }

    @Test
    fun `parseAll of every fixture writes the original text`() {
        for (name in IcsFixtures.names()) {
            val text = IcsFixtures.read(name)
            val all = IcsParser.parseAll(text)
            assertEquals(if (name.startsWith("18-")) 2 else 1, all.size, name)
            assertEquals(text.withCrlf(), all.joinToString("") { IcsWriter.write(it) }, name)
        }
    }

    @Test
    fun `the fixture with two calendars gives both events`() {
        val documents = IcsParser.parseAll(IcsFixtures.read("18-lines-around-calendar.ics"))
        assertEquals(listOf("First calendar", "Second calendar in the same text"), documents.map { it.events.single().property("SUMMARY")!!.value })
    }

    @Test
    fun `an unclosed last calendar is completed and a missing final line break stays`() {
        val text = calendar("a") + "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:b"
        val documents = IcsParser.parseAll(text)
        assertEquals(2, documents.size)
        assertEquals(calendar("a"), IcsWriter.write(documents[0]))
        assertEquals("BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:b\r\nEND:VEVENT\r\nEND:VCALENDAR", IcsWriter.write(documents[1]))
    }

    @Test
    fun `parseAll without a calendar is rejected`() {
        assertFailsWith<IcsParseException> { IcsParser.parseAll("nothing here") }
        assertFailsWith<IcsParseException> { IcsParser.parseAll(ByteArray(0)) }
    }

    @Test
    fun `an event copied into another document keeps its original lines`() {
        val source = IcsParser.parse("BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:a\nDESCRIPTION:folded\n  text\nEND:VEVENT\nEND:VCALENDAR\n")
        val target = IcsParser.parse(calendar("b"))
        val copy = source.events.single().deepCopy()
        target.root.children.add(copy)
        val written = IcsWriter.write(target)
        assertEquals(
            calendar("b").removeSuffix("END:VCALENDAR\r\n") + "BEGIN:VEVENT\r\nUID:a\r\nDESCRIPTION:folded\r\n  text\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n",
            written,
        )
        // The copy is independent of the source.
        copy.removeProperties("UID")
        assertEquals(1, source.events.single().properties("UID").size)
    }
}
