package de.lulurobb.nckalender.remote.dav

import java.net.ProtocolException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LimitedInputStreamTest {

    @Test
    fun `data up to the limit is read, more is refused`() {
        val data = ByteArray(10) { it.toByte() }
        assertEquals(10, LimitedInputStream(data.inputStream(), 10).readBytes().size)
        assertFailsWith<ProtocolException> { LimitedInputStream(data.inputStream(), 9).readBytes() }
        assertFailsWith<ProtocolException> {
            val stream = LimitedInputStream(data.inputStream(), 3)
            repeat(4) { stream.read() }
        }
    }
}
