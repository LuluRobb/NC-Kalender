package de.lulurobb.nckalender.model.event

/**
 * The own colour of an event (TE-05, RFC 7986 `COLOR`) and its palette: the eight colours of the calendar colour sheet (DESIGN 2.1, `PAL`),
 * each written as the CSS3 colour name the Nextcloud web calendar understands. A value of another program (any CSS3 name, `#rgb`,
 * `#rrggbb`) is kept as it is in the text (TE-13) and shown with the nearest palette colour ([displayArgb], [paletteIndexOf]).
 */
object EventColors {
    /** One palette entry: the value written to `COLOR` and the opaque ARGB it stands for. */
    class Entry(val cssName: String, val argb: Int)

    val PALETTE: List<Entry> = listOf(
        Entry("royalblue", 0xFF2D6FD6.toInt()),
        Entry("seagreen", 0xFF23824A.toInt()),
        Entry("chocolate", 0xFFE07A1F.toInt()),
        Entry("slateblue", 0xFF7E57C2.toInt()),
        Entry("crimson", 0xFFD6336C.toInt()),
        Entry("teal", 0xFF0F7C84.toInt()),
        Entry("sienna", 0xFF9A6B4A.toInt()),
        Entry("slategray", 0xFF66707A.toInt()),
    )

    /** The RGB (opaque ARGB) of a `COLOR` value, or null if it is neither a CSS3 name nor a hex colour. */
    fun parse(value: String?): Int? {
        val text = value?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return null
        if (text.startsWith("#")) return parseHex(text.substring(1))
        return CSS_NAMES[text]
    }

    /** The palette index nearest to [value], or null if [value] cannot be read. An exact palette name gives its own index. */
    fun paletteIndexOf(value: String?): Int? {
        val text = value?.trim()?.lowercase().orEmpty()
        PALETTE.indexOfFirst { it.cssName == text }.let { if (it >= 0) return it }
        val rgb = parse(text) ?: return null
        return PALETTE.indices.minByOrNull { distance(PALETTE[it].argb, rgb) }
    }

    /** The colour the views show for [value]: the nearest palette colour, null if [value] is null or unreadable (then the calendar colour applies). */
    fun displayArgb(value: String?): Int? = paletteIndexOf(value)?.let { PALETTE[it].argb }

    private fun distance(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return dr * dr + dg * dg + db * db
    }

    private fun parseHex(hex: String): Int? {
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' }) return null
        val full = when (hex.length) {
            3 -> hex.map { "$it$it" }.joinToString("")
            6 -> hex
            else -> return null
        }
        return 0xFF000000.toInt() or full.toInt(16)
    }

    private val CSS_NAMES: Map<String, Int> = (
        "aliceblue f0f8ff,antiquewhite faebd7,aqua 00ffff,aquamarine 7fffd4,azure f0ffff,beige f5f5dc,bisque ffe4c4,black 000000," +
            "blanchedalmond ffebcd,blue 0000ff,blueviolet 8a2be2,brown a52a2a,burlywood deb887,cadetblue 5f9ea0,chartreuse 7fff00," +
            "chocolate d2691e,coral ff7f50,cornflowerblue 6495ed,cornsilk fff8dc,crimson dc143c,cyan 00ffff,darkblue 00008b," +
            "darkcyan 008b8b,darkgoldenrod b8860b,darkgray a9a9a9,darkgreen 006400,darkgrey a9a9a9,darkkhaki bdb76b,darkmagenta 8b008b," +
            "darkolivegreen 556b2f,darkorange ff8c00,darkorchid 9932cc,darkred 8b0000,darksalmon e9967a,darkseagreen 8fbc8f," +
            "darkslateblue 483d8b,darkslategray 2f4f4f,darkslategrey 2f4f4f,darkturquoise 00ced1,darkviolet 9400d3,deeppink ff1493," +
            "deepskyblue 00bfff,dimgray 696969,dimgrey 696969,dodgerblue 1e90ff,firebrick b22222,floralwhite fffaf0,forestgreen 228b22," +
            "fuchsia ff00ff,gainsboro dcdcdc,ghostwhite f8f8ff,gold ffd700,goldenrod daa520,gray 808080,green 008000,greenyellow adff2f," +
            "grey 808080,honeydew f0fff0,hotpink ff69b4,indianred cd5c5c,indigo 4b0082,ivory fffff0,khaki f0e68c,lavender e6e6fa," +
            "lavenderblush fff0f5,lawngreen 7cfc00,lemonchiffon fffacd,lightblue add8e6,lightcoral f08080,lightcyan e0ffff," +
            "lightgoldenrodyellow fafad2,lightgray d3d3d3,lightgreen 90ee90,lightgrey d3d3d3,lightpink ffb6c1,lightsalmon ffa07a," +
            "lightseagreen 20b2aa,lightskyblue 87cefa,lightslategray 778899,lightslategrey 778899,lightsteelblue b0c4de,lightyellow ffffe0," +
            "lime 00ff00,limegreen 32cd32,linen faf0e6,magenta ff00ff,maroon 800000,mediumaquamarine 66cdaa,mediumblue 0000cd," +
            "mediumorchid ba55d3,mediumpurple 9370db,mediumseagreen 3cb371,mediumslateblue 7b68ee,mediumspringgreen 00fa9a," +
            "mediumturquoise 48d1cc,mediumvioletred c71585,midnightblue 191970,mintcream f5fffa,mistyrose ffe4e1,moccasin ffe4b5," +
            "navajowhite ffdead,navy 000080,oldlace fdf5e6,olive 808000,olivedrab 6b8e23,orange ffa500,orangered ff4500,orchid da70d6," +
            "palegoldenrod eee8aa,palegreen 98fb98,paleturquoise afeeee,palevioletred db7093,papayawhip ffefd5,peachpuff ffdab9,peru cd853f," +
            "pink ffc0cb,plum dda0dd,powderblue b0e0e6,purple 800080,rebeccapurple 663399,red ff0000,rosybrown bc8f8f,royalblue 4169e1," +
            "saddlebrown 8b4513,salmon fa8072,sandybrown f4a460,seagreen 2e8b57,seashell fff5ee,sienna a0522d,silver c0c0c0,skyblue 87ceeb," +
            "slateblue 6a5acd,slategray 708090,slategrey 708090,snow fffafa,springgreen 00ff7f,steelblue 4682b4,tan d2b48c,teal 008080," +
            "thistle d8bfd8,tomato ff6347,turquoise 40e0d0,violet ee82ee,wheat f5deb3,white ffffff,whitesmoke f5f5f5,yellow ffff00," +
            "yellowgreen 9acd32"
        ).split(",").associate { entry ->
        val (name, hex) = entry.split(" ")
        name to (0xFF000000.toInt() or hex.toInt(16))
    }
}
