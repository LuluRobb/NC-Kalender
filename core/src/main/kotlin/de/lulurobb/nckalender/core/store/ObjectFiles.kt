package de.lulurobb.nckalender.core.store

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * The folder for objects over 1 MB (5.2, `noBackupFilesDir/objects/`). Every write creates a new file with a
 * random name, so a file is never changed in place: the database row names the current file, and the old
 * file is deleted only after the transaction that switched the row has committed.
 *
 * Files are written to a temporary name first and moved into place, so a crash never leaves a half file
 * under a name the database refers to.
 */
internal class ObjectFiles(
    private val directory: File,
    private val forceDirectory: (Path) -> Unit = ::forceDirectoryToDisk,
) {

    /** Writes [text] as UTF-8 into a new file and returns its name (not the path). */
    fun write(text: String): String {
        Files.createDirectories(directory.toPath())
        val name = UUID.randomUUID().toString() + EXTENSION
        val temporary = File(directory, name + TEMP_SUFFIX)
        val target = File(directory, name)
        try {
            FileOutputStream(temporary).use { out ->
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                // The row that names this file is committed later: make sure the bytes are on disk before the rename.
                out.fd.sync()
            }
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            temporary.delete()
            throw e
        }
        try {
            syncDirectory()
        } catch (e: IOException) {
            // A real I/O error: the name is not durable, so the caller must not rely on the file. Remove it again.
            target.delete()
            throw e
        }
        return name
    }

    /**
     * Writes the directory entry of the new file to disk, so the name survives a crash. Only the case "this platform does
     * not allow opening a directory" is ignored (Windows answers with an access denied error, some systems with an
     * unsupported operation); Android and Linux support it. Every other I/O error is thrown.
     */
    private fun syncDirectory() {
        try {
            forceDirectory(directory.toPath())
        } catch (_: AccessDeniedException) {
            // Not supported here: the file itself was synced before the rename.
        } catch (_: UnsupportedOperationException) {
            // Same.
        }
    }

    /** Reads the file [name]. @throws IOException when it does not exist or cannot be read. */
    fun read(name: String): String = fileOf(name).readText(StandardCharsets.UTF_8)

    /** Deletes the file [name]; a missing file is fine. */
    fun delete(name: String) {
        fileOf(name).delete()
    }

    /** Name and last modification time (epoch milliseconds) of all files in the folder, including leftover temporary files. */
    fun entries(): List<Pair<String, Long>> =
        directory.listFiles()?.map { it.name to it.lastModified() }.orEmpty()

    private fun fileOf(name: String): File {
        require(name.isNotEmpty() && File(name).name == name) { "Not a plain file name" }
        return File(directory, name)
    }

    private companion object {
        const val EXTENSION = ".ics"
        const val TEMP_SUFFIX = ".tmp"
    }
}

/** Opens the directory and forces its entries to disk. Throws on platforms that do not allow opening a directory. */
private fun forceDirectoryToDisk(directory: Path) {
    FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
}
