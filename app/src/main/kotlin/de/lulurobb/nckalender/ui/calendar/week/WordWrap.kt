package de.lulurobb.nckalender.ui.calendar.week

/**
 * Word-wise line breaking for the text of event blocks (DESIGN 5.3, E2): a line breaks at a space, or after a hyphen, and
 * never inside a word. A word that is wider than a line is cut with an ellipsis on its line instead of being spread over
 * several lines, and the last allowed line ends with an ellipsis when more text follows. Pure: the width of a text comes
 * from [measure], so the rules are tested without a text engine.
 */
internal object WordWrap {

    const val ELLIPSIS = "…"

    private class Piece(val text: String, val spaceBefore: Boolean)

    /**
     * The lines of [text]: at most [maxLines], the first no wider than [firstWidth], the others no wider than [width] (both
     * as [measure] counts them). Empty text gives no line.
     */
    fun lines(text: String, maxLines: Int, firstWidth: Float, width: Float, measure: (String) -> Float): List<String> {
        if (maxLines <= 0) return emptyList()
        val pieces = pieces(text)
        if (pieces.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        var line = ""
        var index = 0
        fun limit() = if (lines.isEmpty()) firstWidth else width
        while (index < pieces.size) {
            val piece = pieces[index]
            val candidate = if (line.isEmpty()) piece.text else line + (if (piece.spaceBefore) " " else "") + piece.text
            when {
                measure(candidate) <= limit() -> {
                    line = candidate
                    index++
                }
                line.isNotEmpty() -> {
                    if (lines.size == maxLines - 1) return lines + fit(rest(line, pieces, index), limit(), measure)
                    lines += line
                    line = ""
                }
                else -> {
                    // A word wider than the line: cut with an ellipsis, then the next word starts a new line.
                    if (lines.size == maxLines - 1) return lines + fit(rest(line, pieces, index), limit(), measure)
                    lines += fit(piece.text, limit(), measure)
                    index++
                }
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    /** The text of the current line and everything after it, joined as it was written: the last line shows its start and an ellipsis. */
    private fun rest(line: String, pieces: List<Piece>, from: Int): String {
        val sb = StringBuilder(line)
        for (i in from until pieces.size) {
            if (sb.isNotEmpty() && pieces[i].spaceBefore) sb.append(' ')
            sb.append(pieces[i].text)
        }
        return sb.toString()
    }

    /**
     * [text] if it fits in [limit], else its longest start that fits with the ellipsis, or the ellipsis alone. The start is cut
     * at a boundary of a character as the user sees it ([GraphemeBoundaries]: never inside a surrogate pair, an emoji sequence or
     * a letter with its accents) and found by bisection, so a long text needs about log2(n) measurements, not n.
     */
    fun fit(text: String, limit: Float, measure: (String) -> Float): String {
        if (measure(text) <= limit) return text
        val bounds = GraphemeBoundaries.of(text)
        // bounds[k] is the end of the k-th prefix; the prefix of 0 characters is the ellipsis alone.
        var low = 0
        var high = bounds.size - 1
        var best = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            val candidate = text.substring(0, bounds[mid]).trimEnd() + ELLIPSIS
            if (measure(candidate) <= limit) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (best == 0) ELLIPSIS else text.substring(0, bounds[best]).trimEnd() + ELLIPSIS
    }

    /** The words, split at spaces; a hyphen ends a piece (the next piece follows without a space). */
    private fun pieces(text: String): List<Piece> {
        val result = ArrayList<Piece>()
        var spaceBefore = false
        for (word in text.trim().split(Regex("\\s+"))) {
            if (word.isEmpty()) continue
            var start = 0
            var first = true
            for (i in word.indices) {
                if (word[i] == '-' && i < word.length - 1) {
                    result += Piece(word.substring(start, i + 1), if (first) spaceBefore else false)
                    start = i + 1
                    first = false
                }
            }
            result += Piece(word.substring(start), if (first) spaceBefore else false)
            spaceBefore = true
        }
        return result
    }
}
