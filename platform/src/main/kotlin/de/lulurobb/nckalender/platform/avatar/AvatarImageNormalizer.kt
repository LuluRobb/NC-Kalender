package de.lulurobb.nckalender.platform.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/**
 * Turns the picture the server sent (PNG or JPEG, up to 512 px, checked by `:remote`) into the picture that is stored: a square
 * PNG of [TARGET_SIZE] pixels (KO-12, architektur 16.16). It runs when the answer is written, so the screens only ever decode
 * one small file.
 *
 * Steps: check that the data is a complete PNG or JPEG ([isComplete]: `BitmapFactory` would return the decoded top part of a
 * truncated picture as if it were whole); read the size without decoding pixels and refuse a picture with a side of 0 or above [MAX_DIMENSION]; decode with the
 * largest power-of-two `inSampleSize` that keeps the short side at [TARGET_SIZE] or more, as ARGB_8888; cut the largest centred
 * square; scale it to [TARGET_SIZE]; encode PNG; recycle every bitmap. A picture that cannot be decoded, a failed encoder and
 * a lack of memory all give null, and the caller keeps the old picture. Nothing is logged (SE-02).
 */
internal object AvatarImageNormalizer {
    /** Side length of the stored picture in pixels. */
    const val TARGET_SIZE = 256

    /** Largest width or height that is decoded at all; a bigger picture is refused before any pixel is read. */
    const val MAX_DIMENSION = 4096

    /** The normalized PNG for [bytes], or null when the picture is refused or cannot be processed. */
    fun normalize(bytes: ByteArray): ByteArray? =
        try {
            process(bytes)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }

    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

    /** The last chunk of every PNG: length 0, type `IEND`, and its fixed CRC. */
    private val PNG_END = byteArrayOf(0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())

    /** How far from the end of a JPEG its end-of-image marker (FF D9) may be, for a few bytes of padding some encoders append. */
    private const val JPEG_END_WINDOW = 16

    /**
     * True when [bytes] start like a PNG and end with its `IEND` chunk, or start like a JPEG and have the end-of-image marker
     * at the end (a few bytes of padding allowed). Anything else (a cut-off download, another format) is not a complete picture.
     */
    fun isComplete(bytes: ByteArray): Boolean =
        when {
            startsWith(bytes, PNG_MAGIC) -> bytes.size >= PNG_MAGIC.size + PNG_END.size && endsWith(bytes, PNG_END)
            startsWith(bytes, JPEG_MAGIC) -> {
                val from = maxOf(JPEG_MAGIC.size, bytes.size - JPEG_END_WINDOW)
                (from until bytes.size - 1).any { bytes[it] == 0xFF.toByte() && bytes[it + 1] == 0xD9.toByte() }
            }
            else -> false
        }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }

    private fun endsWith(bytes: ByteArray, suffix: ByteArray): Boolean =
        bytes.size >= suffix.size && suffix.indices.all { bytes[bytes.size - suffix.size + it] == suffix[it] }

    /** The largest power of two that keeps the short side of a [width] x [height] picture at [TARGET_SIZE] or more (at least 1). */
    fun sampleSizeFor(width: Int, height: Int): Int {
        val shortSide = minOf(width, height)
        var sample = 1
        while (shortSide / (sample * 2) >= TARGET_SIZE) sample *= 2
        return sample
    }

    private fun process(bytes: ByteArray): ByteArray? {
        if (!isComplete(bytes)) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(width, height)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val created = mutableListOf(decoded)
        try {
            val side = minOf(decoded.width, decoded.height)
            if (side <= 0) return null
            val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
            created += square
            val scaled = Bitmap.createScaledBitmap(square, TARGET_SIZE, TARGET_SIZE, true)
            created += scaled
            val out = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            return out.toByteArray()
        } finally {
            // The calls above may return their input unchanged, so recycle each bitmap once.
            created.distinct().forEach { if (!it.isRecycled) it.recycle() }
        }
    }
}
