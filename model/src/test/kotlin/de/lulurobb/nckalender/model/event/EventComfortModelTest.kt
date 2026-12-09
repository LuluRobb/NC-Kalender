package de.lulurobb.nckalender.model.event

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** TE-04 ranking, TE-05 colour reading, TE-06 class mapping. */
class EventComfortModelTest {

    private fun use(text: String, count: Int, last: Long = 0) = LocationUse(text, count, last)

    @Test
    fun `suggestions rank prefix before word match, then use count, then recency`() {
        val uses = listOf(
            use("Konferenzraum Berlin", 9, 10),
            use("Berlin Hauptbahnhof", 2, 5),
            use("Bergisch Gladbach", 7, 1),
            use("Berlin Mitte", 2, 50),
            use("Cafe am Berliner Tor", 4, 3),
        )
        assertEquals(listOf("Berlin Mitte", "Berlin Hauptbahnhof", "Konferenzraum Berlin", "Cafe am Berliner Tor"), LocationSuggestions.suggest("berlin", uses))
        assertEquals(listOf("Berlin Mitte", "Berlin Hauptbahnhof", "Konferenzraum Berlin", "Cafe am Berliner Tor"), LocationSuggestions.suggest("berl", uses))
    }

    @Test
    fun `suggestions are limited, case-merged, and never the exact input or empty`() {
        val many = (1..9).map { use("Raum $it", it, it.toLong()) }
        assertEquals(5, LocationSuggestions.suggest("ra", many).size)
        assertEquals("Raum 9", LocationSuggestions.suggest("ra", many).first())
        val merged = listOf(use("Rathaus", 1, 1), use("rathaus", 2, 5), use("Rathausplatz", 1, 0))
        assertEquals(listOf("Rathausplatz"), LocationSuggestions.suggest("rathaus", merged), "the exact text is not offered again")
        assertEquals(listOf("rathaus"), LocationSuggestions.suggest("rat", listOf(use("Rathaus", 1, 1), use("rathaus", 2, 5))))
        assertEquals(emptyList(), LocationSuggestions.suggest("  ", many))
        assertEquals(emptyList(), LocationSuggestions.suggest("zzz", many))
    }

    @Test
    fun `colours read names and hex and fall back to the nearest palette colour`() {
        assertEquals(0xFF2E8B57.toInt(), EventColors.parse("SeaGreen"))
        assertEquals(0xFF112233.toInt(), EventColors.parse("#123"))
        assertEquals(0xFF123456.toInt(), EventColors.parse(" #123456 "))
        assertNull(EventColors.parse("not-a-colour"))
        assertNull(EventColors.parse(null))
        assertEquals(1, EventColors.paletteIndexOf("seagreen"))
        assertEquals(0xFF23824A.toInt(), EventColors.displayArgb("mediumseagreen"))
        assertEquals(0xFF2D6FD6.toInt(), EventColors.displayArgb("#1e90ff"))
        assertNull(EventColors.displayArgb("nonsense"))
        assertEquals(8, EventColors.PALETTE.size)
        for (entry in EventColors.PALETTE) assertEquals(true, EventColors.parse(entry.cssName) != null, entry.cssName)
    }

    @Test
    fun `visibility maps CLASS values, unknown and missing are public`() {
        assertEquals(EventVisibility.BUSY, EventVisibility.fromIcs("confidential"))
        assertEquals(EventVisibility.PRIVATE, EventVisibility.fromIcs("PRIVATE"))
        assertEquals(EventVisibility.PUBLIC, EventVisibility.fromIcs("X-OTHER"))
        assertEquals(EventVisibility.PUBLIC, EventVisibility.fromIcs(null))
    }
}
