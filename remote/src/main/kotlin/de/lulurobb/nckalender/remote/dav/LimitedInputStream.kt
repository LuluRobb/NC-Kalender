package de.lulurobb.nckalender.remote.dav

import java.io.FilterInputStream
import java.io.InputStream
import java.net.ProtocolException

/** Stops reading after [limit] bytes with a [ProtocolException] (classified as a protocol failure, no content kept). */
internal class LimitedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) add(1)
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val n = super.read(buffer, offset, length)
        if (n > 0) add(n.toLong())
        return n
    }

    private fun add(n: Long) {
        count += n
        if (count > limit) throw ProtocolException("answer too large")
    }
}
