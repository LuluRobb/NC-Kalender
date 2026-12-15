package de.lulurobb.nckalender.platform.avatar

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pure part of the normalizer; the decoding is tested on a device (`AvatarImageNormalizerDeviceTest`). */
class AvatarImageNormalizerTest {

    @Test
    fun `the sample size keeps the short side at 256 pixels or more`() {
        assertEquals(2, AvatarImageNormalizer.sampleSizeFor(512, 512))
        assertEquals(1, AvatarImageNormalizer.sampleSizeFor(511, 511))
        assertEquals(1, AvatarImageNormalizer.sampleSizeFor(100, 100))
        assertEquals(1, AvatarImageNormalizer.sampleSizeFor(511, 4000))
        assertEquals(2, AvatarImageNormalizer.sampleSizeFor(512, 4096))
        assertEquals(2, AvatarImageNormalizer.sampleSizeFor(1023, 1023))
        assertEquals(4, AvatarImageNormalizer.sampleSizeFor(1024, 2000))
        assertEquals(16, AvatarImageNormalizer.sampleSizeFor(4096, 4096))
        assertEquals(1, AvatarImageNormalizer.sampleSizeFor(4096, 64))
    }

    @Test
    fun `no sample size leaves a short side below 256 when the picture has at least 256`() {
        for (shortSide in 256..4096 step 7) {
            val sample = AvatarImageNormalizer.sampleSizeFor(shortSide, 4096)
            assert(shortSide / sample >= 256) { "$shortSide / $sample" }
        }
    }

    private val pngStart = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val pngEnd = byteArrayOf(0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())
    private val jpegStart = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    private val jpegEnd = byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    @Test
    fun `a PNG is complete only with its end chunk`() {
        val whole = pngStart + ByteArray(40) { 7 } + pngEnd

        assertTrue(AvatarImageNormalizer.isComplete(whole))
        assertFalse(AvatarImageNormalizer.isComplete(whole.copyOf(whole.size - 1)))
        assertFalse(AvatarImageNormalizer.isComplete(pngStart + ByteArray(40) { 7 }))
        assertFalse(AvatarImageNormalizer.isComplete(pngStart))
        assertFalse(AvatarImageNormalizer.isComplete(whole + byteArrayOf(0)))
    }

    @Test
    fun `a JPEG is complete with its end marker at the end, a little padding allowed`() {
        val whole = jpegStart + ByteArray(100) { 3 } + jpegEnd

        assertTrue(AvatarImageNormalizer.isComplete(whole))
        assertTrue(AvatarImageNormalizer.isComplete(whole + ByteArray(4)))
        assertFalse(AvatarImageNormalizer.isComplete(whole + ByteArray(40)))
        assertFalse(AvatarImageNormalizer.isComplete(jpegStart + ByteArray(100) { 3 }))
        assertFalse(AvatarImageNormalizer.isComplete(whole.copyOf(whole.size - 1)))
        assertFalse(AvatarImageNormalizer.isComplete(jpegStart))
    }

    @Test
    fun `other data is never complete`() {
        assertFalse(AvatarImageNormalizer.isComplete(ByteArray(0)))
        assertFalse(AvatarImageNormalizer.isComplete(ByteArray(64)))
        assertFalse(AvatarImageNormalizer.isComplete("GIF89a;".toByteArray()))
        assertFalse(AvatarImageNormalizer.isComplete("<svg/>".toByteArray()))
    }
}
