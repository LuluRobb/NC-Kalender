package de.lulurobb.nckalender.core.place

import de.lulurobb.nckalender.remote.place.NominatimPlace
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The short address that is written into the location field (TE-03). */
class ShortAddressTest {

    private fun place(
        address: Map<String, String> = emptyMap(),
        name: String? = null,
        country: String? = "de",
        display: String = "",
    ) = NominatimPlace(
        latitude = 52.123456,
        longitude = 13.543210,
        displayName = display,
        name = name,
        category = null,
        type = null,
        countryCode = country,
        address = address,
        boundingBox = null,
    )

    @Test
    fun `TE-03 street with number and locality`() {
        val p = place(mapOf("road" to "Musterstraße", "house_number" to "12", "postcode" to "12345", "city" to "Musterstadt"))
        assertEquals("Musterstraße 12, 12345 Musterstadt", ShortAddress.of(p))
    }

    @Test
    fun `a named place comes first`() {
        val p = place(
            mapOf("road" to "Marktplatz", "house_number" to "1", "postcode" to "12345", "city" to "Musterstadt"),
            name = "Rathaus Musterstadt",
        )
        assertEquals("Rathaus Musterstadt, Marktplatz 1, 12345 Musterstadt", ShortAddress.of(p))
    }

    @Test
    fun `a town alone is the town`() {
        assertEquals("Musterstadt", ShortAddress.of(place(mapOf("city" to "Musterstadt"), name = "Musterstadt")))
        assertEquals("Musterstadt", ShortAddress.of(place(mapOf("city" to "Musterstadt"))))
    }

    @Test
    fun `a name that repeats the street or the town is left out, ignoring case`() {
        val street = mapOf("road" to "Marktplatz", "postcode" to "12345", "city" to "Musterstadt")
        assertEquals("Marktplatz, 12345 Musterstadt", ShortAddress.of(place(street, name = "marktplatz")))
        assertEquals("Marktplatz, 12345 Musterstadt", ShortAddress.of(place(street, name = "MUSTERSTADT")))
        val numbered = street + ("house_number" to "3")
        assertEquals("Marktplatz 3, 12345 Musterstadt", ShortAddress.of(place(numbered, name = "Marktplatz 3")))
    }

    @Test
    fun `no part appears twice`() {
        val p = place(mapOf("road" to "Dorfstraße", "city" to "Dorfstraße"), name = "Dorfstraße")
        assertEquals("Dorfstraße", ShortAddress.of(p))
    }

    @Test
    fun `the street key is the first present of the list and the town key too`() {
        assertEquals("Hauptweg 1", ShortAddress.of(place(mapOf("road" to "Hauptweg", "house_number" to "1", "pedestrian" to "Fuzo"))))
        assertEquals("Fuzo", ShortAddress.of(place(mapOf("pedestrian" to "Fuzo", "footway" to "Fußweg", "path" to "Pfad"))))
        assertEquals("Pfad", ShortAddress.of(place(mapOf("path" to "Pfad", "cycleway" to "Radweg", "square" to "Platz"))))
        assertEquals("Radweg", ShortAddress.of(place(mapOf("cycleway" to "Radweg", "square" to "Platz"))))
        assertEquals("Platz", ShortAddress.of(place(mapOf("square" to "Platz", "place" to "Ort"))))
        assertEquals("Ort", ShortAddress.of(place(mapOf("place" to "Ort"))))
        assertEquals("Stadt", ShortAddress.of(place(mapOf("city" to "Stadt", "town" to "Kleinstadt"))))
        assertEquals("Kleinstadt", ShortAddress.of(place(mapOf("town" to "Kleinstadt", "village" to "Dorf"))))
        assertEquals("Dorf", ShortAddress.of(place(mapOf("village" to "Dorf", "municipality" to "Gemeinde"))))
        assertEquals("Gemeinde", ShortAddress.of(place(mapOf("municipality" to "Gemeinde", "hamlet" to "Weiler"))))
        assertEquals("Weiler", ShortAddress.of(place(mapOf("hamlet" to "Weiler", "suburb" to "Vorort"))))
        assertEquals("Vorort", ShortAddress.of(place(mapOf("suburb" to "Vorort"))))
    }

    @Test
    fun `a house number without a street is not shown`() {
        assertEquals("12345 Musterstadt", ShortAddress.of(place(mapOf("house_number" to "7", "postcode" to "12345", "city" to "Musterstadt"))))
    }

    @Test
    fun `a postcode without a town stands alone`() {
        assertEquals("Marktplatz 1, 12345", ShortAddress.of(place(mapOf("road" to "Marktplatz", "house_number" to "1", "postcode" to "12345"))))
    }

    @Test
    fun `the number comes first in the countries that write it so`() {
        val us = place(mapOf("road" to "Pennsylvania Avenue NW", "house_number" to "1600", "postcode" to "20500", "city" to "Washington"), country = "us")
        assertEquals("1600 Pennsylvania Avenue NW, Washington", ShortAddress.of(us))
        val gb = place(mapOf("road" to "Downing Street", "house_number" to "10", "postcode" to "SW1A 2AA", "city" to "London"), country = "gb")
        assertEquals("10 Downing Street, London", ShortAddress.of(gb))
        for (code in listOf("ie", "ca", "au", "nz")) {
            val p = place(mapOf("road" to "Main Street", "house_number" to "5", "postcode" to "X1", "city" to "Town"), country = code)
            assertEquals("5 Main Street, Town", ShortAddress.of(p), code)
        }
    }

    @Test
    fun `France puts the number first but keeps the postcode`() {
        val fr = place(mapOf("road" to "Rue de Rivoli", "house_number" to "10", "postcode" to "75001", "city" to "Paris"), country = "fr")
        assertEquals("10 Rue de Rivoli, 75001 Paris", ShortAddress.of(fr))
    }

    @Test
    fun `an unknown or missing country behaves like Germany and the code is case insensitive`() {
        val address = mapOf("road" to "Hauptstraße", "house_number" to "4", "postcode" to "1010", "city" to "Wien")
        assertEquals("Hauptstraße 4, 1010 Wien", ShortAddress.of(place(address, country = null)))
        assertEquals("Hauptstraße 4, 1010 Wien", ShortAddress.of(place(address, country = "at")))
        assertEquals("4 Hauptstraße, Wien", ShortAddress.of(place(address, country = "GB")))
    }

    @Test
    fun `umlauts and sharp s are kept`() {
        val p = place(mapOf("road" to "Große Äußere Straße", "house_number" to "3", "postcode" to "80331", "city" to "München"), name = "Café Übermut")
        assertEquals("Café Übermut, Große Äußere Straße 3, 80331 München", ShortAddress.of(p))
    }

    @Test
    fun `without an address the first two parts of the display name are used`() {
        assertEquals("Alpha, Beta", ShortAddress.of(place(display = "Alpha, Beta, Gamma, Delta")))
        assertEquals("Alpha", ShortAddress.of(place(display = " Alpha ,, ")))
    }

    @Test
    fun `without anything the coordinates are used with a decimal point whatever the device language`() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            assertEquals("52.12346, 13.54321", ShortAddress.of(place()))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `the result has at most 200 characters`() {
        val long = "x".repeat(300)
        val result = ShortAddress.of(place(mapOf("road" to long, "house_number" to "1", "city" to "Stadt")))
        assertEquals(ShortAddress.MAX_LENGTH, result.length)
        assertTrue(ShortAddress.of(place(display = long)).length <= ShortAddress.MAX_LENGTH)
        assertEquals(200, ShortAddress.MAX_LENGTH)
    }

    @Test
    fun `the cut does not split a surrogate pair and leaves no blank at the end`() {
        val emoji = "😀"
        val result = ShortAddress.of(place(name = emoji.repeat(150)))
        assertEquals(200, result.length)
        assertTrue(Character.isLowSurrogate(result.last()))
        val odd = ShortAddress.of(place(name = "a" + emoji.repeat(150)))
        assertEquals(199, odd.length)
        val blank = ShortAddress.of(place(name = "a".repeat(199) + " bbb"))
        assertEquals("a".repeat(199), blank)
    }

    @Test
    fun `a house number without a street is dropped`() {
        val p = place(mapOf("house_number" to "12", "postcode" to "12345", "city" to "Musterstadt"))
        assertEquals("12345 Musterstadt", ShortAddress.of(p))
        assertEquals("Rathaus, 12345 Musterstadt", ShortAddress.of(place(p.address, name = "Rathaus")))
    }

    @Test
    fun `parts lose control characters and repeated blanks`() {
        val p = place(
            mapOf("road" to "Muster\u0000straße\n ", "house_number" to " 1\t2 ", "postcode" to "12\u0007345", "city" to "Muster   stadt"),
            name = "Rat\u0007haus\u2028 Muster",
        )
        assertEquals("Rathaus Muster, Musterstraße 1 2, 12345 Muster stadt", ShortAddress.of(p))
    }

    @Test
    fun `a cut result does not end in a comma or a blank`() {
        val p = place(mapOf("road" to "a".repeat(196), "city" to "b".repeat(50)))
        // 196 letters, comma and blank fill up to 198: the cut at 200 lands inside the town.
        val cut = ShortAddress.of(p)
        assertTrue(cut.length <= ShortAddress.MAX_LENGTH)
        val onComma = place(mapOf("road" to "a".repeat(199), "city" to "bbb"))
        assertEquals("a".repeat(199), ShortAddress.of(onComma))
    }

    @Test
    fun `Singapore, South Africa and the Philippines write the number first`() {
        for (code in listOf("sg", "za", "ph")) {
            assertEquals("5 Hauptstraße", ShortAddress.of(place(mapOf("road" to "Hauptstraße", "house_number" to "5"), country = code)), code)
        }
    }
}
