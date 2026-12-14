package de.lulurobb.nckalender.viewlogic.color

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerAccentTest {

    private val white = 0xFFFFFFFF.toInt()
    private val bgDark = 0xFF121212.toInt()

    private fun argb(hex: Int) = 0xFF000000.toInt() or hex

    private fun channels(c: Int) = intArrayOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)

    private fun hueDiff(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180) 360 - d else d
    }

    /** Test colours: named ones plus a coarse sweep of the RGB cube. */
    private val sweep: List<Int> = buildList {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) add(argb((r shl 16) or (g shl 8) or b))
        addAll(listOf(0x0082C9, 0x00679E, 0xFFFF00, 0x000080, 0xFF0000, 0x00FF00, 0x0000FF, 0x00FFFF, 0xFF00FF, 0xFFA500).map { argb(it) })
    }

    @Test
    fun `DA-01 parseCssHex accepts rgb and rrggbb in any case`() {
        assertEquals(argb(0xAABBCC), ServerAccent.parseCssHex("#abc"))
        assertEquals(argb(0xAABBCC), ServerAccent.parseCssHex("#AABBCC"))
        assertEquals(argb(0x00679E), ServerAccent.parseCssHex("#00679e"))
        assertEquals(argb(0x000000), ServerAccent.parseCssHex("#000"))
    }

    @Test
    fun `DA-01 parseCssHex rejects everything else`() {
        for (bad in listOf("", "#", "abc", "00679E", "#ab", "#abcd", "#abcde", "#00679E1", "#00679EFF", "#ggg", "#12345z", "rgb(0,0,0)", " #abc", "#abc ", "red")) {
            assertNull(ServerAccent.parseCssHex(bad), "should reject '$bad'")
        }
    }

    @Test
    fun `DA-01 Lab round trip is within one per channel`() {
        for (c in sweep) {
            val back = ServerAccent.fromLab(ServerAccent.toLab(c))
            val a = channels(c)
            val b = channels(back)
            for (i in 0..2) assertTrue(abs(a[i] - b[i]) <= 1, "round trip ${Integer.toHexString(c)} -> ${Integer.toHexString(back)}")
        }
    }

    @Test
    fun `DA-01 LCh round trip is within one per channel`() {
        for (c in sweep) {
            val (l, ch, h) = ServerAccent.toLch(c)
            val back = ServerAccent.fromLch(l, ch, h)
            val a = channels(c)
            val b = channels(back)
            for (i in 0..2) assertTrue(abs(a[i] - b[i]) <= 1, "LCh round trip ${Integer.toHexString(c)}")
        }
    }

    @Test
    fun `DA-01 white has L 100 and black has L 0`() {
        assertEquals(100.0, ServerAccent.toLab(white).l, 0.05)
        assertEquals(0.0, ServerAccent.toLab(argb(0)).l, 0.05)
    }

    @Test
    fun `DA-01 Nextcloud default 00679E is in the light range and unchanged in light`() {
        val c = argb(0x00679E)
        assertEquals(41.0, ServerAccent.toLab(c).l, 2.0)
        val tones = assertNotNull(ServerAccent.tones(c))
        assertEquals(c, tones.light)
        assertTrue(ServerAccent.toLab(tones.dark).l in 64.5..80.5)
    }

    @Test
    fun `DA-01 yellow is darkened in light and keeps its lightness in dark`() {
        val tones = assertNotNull(ServerAccent.tones(argb(0xFFFF00)))
        assertTrue(ServerAccent.toLab(tones.light).l in 29.5..50.5)
        assertTrue(ServerAccent.toLab(tones.dark).l in 64.5..80.5)
    }

    @Test
    fun `DA-01 navy is lightened in light range and in dark range`() {
        val tones = assertNotNull(ServerAccent.tones(argb(0x000080)))
        assertTrue(ServerAccent.toLab(tones.light).l in 29.5..50.5)
        assertTrue(ServerAccent.toLab(tones.dark).l in 64.5..80.5)
    }

    @Test
    fun `DA-01 red gets tones in both ranges`() {
        val tones = assertNotNull(ServerAccent.tones(argb(0xFF0000)))
        assertTrue(ServerAccent.toLab(tones.light).l in 29.5..50.5)
        assertTrue(ServerAccent.toLab(tones.dark).l in 64.5..80.5)
    }

    @Test
    fun `DA-01 neutral colours give null`() {
        for (c in listOf(0x000000, 0xFFFFFF, 0x808080, 0x777777, 0x222222, 0xEEEEEE)) {
            assertNull(ServerAccent.tones(argb(c)), "neutral ${Integer.toHexString(c)}")
        }
    }

    @Test
    fun `DA-01 a slightly tinted grey below the chroma limit gives null`() {
        val c = argb(0x7A7F80)
        assertTrue(ServerAccent.toLab(c).chroma < ServerAccent.MIN_CHROMA)
        assertNull(ServerAccent.tones(c))
    }

    @Test
    fun `DA-01 tones are opaque, in the L ranges and keep the hue`() {
        var checked = 0
        for (c in sweep) {
            val lab = ServerAccent.toLab(c)
            val tones = ServerAccent.tones(c)
            if (lab.chroma < ServerAccent.MIN_CHROMA) {
                assertNull(tones)
                continue
            }
            checked++
            assertNotNull(tones)
            for ((tone, range) in listOf(tones.light to ServerAccent.LIGHT_L, tones.dark to ServerAccent.DARK_L)) {
                assertEquals(0xFF, tone ushr 24)
                val t = ServerAccent.toLab(tone)
                assertTrue(t.l in (range.start - 1.0)..(range.endInclusive + 1.0), "L* ${t.l} of ${Integer.toHexString(c)}")
                // Hue is only stable while the tone keeps enough chroma.
                if (t.chroma > 6.0) {
                    assertTrue(hueDiff(lab.hue, t.hue) <= 3.0, "hue ${lab.hue} -> ${t.hue} of ${Integer.toHexString(c)}")
                }
            }
        }
        assertTrue(checked > 50)
    }

    @Test
    fun `DA-01 extreme saturated colours stay in sRGB and keep chroma where possible`() {
        for (c in listOf(0xFF0000, 0x00FF00, 0x0000FF, 0x00FFFF, 0xFF00FF, 0xFFFF00)) {
            val tones = assertNotNull(ServerAccent.tones(argb(c)))
            for (tone in listOf(tones.light, tones.dark)) {
                assertEquals(0xFF, tone ushr 24)
                assertTrue(ServerAccent.toLab(tone).chroma > 10.0, "chroma kept for ${Integer.toHexString(c)}")
            }
        }
    }

    @Test
    fun `DA-01 an in-range colour keeps exactly its value in the matching theme`() {
        // L* of 0082C9 is about 51.5 (just above the light range), 00679E about 41.
        val c = argb(0x00679E)
        assertEquals(c, ServerAccent.tones(c)?.light)
    }

    @Test
    fun `DA-01 tones reach 4,5 to 1 against the backgrounds after darkening like the accent derivation`() {
        for (c in sweep) {
            val tones = ServerAccent.tones(c) ?: continue
            val light = towards(tones.light, 0xFF000000.toInt()) { ColorMath.contrastRatio(it, white) >= 4.5 }
            val dark = towards(tones.dark, white) { ColorMath.contrastRatio(it, bgDark) >= 4.5 }
            assertTrue(ColorMath.contrastRatio(light, white) >= 4.5, "light ${Integer.toHexString(c)}")
            assertTrue(ColorMath.contrastRatio(dark, bgDark) >= 4.5, "dark ${Integer.toHexString(c)}")
        }
    }

    @Test
    fun `DA-01 raw dark tones already reach 4,5 to 1 on the dark background`() {
        for (c in sweep) {
            val tones = ServerAccent.tones(c) ?: continue
            assertTrue(ColorMath.contrastRatio(tones.dark, bgDark) >= 4.5, "dark ${Integer.toHexString(c)}")
        }
    }

    /** Test copy of the stepwise move of the accent derivation (4 % steps towards [target]). */
    private fun towards(start: Int, target: Int, ok: (Int) -> Boolean): Int {
        var fraction = 0.0
        var color = start
        while (!ok(color) && fraction < 1.0) {
            fraction += 0.04
            color = ColorMath.mix(start, target, fraction)
        }
        return color
    }
}
