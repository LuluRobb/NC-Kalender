package de.lulurobb.nckalender.ui.importing

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.state.ImportSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Reads the file of an import into the text the platform takes (IM-01, IM-05, 10.1 step 2). Pure functions on streams and
 * bytes, so the size limit and the encoding are tested on the JVM; [ImportFileReader] is the thin Android part.
 */
object ImportFiles {

    /** The size limit in bytes, the same as the core (`IcsImportSplitter.MAX_BYTES`): a larger file is never read completely. */
    const val MAX_BYTES = 10_000_000

    private val UTF8: Charset = Charsets.UTF_8
    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")

    /**
     * The text of [bytes] (6.2): a byte order mark is removed (UTF-8, UTF-16); bytes that are valid UTF-8 are read as UTF-8, anything
     * else as windows-1252 (what Outlook-like senders write, a superset of ISO-8859-1 for letters).
     */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val skip = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        val body = ByteBuffer.wrap(bytes, skip, bytes.size - skip)
        return try {
            UTF8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(body)
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, skip, bytes.size - skip, WINDOWS_1252)
        }
    }

    /**
     * Reads [input] up to [MAX_BYTES] and returns the source of the import screen. A file above the limit gives
     * [ImportProblem.TOO_LARGE] (reading stops one byte after the limit), a read error [ImportProblem.UNREADABLE]; the text is empty then.
     * Blocking: call it off the main thread. [input] is closed.
     */
    fun read(input: InputStream?, fileName: String?): ImportSource {
        if (input == null) return ImportSource("", fileName, ImportProblem.UNREADABLE)
        return try {
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER)
                var total = 0
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_BYTES) return ImportSource("", fileName, ImportProblem.TOO_LARGE)
                    out.write(buffer, 0, count)
                }
                ImportSource(decode(out.toByteArray()), fileName)
            }
        } catch (_: IOException) {
            ImportSource("", fileName, ImportProblem.UNREADABLE)
        } catch (_: RuntimeException) {
            // SecurityException, IllegalStateException and the like from a foreign provider.
            ImportSource("", fileName, ImportProblem.UNREADABLE)
        }
    }

    private const val BUFFER = 16 * 1024
}

/**
 * Reads a picked or shared file through the content resolver (IM-01, IM-05), off the main thread. Never throws: a file that cannot
 * be opened or read (also a [RuntimeException] of a foreign provider) gives a source with [ImportProblem.UNREADABLE].
 */
class ImportFileReader(private val resolver: ContentResolver) {

    suspend fun read(uri: Uri): ImportSource = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val stream = try {
            resolver.openInputStream(uri)
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        ImportFiles.read(stream, name)
    }

    private fun displayName(uri: Uri): String? {
        val fromProvider = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: RuntimeException) {
            null
        }
        return (fromProvider ?: uri.lastPathSegment)?.takeIf { it.isNotBlank() }
    }
}
