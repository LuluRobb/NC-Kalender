package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.IcsFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IcsNodeTest {

    private fun parseEvent(vararg lines: String): Pair<IcsDocument, IcsComponent> {
        val text = (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT") + lines + listOf("END:VEVENT", "END:VCALENDAR")).joinToString("\r\n", postfix = "\r\n")
        val document = IcsParser.parse(text)
        return document to document.events.single()
    }

    // ---- addProperty and setProperty ----

    @Test
    fun `addProperty inserts before the first sub-component even if properties follow a sub-component`() {
        val (document, event) = parseEvent("UID:a", "BEGIN:VALARM", "ACTION:DISPLAY", "END:VALARM", "SUMMARY:After")
        event.addProperty(IcsProperty("LOCATION", value = "L"))
        assertEquals(
            listOf("UID:a", "LOCATION:L", "BEGIN:VALARM", "ACTION:DISPLAY", "END:VALARM", "SUMMARY:After"),
            IcsWriter.write(document).split("\r\n").drop(2).dropLast(3),
        )
    }

    @Test
    fun `addProperty goes to the front of a component without properties and after the last one otherwise`() {
        val component = IcsComponent("VEVENT")
        component.addProperty(IcsProperty("A", value = "1"))
        component.addProperty(IcsProperty("B", value = "2"))
        component.children.add(IcsComponent("VALARM"))
        component.addProperty(IcsProperty("C", value = "3"))
        assertEquals(listOf("A", "B", "C", "VALARM"), component.children.map { (it as? IcsProperty)?.name ?: (it as IcsComponent).name })
    }

    @Test
    fun `setProperty keeps the original node and its lines when nothing changed`() {
        val (document, event) = parseEvent("SUMMARY;LANGUAGE=de:Long summary that was folded by another program in a special way at 40", " 0 characters", "UID:a")
        val original = event.property("SUMMARY")!!
        val before = IcsWriter.write(document)
        event.setProperty(IcsProperty("SUMMARY", listOf(IcsParameter("language", "de")), original.value))
        assertSame(original, event.property("SUMMARY"))
        assertEquals(before, IcsWriter.write(document))
    }

    @Test
    fun `setProperty replaces the first of several properties with the same name only`() {
        val (_, event) = parseEvent("EXDATE:20261001", "EXDATE:20261002", "UID:a")
        event.setProperty(IcsProperty("EXDATE", value = "20261009"))
        assertEquals(listOf("20261009", "20261002"), event.properties("EXDATE").map { it.value })
    }

    @Test
    fun `setProperty with a different parameter replaces the node`() {
        val (_, event) = parseEvent("DTSTART;TZID=Europe/Berlin:20261209T140000")
        val old = event.property("DTSTART")!!
        event.setProperty(old.withParam(IcsParameter("TZID", "UTC")))
        assertNotSame(old, event.property("DTSTART"))
        assertFalse(event.property("DTSTART")!!.isOriginal)
    }

    @Test
    fun `setText escapes plain text and keeps the parameters`() {
        val (document, event) = parseEvent("SUMMARY;LANGUAGE=de:Old")
        event.setText("SUMMARY", "A, B; C\nD")
        assertEquals("A, B; C\nD", event.property("SUMMARY")!!.text())
        assertEquals("SUMMARY;LANGUAGE=de:A\\, B\\; C\\nD", IcsWriter.write(document).split("\r\n")[2])
        event.setText("LOCATION", "Room 1")
        assertEquals("Room 1", event.property("LOCATION")!!.value)
    }

    @Test
    fun `setText with an unchanged text leaves the original lines alone`() {
        val (document, event) = parseEvent("summary:Grünkohl\\, mit Soße")
        val original = event.property("SUMMARY")!!
        event.setText("SUMMARY", original.text())
        assertSame(original, event.property("SUMMARY"))
        assertTrue(IcsWriter.write(document).contains("summary:Grünkohl\\, mit Soße"))
    }

    @Test
    fun `withText escapes and returns the same node for an equal text`() {
        val property = IcsProperty("SUMMARY", value = "a\\, b")
        assertSame(property, property.withText("a, b"))
        assertEquals("a\\;b", property.withText("a;b").value)
    }

    // ---- values and identity ----

    @Test
    fun `parameter names are upper case and parameters compare by content`() {
        assertEquals("TZID", IcsParameter("tzid", "x").name)
        assertEquals(IcsParameter("TZID", "x"), IcsParameter("tzid", listOf("x")))
        assertFalse(IcsParameter("TZID", "x") == IcsParameter("TZID", "y"))
    }

    @Test
    fun `properties found by a lower case parameter name`() {
        val (_, event) = parseEvent("DTSTART;tzid=Europe/Berlin:20261209T140000")
        assertEquals("Europe/Berlin", event.property("DTSTART")!!.paramValue("TZID"))
        assertEquals("Europe/Berlin", event.property("DTSTART")!!.param("tzid")!!.value)
    }

    @Test
    fun `nodes have identity equality`() {
        assertFalse(IcsProperty("A", value = "1") == IcsProperty("A", value = "1"))
        assertFalse(IcsComponent("A") == IcsComponent("A"))
    }

    @Test
    fun `the constructors copy the lists they get`() {
        val children = mutableListOf<IcsNode>(IcsProperty("A", value = "1"))
        val component = IcsComponent("X", children)
        children.clear()
        assertEquals(1, component.children.size)

        val params = mutableListOf(IcsParameter("P", "v"))
        val property = IcsProperty("A", params, "1")
        params.clear()
        assertEquals(1, property.params.size)

        val lines = mutableListOf("a")
        val unparsed = IcsUnparsed(lines)
        lines.add("b")
        assertEquals(listOf("a"), unparsed.rawLines)

        val values = mutableListOf("v")
        val parameter = IcsParameter("P", values)
        values.add("w")
        assertEquals(listOf("v"), parameter.values)
    }

    // ---- deep copy ----

    @Test
    fun `a deep copy is independent down to the nested components and children lists`() {
        val document = IcsParser.parse(IcsFixtures.read("05-alarms.ics"))
        val copy = document.deepCopy()
        val originalEvent = document.events.single()
        val copyEvent = copy.events.single()
        assertNotSame(originalEvent, copyEvent)
        assertNotSame(originalEvent.children, copyEvent.children)
        val originalAlarm = originalEvent.components("VALARM")[0]
        val copiedAlarm = copyEvent.components("VALARM")[0]
        assertNotSame(originalAlarm, copiedAlarm)

        copiedAlarm.removeProperties("TRIGGER")
        copiedAlarm.addProperty(IcsProperty("X-NEW", value = "1"))
        copyEvent.children.removeAll { it is IcsComponent }
        assertEquals("-PT15M", originalAlarm.property("TRIGGER")!!.value)
        assertEquals(5, originalEvent.components("VALARM").size)
        assertEquals(null, originalAlarm.property("X-NEW"))
    }

    // ---- parser details ----

    @Test
    fun `a parameter value may contain an equals sign`() {
        val (_, event) = parseEvent("X-A;X-P=a=b=c:v")
        assertEquals("a=b=c", event.property("X-A")!!.paramValue("X-P"))
    }

    @Test
    fun `an empty continuation line followed by a continuation`() {
        val (document, event) = parseEvent("X-A:abc", " ", " def", "UID:a")
        assertEquals("abcdef", event.property("X-A")!!.value)
        assertEquals(3, event.property("X-A")!!.rawLines!!.size)
        assertTrue(IcsWriter.write(document).contains("X-A:abc\r\n \r\n def\r\n"))
    }

    @Test
    fun `properties after a sub-component belong to the event`() {
        val (document, event) = parseEvent("UID:a", "BEGIN:VALARM", "ACTION:DISPLAY", "END:VALARM", "SUMMARY:After")
        assertEquals("After", event.property("SUMMARY")!!.value)
        assertEquals("a", event.property("UID")!!.value)
        assertTrue(IcsWriter.write(document).contains("END:VALARM\r\nSUMMARY:After\r\nEND:VEVENT"))
    }

    @Test
    fun `a parameter with text after the closing quote still gives the property`() {
        val (_, event) = parseEvent("ATTENDEE;CN=\"Foo\"Bar;ROLE=CHAIR:mailto:a@example.org")
        val attendee = event.property("ATTENDEE")!!
        assertEquals("FooBar", attendee.paramValue("CN"))
        assertEquals("CHAIR", attendee.paramValue("ROLE"))
        assertEquals("mailto:a@example.org", attendee.value)
        assertTrue(attendee.isOriginal)
    }

    @Test
    fun `an unclosed quote in a parameter still gives the property`() {
        val (_, event) = parseEvent("DTSTART;TZID=\"Europe/Berlin:20261209T140000")
        val start = event.property("DTSTART")!!
        assertEquals("\"Europe/Berlin", start.paramValue("TZID"))
        assertEquals("20261209T140000", start.value)
    }

    @Test
    fun `RFC 6868 sequences in parameter values are decoded`() {
        val (_, event) = parseEvent("ATTENDEE;CN=\"Jane ^'JJ^' Doe^nSecond^^Line ^x\":mailto:a@example.org")
        assertEquals("Jane \"JJ\" Doe\nSecond^Line ^x", event.property("ATTENDEE")!!.paramValue("CN"))
    }

    @Test
    fun `a parameter value with special characters survives a write and parse`() {
        val value = "Doe, \"Jane\"; ^caret\nsecond: line"
        val property = IcsProperty("ATTENDEE", listOf(IcsParameter("CN", value), IcsParameter("X-LIST", listOf("a,b", "c"))), "mailto:a@example.org")
        val line = IcsWriter.writeProperty(property)
        assertTrue(line.removeSuffix("\r\n").split("\r\n").none { it.contains('\n') || it.contains('\r') })
        val parsed = IcsParser.parse("BEGIN:VCALENDAR\r\n$line" + "END:VCALENDAR\r\n").root.property("ATTENDEE")!!
        assertEquals(value, parsed.paramValue("CN"))
        assertEquals(listOf("a,b", "c"), parsed.param("X-LIST")!!.values)
        assertEquals("mailto:a@example.org", parsed.value)
    }

    @Test
    fun `the writer encodes quote and caret as RFC 6868`() {
        val property = IcsProperty("X-A", listOf(IcsParameter("P", "a\"b^c")), "v")
        assertEquals("X-A;P=a^'b^^c:v\r\n", IcsWriter.writeProperty(property))
    }
}
