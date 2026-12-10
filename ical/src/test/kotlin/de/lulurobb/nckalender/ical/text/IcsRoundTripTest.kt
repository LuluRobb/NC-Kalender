package de.lulurobb.nckalender.ical.text

import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.physicalLines
import de.lulurobb.nckalender.ical.withCrlf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The core promise of TE-13: what is not changed is written back byte for byte. */
class IcsRoundTripTest {

    private val names = IcsFixtures.names()

    @Test
    fun `there are at least 15 synthetic fixtures`() {
        assertTrue(names.size >= 15, "fixtures: $names")
    }

    @Test
    fun `every fixture is written back identically with CRLF`() {
        for (name in names) {
            val text = IcsFixtures.read(name)
            assertEquals(text.withCrlf(), IcsWriter.write(IcsParser.parse(text)), name)
        }
    }

    @Test
    fun `every fixture is written back identically as bytes`() {
        for (name in names) {
            val text = IcsFixtures.read(name)
            val bytes = IcsWriter.writeBytes(IcsParser.parse(text.toByteArray(Charsets.UTF_8)))
            assertEquals(text.withCrlf().toByteArray(Charsets.UTF_8).toList(), bytes.toList(), name)
        }
    }

    @Test
    fun `CRLF input gives the same result as LF input`() {
        for (name in names) {
            val lf = IcsFixtures.read(name)
            assertEquals(
                IcsWriter.write(IcsParser.parse(lf)),
                IcsWriter.write(IcsParser.parse(lf.withCrlf())),
                name,
            )
        }
    }

    @Test
    fun `CR only and mixed line ends are unified to CRLF`() {
        for (name in names) {
            val lf = IcsFixtures.read(name)
            val cr = lf.replace("\n", "\r")
            assertEquals(lf.withCrlf(), IcsWriter.write(IcsParser.parse(cr)), "$name with CR")
            // Alternate CRLF and LF; the end of the text stays as it is.
            val parts = lf.split("\n")
            val mixed = parts.mapIndexed { i, l -> if (i == parts.lastIndex) l else l + if (i % 3 == 0) "\r\n" else "\n" }.joinToString("")
            assertEquals(lf.withCrlf(), IcsWriter.write(IcsParser.parse(mixed)), "$name mixed")
        }
    }

    @Test
    fun `writing twice gives the same text`() {
        for (name in names) {
            val once = IcsWriter.write(IcsParser.parse(IcsFixtures.read(name)))
            assertEquals(once, IcsWriter.write(IcsParser.parse(once)), name)
        }
    }

    @Test
    fun `changing one property leaves all other lines byte-identical`() {
        for (name in names) {
            val original = IcsFixtures.read(name).withCrlf()
            val document = IcsParser.parse(original)
            val event = assertNotNull(document.events.firstOrNull(), "$name has no VEVENT")
            val summary = assertNotNull(event.property("SUMMARY"), "$name has no SUMMARY")
            val replacement = summary.withValue("Changed title, with \\; escapes and a long tail ".repeat(3))
            event.setProperty(replacement)

            val before = original.physicalLines()
            val after = IcsWriter.write(document).physicalLines()
            val prefix = before.zip(after).takeWhile { (a, b) -> a == b }.size
            val suffix = before.asReversed().zip(after.asReversed()).takeWhile { (a, b) -> a == b }.size
                .coerceAtMost(minOf(before.size, after.size) - prefix)
            assertEquals(summary.rawLines, before.subList(prefix, before.size - suffix), "$name: old lines")
            assertEquals(IcsWriter.propertyLines(replacement), after.subList(prefix, after.size - suffix), "$name: new lines")
        }
    }

    @Test
    fun `adding and removing properties leaves all other lines byte-identical`() {
        for (name in names) {
            val original = IcsFixtures.read(name).withCrlf()
            val document = IcsParser.parse(original)
            val event = assertNotNull(document.events.firstOrNull(), name)
            val added = IcsProperty("X-ADDED", listOf(IcsParameter("X-P", "a:b")), "added")
            event.addProperty(added)
            val written = IcsWriter.write(document).physicalLines()
            val addedLines = IcsWriter.propertyLines(added)
            val index = written.indexOf(addedLines.first())
            assertTrue(index > 0, name)
            assertEquals(addedLines, written.subList(index, index + addedLines.size), name)
            // Without the new lines the text is exactly the original.
            assertEquals(original.physicalLines(), written.take(index) + written.drop(index + addedLines.size), name)
            // Removing it again restores the original text exactly.
            event.removeProperties("X-ADDED")
            assertEquals(original, IcsWriter.write(document), name)
        }
    }

    @Test
    fun `a deep copy writes the same text and is independent`() {
        for (name in names) {
            val document = IcsParser.parse(IcsFixtures.read(name))
            val copy = document.deepCopy()
            assertEquals(IcsWriter.write(document), IcsWriter.write(copy), name)
            copy.events.first().removeProperties("SUMMARY")
            assertTrue(document.events.first().property("SUMMARY") != null, name)
        }
    }
}
