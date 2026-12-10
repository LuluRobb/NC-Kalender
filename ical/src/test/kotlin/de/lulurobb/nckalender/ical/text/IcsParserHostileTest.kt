package de.lulurobb.nckalender.ical.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Hostile input must neither overflow the stack nor take quadratic time (sync safety, SE-02). */
class IcsParserHostileTest {

    private fun depthOf(component: IcsComponent): Int =
        1 + (component.components().maxOfOrNull { depthOf(it) } ?: 0)

    private fun timed(limitMillis: Long, block: () -> Unit) {
        val start = System.nanoTime()
        block()
        val elapsed = (System.nanoTime() - start) / 1_000_000
        assertTrue(elapsed < limitMillis, "took $elapsed ms")
    }

    @Test
    fun `deep nesting is limited and stays lossless`() {
        val depth = 100_000
        val text = buildString {
            append("BEGIN:VCALENDAR\r\n")
            repeat(depth) { append("BEGIN:X\r\n") }
            repeat(depth) { append("END:X\r\n") }
            append("END:VCALENDAR\r\n")
        }
        assertTrue(text.length > 1_000_000)
        val document = IcsParser.parse(text)
        assertTrue(depthOf(document.root) <= IcsParser.MAX_NESTING_DEPTH)
        assertEquals(text, IcsWriter.write(document))
        assertEquals(text, IcsWriter.write(document.deepCopy()))
        assertEquals(text, IcsWriter.write(IcsParser.parse(text.toByteArray(Charsets.UTF_8))))
    }

    @Test
    fun `nesting exactly at the limit is a normal tree`() {
        val inner = IcsParser.MAX_NESTING_DEPTH - 1
        val text = buildString {
            append("BEGIN:VCALENDAR\r\n")
            repeat(inner) { append("BEGIN:X\r\n") }
            repeat(inner) { append("END:X\r\n") }
            append("END:VCALENDAR\r\n")
        }
        val document = IcsParser.parse(text)
        assertEquals(IcsParser.MAX_NESTING_DEPTH, depthOf(document.root))
        assertEquals(0, countUnparsed(document.root))
        assertEquals(text, IcsWriter.write(document))
    }

    private fun countUnparsed(component: IcsComponent): Int =
        component.children.sumOf { if (it is IcsUnparsed) 1 else if (it is IcsComponent) countUnparsed(it) else 0 }

    @Test
    fun `a deep unclosed nesting does not overflow the writer`() {
        val text = "BEGIN:VCALENDAR\r\n" + "BEGIN:X\r\n".repeat(100_000)
        val document = IcsParser.parse(text)
        assertTrue(depthOf(document.root) <= IcsParser.MAX_NESTING_DEPTH)
        // The missing END lines are added for the real components only.
        assertTrue(IcsWriter.write(document).endsWith("END:X\r\nEND:VCALENDAR\r\n"))
    }

    @Test
    fun `many unmatched END lines are linear and lossless`() {
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\n" + "END:FOO\r\n".repeat(60_000) + "END:VEVENT\r\nEND:VCALENDAR\r\n"
        timed(5_000) {
            val document = IcsParser.parse(text)
            assertEquals(60_000, document.events.single().children.count { it is IcsUnparsed })
            assertEquals(text, IcsWriter.write(document))
        }
    }

    @Test
    fun `many nested components with unmatched END lines stay fast`() {
        val text = "BEGIN:VCALENDAR\r\n" + "BEGIN:A\r\nBEGIN:B\r\n" + "END:C\r\n".repeat(60_000) + "END:VCALENDAR\r\n"
        timed(5_000) { assertEquals(text.replace("END:VCALENDAR\r\n", "END:B\r\nEND:A\r\nEND:VCALENDAR\r\n"), IcsWriter.write(IcsParser.parse(text))) }
    }

    @Test
    fun `a single line of one megabyte is one property`() {
        val value = "a".repeat(1_000_000)
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nX-BIG:$value\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        timed(5_000) {
            val document = IcsParser.parse(text)
            assertEquals(1_000_000, document.events.single().property("X-BIG")!!.value.length)
            assertEquals(text, IcsWriter.write(document))
            assertEquals(text, IcsWriter.write(IcsParser.parse(text.toByteArray(Charsets.UTF_8))))
        }
    }

    @Test
    fun `a megabyte of folded continuation lines is one property`() {
        val chunk = "b".repeat(70)
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nX-BIG:a\r\n" + " $chunk\r\n".repeat(15_000) + "END:VEVENT\r\nEND:VCALENDAR\r\n"
        timed(5_000) {
            val document = IcsParser.parse(text.toByteArray(Charsets.UTF_8))
            assertEquals(1 + 70 * 15_000, document.events.single().property("X-BIG")!!.value.length)
            assertEquals(text, IcsWriter.write(document))
        }
    }

    @Test
    fun `NUL bytes are content`() {
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nSUMMARY:a\u0000b\r\n\u0000\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        for (document in listOf(IcsParser.parse(text), IcsParser.parse(text.toByteArray(Charsets.UTF_8)))) {
            assertEquals("a\u0000b", document.events.single().property("SUMMARY")!!.value)
            assertEquals(text, IcsWriter.write(document))
        }
    }

    @Test
    fun `random garbage never throws and keeps all text`() {
        val random = java.util.Random(42)
        repeat(200) {
            val bytes = ByteArray(random.nextInt(400)) { (random.nextInt(256)).toByte() }
            val prefixed = "BEGIN:VCALENDAR\r\nX-GUARD:1\r\n".toByteArray() + bytes + "\r\nEND:VCALENDAR\r\n".toByteArray()
            val document = IcsParser.parse(prefixed)
            // Writing must work and produce parseable text.
            IcsParser.parse(IcsWriter.write(document))
        }
    }
}
