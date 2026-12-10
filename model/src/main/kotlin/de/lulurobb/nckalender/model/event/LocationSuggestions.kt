package de.lulurobb.nckalender.model.event

import java.util.Locale

/** A location text as stored in events: how often it is used and the latest start of an event that uses it (epoch milliseconds, 0 = unknown). */
data class LocationUse(val text: String, val count: Int, val lastStartUtc: Long)

/**
 * The location suggestions of the event form (TE-04): from locations used before, never from the network. A location matches
 * when it starts with the typed text or when one of its words does (case-insensitive); texts that start with the input rank
 * before word matches, then the more used, then the more recently used, then alphabetical. The exact input alone is not a
 * suggestion (nothing to complete). At most [MAX] entries.
 */
object LocationSuggestions {
    const val MAX = 5

    /** The suggestions for [input] out of [uses] (the same location in another case counts once, the latest spelling wins). */
    fun suggest(input: String, uses: List<LocationUse>, max: Int = MAX): List<String> {
        val needle = input.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return emptyList()
        val merged = uses.filter { it.text.isNotBlank() }.groupBy { it.text.trim().lowercase(Locale.ROOT) }.map { (_, group) ->
            LocationUse(group.maxByOrNull { it.lastStartUtc }!!.text.trim(), group.sumOf { it.count }, group.maxOf { it.lastStartUtc })
        }
        return merged
            .mapNotNull { use ->
                val lower = use.text.lowercase(Locale.ROOT)
                val rank = when {
                    lower == needle -> return@mapNotNull null
                    lower.startsWith(needle) -> 0
                    lower.split(WORD_SPLIT).any { it.isNotEmpty() && it.startsWith(needle) } -> 1
                    else -> return@mapNotNull null
                }
                rank to use
            }
            .sortedWith(
                compareBy<Pair<Int, LocationUse>> { it.first }
                    .thenByDescending { it.second.count }
                    .thenByDescending { it.second.lastStartUtc }
                    .thenBy { it.second.text.lowercase(Locale.ROOT) },
            )
            .take(max)
            .map { it.second.text }
    }

    private val WORD_SPLIT = Regex("[\\s,;.()/-]+")
}
