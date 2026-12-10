package de.lulurobb.nckalender.core.store

import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The objects folder (5.2): only "directories cannot be opened here" is ignored when the name is made durable. */
class ObjectFilesTest {

    private val root: File = Files.createTempDirectory("nck-objectfiles").toFile()
    private val dir = File(root, "objects")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun `a file is written and read back with the default directory sync of this platform`() {
        val files = ObjectFiles(dir)
        val name = files.write("hello")
        assertEquals("hello", files.read(name))
    }

    @Test
    fun `a platform that cannot open a directory does not fail the write`() {
        val denied = ObjectFiles(dir) { throw AccessDeniedException("dir") }
        assertEquals("a", denied.read(denied.write("a")))
        val unsupported = ObjectFiles(dir) { throw UnsupportedOperationException() }
        assertEquals("b", unsupported.read(unsupported.write("b")))
    }

    @Test
    fun `a real I-O error is thrown and leaves no file behind`() {
        val broken = ObjectFiles(dir) { throw IOException("disk") }
        assertFailsWith<IOException> { broken.write("x") }
        assertTrue(dir.listFiles().orEmpty().isEmpty(), "left: ${dir.list()?.toList()}")
    }
}
