package de.lulurobb.nckalender.remote.dav

import java.io.FilterInputStream
import java.io.InputStream
import java.net.ProtocolException

/** The body is longer than the limit. A [ProtocolException], so it is classified as a protocol failure without content. */
internal class AnswerTooLargeException : ProtocolException("answer too large")

/** Stops reading after [limit] bytes with an [AnswerTooLargeException]. */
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
        if (count > limit) throw AnswerTooLargeException()
    }
}
