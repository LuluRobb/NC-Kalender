package de.lulurobb.nckalender.ui.importing

import de.lulurobb.nckalender.model.importing.ImportProblem
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImportFilesTest {

    private val umlauts = "Zahnarzt in Köln, Straße Äpfel Öl Übung"

    @Test
    fun `a UTF-8 file with umlauts is read as it is`() {
        assertEquals(umlauts, ImportFiles.decode(umlauts.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `a UTF-8 byte order mark is removed (IM-01)`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "BEGIN:VCALENDAR $umlauts".toByteArray(Charsets.UTF_8)
        assertEquals("BEGIN:VCALENDAR $umlauts", ImportFiles.decode(bytes))
    }

    @Test
    fun `a UTF-16 file with a byte order mark is read`() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + umlauts.toByteArray(Charsets.UTF_16LE)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + umlauts.toByteArray(Charsets.UTF_16BE)
        assertEquals(umlauts, ImportFiles.decode(le))
        assertEquals(umlauts, ImportFiles.decode(be))
    }

    @Test
    fun `bytes that are not valid UTF-8 are read as windows-1252`() {
        val bytes = umlauts.toByteArray(Charset1252)
        assertEquals(umlauts, ImportFiles.decode(bytes))
        // the euro sign exists only in windows-1252, not in ISO-8859-1
        assertEquals("5 \u20AC", ImportFiles.decode(byteArrayOf('5'.code.toByte(), ' '.code.toByte(), 0x80.toByte())))
    }

    @Test
    fun `an empty file gives an empty text`() {
        assertEquals("", ImportFiles.decode(ByteArray(0)))
        val source = ImportFiles.read(ByteArrayInputStream(ByteArray(0)), "leer.ics")
        assertEquals("", source.text)
        assertNull(source.problem)
    }

    @Test
    fun `a file is read with its name`() {
        val source = ImportFiles.read(ByteArrayInputStream(umlauts.toByteArray()), "fahrkarte.ics")
        assertEquals(umlauts, source.text)
        assertEquals("fahrkarte.ics", source.fileName)
        assertNull(source.problem)
    }

    @Test
    fun `a file of exactly the limit is read, one byte more is too large (IM-02)`() {
        val atLimit = ImportFiles.read(ByteArrayInputStream(ByteArray(ImportFiles.MAX_BYTES) { 'a'.code.toByte() }), "a.ics")
        assertNull(atLimit.problem)
        assertEquals(ImportFiles.MAX_BYTES, atLimit.text.length)
        val over = ImportFiles.read(ByteArrayInputStream(ByteArray(ImportFiles.MAX_BYTES + 1) { 'a'.code.toByte() }), "b.ics")
        assertEquals(ImportProblem.TOO_LARGE, over.problem)
        assertEquals("", over.text)
        assertEquals("b.ics", over.fileName)
    }

    @Test
    fun `reading stops at the limit and does not read an endless stream`() {
        var delivered = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 'a'.code.also { delivered++ }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                delivered += len
                return len
            }
        }
        val source = ImportFiles.read(endless, null)
        assertEquals(ImportProblem.TOO_LARGE, source.problem)
        assertTrue(delivered < ImportFiles.MAX_BYTES * 2L, "read $delivered bytes")
    }

    @Test
    fun `a stream that cannot be opened or read is unreadable and the stream is closed`() {
        assertEquals(ImportProblem.UNREADABLE, ImportFiles.read(null, "x.ics").problem)
        var closed = false
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("gone")

            override fun close() {
                closed = true
            }
        }
        assertEquals(ImportProblem.UNREADABLE, ImportFiles.read(broken, "x.ics").problem)
        assertTrue(closed)
        val denied = object : InputStream() {
            override fun read(): Int = throw SecurityException("no permission")
        }
        assertEquals(ImportProblem.UNREADABLE, ImportFiles.read(denied, "x.ics").problem)
    }

    private companion object {
        val Charset1252: java.nio.charset.Charset = java.nio.charset.Charset.forName("windows-1252")
    }

    @Test
    fun `a runtime exception of a foreign stream gives UNREADABLE`() {
        val stream = object : InputStream() {
            override fun read(): Int = throw IllegalStateException("provider died")
            override fun read(b: ByteArray): Int = throw IllegalStateException("provider died")
        }
        val source = ImportFiles.read(stream, "a.ics")
        assertEquals(de.lulurobb.nckalender.model.importing.ImportProblem.UNREADABLE, source.problem)
    }
}
