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
}
