package de.lulurobb.nckalender.ui.calendar.week

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Word-wise wrapping of block titles (E2): a fixed width of 6 units per character stands for the text engine. */
class WordWrapTest {

    private val measure: (String) -> Float = { it.length * 6f }

    /** A line of [chars] characters is [chars] * 6 wide. */
    private fun lines(text: String, maxLines: Int, chars: Int, first: Int = chars) =
        WordWrap.lines(text, maxLines, first * 6f, chars * 6f, measure)

    @Test
    fun `words stay whole and lines break at spaces`() {
        assertEquals(listOf("Team", "Stand-up"), lines("Team Stand-up", 4, 9))
        assertEquals(listOf("Bahnfahrt", "nach", "Beispielstadt"), lines("Bahnfahrt nach Beispielstadt", 4, 13, first = 9))
    }

    @Test
    fun `a word that does not fit is cut with an ellipsis on its line and never spread over lines`() {
        // "Projektbesprechung" in 6 characters: one line, cut.
        assertEquals(listOf("Proje…"), lines("Projektbesprechung", 1, 6))
        val two = lines("Projektbesprechung mit Kunde", 4, 7)
        assertEquals(listOf("Projek…", "mit", "Kunde"), two)
        assertTrue(two.all { it.length <= 7 })
    }

    @Test
    fun `the last allowed line ends with an ellipsis when more text follows`() {
        assertEquals(listOf("Bahnfahrt", "nach Beisp…"), lines("Bahnfahrt nach Beispielstadt", 2, 11))
        assertEquals(listOf("Bahnfahrt nach…"), lines("Bahnfahrt nach Beispielstadt", 1, 15))
    }

    @Test
    fun `a hyphen is a place to break`() {
        assertEquals(listOf("Team-Stand-", "up"), lines("Team-Stand-up", 3, 11))
        assertEquals(listOf("Team-", "Stand-", "up"), lines("Team-Stand-up", 3, 7))
    }

    @Test
    fun `the first line may be narrower for the warning symbol`() {
        // "Kunde" is 5 wide, the first line has room for 3: it is cut, the next word starts the next line.
        assertEquals(listOf("Ku…", "termin"), lines("Kunde termin", 2, 6, first = 3))
        assertEquals(listOf("Ku…"), lines("Kundentermin", 1, 6, first = 3))
    }

    @Test
    fun `text that fits is kept and empty text gives no line`() {
        assertEquals(listOf("Yoga"), lines("Yoga", 2, 10))
        assertEquals(emptyList(), lines("   ", 2, 10))
        assertEquals(emptyList(), lines("Yoga", 0, 10))
    }

    @Test
    fun `the time line wraps at its spaces`() {
        assertEquals(listOf("09:00 -", "09:45"), lines("09:00 - 09:45", 2, 8))
        assertEquals(listOf("09:00 - 09:45"), lines("09:00 - 09:45", 2, 13))
    }

    @Test
    fun `no line is ever wider than allowed and no word is broken`() {
        val text = "Projektbesprechung mit dem Kunden zur Planung der Einführung im Frühjahr"
        for (chars in 4..30) {
            val result = lines(text, 4, chars)
            assertTrue(result.all { measure(it) <= chars * 6f }, "width $chars: $result")
            assertTrue(result.size <= 4)
            // Every word of a line is a whole word of the text or its cut start before the ellipsis.
            for (line in result) {
                for (word in line.split(' ')) {
                    val bare = word.removeSuffix(WordWrap.ELLIPSIS)
                    assertTrue(text.split(' ', '-').any { it.startsWith(bare) || bare.isEmpty() }, "broken word '$word' at width $chars")
                }
            }
        }
    }

    // Cuts at the end of a character as the user sees it (M3): the width counts UTF-16 units, 6 per unit.

    private fun fit(text: String, units: Int) = WordWrap.fit(text, units * 6f + 6f, measure)

    private fun assertCutAtBoundary(text: String, cut: String) {
        val body = cut.removeSuffix(WordWrap.ELLIPSIS)
        assertTrue(text.startsWith(body.trimEnd()), "'$cut' is not a start of '$text'")
        assertTrue(body.length in GraphemeBoundaries.of(text).toList(), "'$cut' ends inside a character of '$text'")
    }

    @Test
    fun `an emoji is not cut in the middle of its surrogate pair`() {
        val text = "Fest \uD83C\uDF89\uD83C\uDF89\uD83C\uDF89 Abend"
        for (units in 1..text.length) assertCutAtBoundary(text, fit(text, units))
        // Room for 6 units and the ellipsis: "Fest " + one emoji of 2 units does not fit in 5 units, so only "Fest".
        assertEquals("Fest…", fit(text, 6))
    }

    @Test
    fun `a family emoji with joiners stays whole or goes`() {
        val family = "\uD83D\uDC69\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val text = "Ab" + family + "cd"
        for (units in 1..text.length) {
            val cut = fit(text, units)
            assertCutAtBoundary(text, cut)
            // Never a part of the family: no lone joiner and no lone person at the end of the cut.
            assertTrue(!cut.removeSuffix(WordWrap.ELLIPSIS).endsWith("\u200D"))
        }
        assertEquals("Ab…", fit(text, 2 + family.length - 1))
    }

    @Test
    fun `a letter keeps its combining accent`() {
        val text = "Cafe\u0301 Creme\u0301"
        for (units in 1..text.length) assertCutAtBoundary(text, fit(text, units))
        assertEquals(listOf(0, 1, 2, 3, 5, 6, 7, 8, 9, 10, 12), GraphemeBoundaries.of(text).toList())
    }

    @Test
    fun `a flag of two regional indicators is one character`() {
        val flag = "\uD83C\uDDE9\uD83C\uDDEA"
        val text = flag + flag
        assertEquals(listOf(0, 4, 8), GraphemeBoundaries.of(text).toList())
        assertEquals("…", fit(text, 3))
        assertEquals(flag + "…", fit(text, 4))
    }

    @Test
    fun `every character of a CJK text is its own place to cut`() {
        val text = "\u4F1A\u8B70\u306E\u6E96\u5099\u3068\u78BA\u8A8D"
        assertEquals((0..text.length).toList(), GraphemeBoundaries.of(text).toList())
        assertEquals("\u4F1A\u8B70\u306E…", fit(text, 3))
    }

    @Test
    fun `the cut is found with a handful of measurements, not one per character`() {
        val text = "x".repeat(2000)
        var calls = 0
        val result = WordWrap.fit(text, 600f, { calls++; it.length * 6f })
        assertEquals(99, result.length - 1)
        assertTrue(calls <= 20, "measured $calls times")
    }

    @Test
    fun `fitting never throws and gives at least the ellipsis`() {
        assertEquals("…", WordWrap.fit("Projekt", 1f, measure))
        assertEquals("", WordWrap.fit("", 10f, measure).ifEmpty { "" })
    }
}
