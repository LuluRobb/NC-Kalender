package de.lulurobb.nckalender.core.calendar

import java.text.Normalizer
import java.util.Locale

/**
 * The address segment of a new calendar (KA-04): lower case ASCII letters, digits and hyphens, from the name. German
 * umlauts and sharp s are spelled out (ä -> ae, ß -> ss), other accents are dropped, everything else becomes a hyphen.
 * A name without any usable character gives [FALLBACK].
 */
object CalendarSlug {
    const val FALLBACK = "kalender"
    const val MAX_LENGTH = 40

    fun of(name: String): String {
        val spelled = name.lowercase(Locale.ROOT)
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        val ascii = Normalizer.normalize(spelled, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val slug = ascii.replace(Regex("[^a-z0-9]+"), "-").trim('-').take(MAX_LENGTH).trim('-')
        return slug.ifEmpty { FALLBACK }
    }

    /**
     * Up to [count] slugs to try in order: [base], `base-2`, `base-3`, ... Slugs for which [free] is false (already a local
     * calendar) are skipped; they do not count.
     */
    fun candidates(base: String, count: Int, free: (String) -> Boolean): List<String> =
        generateSequence(1) { it + 1 }
            .map { if (it == 1) base else "$base-$it" }
            .take(count + LOCAL_SKIP_LIMIT)
            .filter(free)
            .take(count)
            .toList()

    /** How many locally known slugs may be skipped at most. */
    private const val LOCAL_SKIP_LIMIT = 100
}
