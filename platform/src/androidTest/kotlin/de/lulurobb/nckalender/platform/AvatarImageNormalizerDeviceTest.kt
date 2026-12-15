package de.lulurobb.nckalender.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.lulurobb.nckalender.platform.avatar.AvatarImageNormalizer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.Random

/**
 * The profile picture normalizer on a real BitmapFactory (KO-12, architektur 16.16): PNG and JPEG in, a square 256 px PNG out;
 * oversized, truncated and non-image input gives null.
 */
@RunWith(AndroidJUnit4::class)
class AvatarImageNormalizerDeviceTest {

    private val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** A picture of [width] x [height] with the colour [paint] gives for each pixel, encoded as [format]. */
    private fun encode(width: Int, height: Int, format: Bitmap.CompressFormat, paint: (Int, Int) -> Int): ByteArray {
        val pixels = IntArray(width * height) { paint(it % width, it / width) }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            val out = ByteArrayOutputStream()
            check(bitmap.compress(format, 95, out))
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(bytes: ByteArray): Bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "not decodable" }

    private fun assertSquare256Png(result: ByteArray?): Bitmap {
        assertNotNull(result)
        assertArrayEquals(pngMagic, result!!.copyOf(8))
        val bitmap = decode(result)
        assertEquals(AvatarImageNormalizer.TARGET_SIZE, bitmap.width)
        assertEquals(AvatarImageNormalizer.TARGET_SIZE, bitmap.height)
        return bitmap
    }

    private fun solid(color: Int): (Int, Int) -> Int = { _, _ -> color }

    @Test
    fun a_square_PNG_becomes_a_256_px_PNG() {
        val result = AvatarImageNormalizer.normalize(encode(512, 512, Bitmap.CompressFormat.PNG, solid(Color.RED)))

        val bitmap = assertSquare256Png(result)
        assertEquals(Color.RED, bitmap.getPixel(128, 128))
    }

    @Test
    fun a_JPEG_becomes_a_256_px_PNG() {
        val result = AvatarImageNormalizer.normalize(encode(512, 512, Bitmap.CompressFormat.JPEG, solid(Color.BLUE)))

        val bitmap = assertSquare256Png(result)
        val pixel = bitmap.getPixel(128, 128)
        assertTrue("not blue: ${Integer.toHexString(pixel)}", Color.blue(pixel) > 200 && Color.red(pixel) < 40 && Color.green(pixel) < 40)
    }

    @Test
    fun a_small_picture_is_scaled_up_to_256_px() {
        assertSquare256Png(AvatarImageNormalizer.normalize(encode(100, 100, Bitmap.CompressFormat.PNG, solid(Color.GREEN))))
    }

    @Test
    fun a_wide_picture_is_cut_to_a_centred_square() {
        // 600 x 300: red at the left and right, a green band in the middle third (x 200..399). The centred square is x 150..449.
        val source = encode(600, 300, Bitmap.CompressFormat.PNG) { x, _ -> if (x in 200..399) Color.GREEN else Color.RED }

        val bitmap = assertSquare256Png(AvatarImageNormalizer.normalize(source))

        assertEquals(Color.GREEN, bitmap.getPixel(128, 128))
        assertEquals(Color.RED, bitmap.getPixel(4, 128))
        assertEquals(Color.RED, bitmap.getPixel(251, 128))
    }

    @Test
    fun a_tall_picture_is_cut_to_a_centred_square() {
        // 300 x 600: red at the top and bottom, a green band in the middle third (y 200..399).
        val source = encode(300, 600, Bitmap.CompressFormat.PNG) { _, y -> if (y in 200..399) Color.GREEN else Color.RED }

        val bitmap = assertSquare256Png(AvatarImageNormalizer.normalize(source))

        assertEquals(Color.GREEN, bitmap.getPixel(128, 128))
        assertEquals(Color.RED, bitmap.getPixel(128, 4))
        assertEquals(Color.RED, bitmap.getPixel(128, 251))
    }

    @Test
    fun transparency_of_a_PNG_stays() {
        val source = encode(512, 512, Bitmap.CompressFormat.PNG) { x, _ -> if (x < 256) Color.TRANSPARENT else Color.RED }

        val bitmap = assertSquare256Png(AvatarImageNormalizer.normalize(source))

        assertEquals(0, Color.alpha(bitmap.getPixel(10, 128)))
        assertEquals(255, Color.alpha(bitmap.getPixel(245, 128)))
    }

    @Test
    fun a_large_picture_is_sampled_down_while_decoding_and_still_comes_out_at_256_px() {
        assertSquare256Png(AvatarImageNormalizer.normalize(encode(2048, 2048, Bitmap.CompressFormat.PNG, solid(Color.MAGENTA))))
    }

    @Test
    fun a_side_of_exactly_4096_is_accepted_and_one_more_is_refused() {
        assertSquare256Png(AvatarImageNormalizer.normalize(encode(4096, 64, Bitmap.CompressFormat.PNG, solid(Color.RED))))
        assertSquare256Png(AvatarImageNormalizer.normalize(encode(64, 4096, Bitmap.CompressFormat.PNG, solid(Color.RED))))

        assertNull(AvatarImageNormalizer.normalize(encode(4097, 64, Bitmap.CompressFormat.PNG, solid(Color.RED))))
        assertNull(AvatarImageNormalizer.normalize(encode(64, 4097, Bitmap.CompressFormat.PNG, solid(Color.RED))))
        assertNull(AvatarImageNormalizer.normalize(encode(5000, 5000, Bitmap.CompressFormat.JPEG, solid(Color.RED))))
    }

    @Test
    fun a_truncated_PNG_gives_null() {
        val full = encode(512, 512, Bitmap.CompressFormat.PNG) { x, y -> Color.rgb(x % 256, y % 256, (x * y) % 256) }

        for (length in listOf(0, 7, 20, 33, full.size / 2, full.size - 20)) {
            assertNull("PNG cut at $length of ${full.size}", AvatarImageNormalizer.normalize(full.copyOf(length)))
        }
    }

    @Test
    fun a_truncated_JPEG_gives_null() {
        val full = encode(512, 512, Bitmap.CompressFormat.JPEG) { x, y -> Color.rgb(x % 256, y % 256, (x * y) % 256) }

        for (length in listOf(0, 2, 20, full.size / 2, full.size - 20)) {
            assertNull("JPEG cut at $length of ${full.size}", AvatarImageNormalizer.normalize(full.copyOf(length)))
        }
    }

    @Test
    fun bytes_that_are_no_picture_give_null() {
        val random = ByteArray(5000).also { Random(7).nextBytes(it) }
        val withMagic = pngMagic + random
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"/>".toByteArray()

        for (garbage in listOf(ByteArray(0), random, withMagic, svg, "not an image".toByteArray(), ByteArray(64))) {
            assertNull(AvatarImageNormalizer.normalize(garbage))
        }
    }
}
