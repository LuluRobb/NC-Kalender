package de.lulurobb.nckalender.core.place

import de.lulurobb.nckalender.remote.place.NominatimPlace
import java.util.Locale

/**
 * The short address that "Übernehmen" writes into the location field (TE-03): what a person would put on an envelope, not the
 * long display name of Nominatim.
 *
 * Parts, joined with ", " (a part that equals an earlier one, ignoring case, is left out):
 * 1. the name of the place (a shop, a town hall) unless it only repeats the street or the town,
 * 2. the street with the house number: `Musterstraße 12`; in the countries that put the number first
 *    ([NUMBER_FIRST]) `12 Main Street`,
 * 3. the locality: `12345 Musterstadt` (postcode, then the town); in the countries of [CITY_ONLY] the town only, because their
 *    postcodes are not written in front of it.
 *
 * A house number without a street is dropped (a bare "12" says nothing); a place with a name or a locality but no street shows
 * those. Without any part the first two parts of the display name are used, and without a display name the coordinates
 * (`52.12345, 13.54321`, always with a decimal point). Every part is cleaned: control characters are removed and runs of white
 * space become one blank. The result has at most [MAX_LENGTH] characters and never ends in a comma or a blank.
 *
 * Examples: `Musterstraße 12, 12345 Musterstadt`; `Rathaus Musterstadt, Marktplatz 1, 12345 Musterstadt`; `Musterstadt`.
 */
object ShortAddress {

    /** Longest result; the location field of an event takes more, but a short address that long is a wrong result. */
    const val MAX_LENGTH = 200

    private val STREET_KEYS = listOf("road", "pedestrian", "footway", "path", "cycleway", "square", "place")
    private val LOCALITY_KEYS = listOf("city", "town", "village", "municipality", "hamlet", "suburb")

    /** Countries (ISO code, lower case) that write the house number before the street. */
    private val NUMBER_FIRST = setOf("us", "gb", "ie", "ca", "au", "nz", "fr", "sg", "za", "ph")

    /** Countries whose short address has the town without the postcode. */
    private val CITY_ONLY = setOf("us", "gb", "ie", "ca", "au", "nz")

    fun of(place: NominatimPlace): String {
        val country = place.countryCode?.lowercase(Locale.ROOT)
        val road = first(place, STREET_KEYS)
        val number = clean(place.address["house_number"])
        val street = road?.let { r ->
            when {
                number == null -> r
                country in NUMBER_FIRST -> "$number $r"
                else -> "$r $number"
            }
        }
        val town = first(place, LOCALITY_KEYS)
        val postcode = clean(place.address["postcode"])
        val locality = when {
            country in CITY_ONLY -> town
            else -> listOfNotNull(postcode, town).joinToString(" ").takeIf { it.isNotEmpty() }
        }
        val name = clean(place.name)?.takeIf { n ->
            n.isNotEmpty() && listOfNotNull(street, road, town).none { it.equals(n, ignoreCase = true) }
        }

        val parts = ArrayList<String>()
        for (part in listOfNotNull(name, street, locality)) {
            if (parts.none { it.equals(part, ignoreCase = true) }) parts += part
        }
        val text = parts.joinToString(", ").ifEmpty { fallback(place) }
        return cut(text)
    }

    private fun first(place: NominatimPlace, keys: List<String>): String? =
        keys.firstNotNullOfOrNull { key -> clean(place.address[key]) }

    private fun fallback(place: NominatimPlace): String {
        val parts = place.displayName.split(',').mapNotNull { clean(it) }.take(2)
        if (parts.isNotEmpty()) return parts.joinToString(", ")
        return String.format(Locale.ROOT, "%.5f, %.5f", place.latitude, place.longitude)
    }

    /** [text] without control characters, white space runs as one blank, trimmed; null when nothing is left. */
    private fun clean(text: String?): String? {
        if (text == null) return null
        val spaced = StringBuilder(text.length)
        for (c in text) {
            when {
                Character.isWhitespace(c) || Character.isSpaceChar(c) -> spaced.append(' ')
                Character.isISOControl(c) -> Unit
                else -> spaced.append(c)
            }
        }
        return spaced.toString().replace(BLANKS, " ").trim().takeIf { it.isNotEmpty() }
    }

    /** At most [MAX_LENGTH] characters, never in the middle of a surrogate pair, without commas and blanks at the end. */
    private fun cut(text: String): String {
        var end = text.length
        if (end > MAX_LENGTH) {
            end = MAX_LENGTH
            if (Character.isHighSurrogate(text[end - 1])) end--
        }
        return text.substring(0, end).trimEnd { it == ',' || it.isWhitespace() }
    }

    private val BLANKS = Regex(" {2,}")
}
