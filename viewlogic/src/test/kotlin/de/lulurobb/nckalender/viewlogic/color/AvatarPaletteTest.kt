package de.lulurobb.nckalender.viewlogic.color

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AvatarPaletteTest {

    private fun hex(argb: Int) = "%06X".format(argb and 0xFFFFFF)

    @Test
    fun `KO-12 the palette has 18 distinct opaque colours in the three rows of the official app`() {
        assertEquals(18, AvatarPalette.COLORS.size)
        assertEquals(18, AvatarPalette.COLORS.toSet().size)
        assertTrue(AvatarPalette.COLORS.all { (it ushr 24) == 0xFF })
        assertEquals(
            listOf(
                "B6469D", "BC5C91", "C37285", "C98879", "D09E6D", "D6B461",
                "DDCB55", "B8BE68", "93B27B", "6EA68F", "499AA2", "248EB5",
                "0082C9", "1E78C1", "3C6EBA", "5B64B3", "795AAB", "9750A4",
            ),
            AvatarPalette.COLORS.map(::hex),
        )
    }

    @Test
    fun `KO-12 known seeds give the colour of the official algorithm`() {
        // md5("admin") = 21232f297a57a5a743894a0e4a801fc3, hex digit sum 202, 202 mod 18 = 4
        assertEquals(4, AvatarPalette.indexFor("admin"))
        assertEquals("D09E6D", hex(avatarPaletteColor("admin")))
        assertEquals(10, AvatarPalette.indexFor("Anna Muster"))
        assertEquals(8, AvatarPalette.indexFor("anna"))
        assertEquals(12, AvatarPalette.indexFor("ben"))
        assertEquals(16, AvatarPalette.indexFor("Ben Beispiel"))
        assertEquals(7, AvatarPalette.indexFor("carla"))
    }

    @Test
    fun `KO-12 the colour is deterministic and ignores the case of the seed`() {
        assertEquals(avatarPaletteColor("Anna Muster"), avatarPaletteColor("Anna Muster"))
        assertEquals(avatarPaletteColor("anna muster"), avatarPaletteColor("ANNA MUSTER"))
    }

    @Test
    fun `KO-12 many seeds reach every colour of the palette and never fall outside it`() {
        val seen = (0 until 2000).map { avatarPaletteColor("user$it") }.toSet()
        assertEquals(AvatarPalette.COLORS.toSet(), seen)
        assertTrue(avatarPaletteColor("") in AvatarPalette.COLORS)
    }

    @Test
    fun `KO-12 the initials colour has at least 4,5 to 1 or is the better of white and black`() {
        for (color in AvatarPalette.COLORS) {
            val ink = avatarInkFor(color)
            val ratio = ColorMath.contrastRatio(ink, color)
            val best = maxOf(ColorMath.contrastRatio(0xFFFFFFFF.toInt(), color), ColorMath.contrastRatio(0xFF000000.toInt(), color))
            assertTrue(ratio >= 4.5 || ratio >= best - 1e-9, "contrast $ratio on ${hex(color)}")
        }
    }
}
