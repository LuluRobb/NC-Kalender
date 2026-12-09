package de.lulurobb.nckalender.ui.calendar.week

/**
 * The places where a text may be cut without breaking a character as the user sees it (M3): the end of every grapheme
 * cluster. A cluster is a code point (a surrogate pair is one) with everything that belongs to it: combining marks, variation
 * selectors, emoji skin tones, tag characters, a zero width joiner with the code point it joins, and two regional indicators
 * (a flag). Plain code, no text engine, so it behaves the same on the JVM and on a device; it covers what event titles contain
 * (Latin with accents, emoji, CJK, where every character is a cluster of its own).
 */
internal object GraphemeBoundaries {

    private const val ZWJ = 0x200D

    /** The end offsets (UTF-16) of the clusters, starting with 0 for the empty prefix: `[0, end1, end2, ..., text.length]`. */
    fun of(text: String): IntArray {
        val ends = ArrayList<Int>(text.length + 1)
        ends += 0
        var index = 0
        while (index < text.length) {
            var cp = text.codePointAt(index)
            index += Character.charCount(cp)
            var regionalIndicators = if (isRegional(cp)) 1 else 0
            while (index < text.length) {
                val next = text.codePointAt(index)
                val joinsPrevious = isExtender(next) ||
                    cp == ZWJ ||
                    (regionalIndicators == 1 && isRegional(next))
                if (!joinsPrevious) break
                if (isRegional(next)) regionalIndicators++ else regionalIndicators = 0
                cp = next
                index += Character.charCount(next)
            }
            ends += index
        }
        return ends.toIntArray()
    }

    private fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF

    private fun isExtender(cp: Int): Boolean {
        if (cp == ZWJ) return true
        if (cp in 0x1F3FB..0x1F3FF) return true
        if (cp in 0xE0020..0xE007F) return true
        return when (Character.getType(cp).toByte()) {
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
            else -> false
        }
    }
}
