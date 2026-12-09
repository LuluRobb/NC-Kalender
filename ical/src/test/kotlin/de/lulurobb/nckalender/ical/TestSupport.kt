package de.lulurobb.nckalender.ical

import java.io.File

/** Test data under src/test/resources/ics (synthetic files only). */
object IcsFixtures {

    private val directory: File =
        File(requireNotNull(IcsFixtures::class.java.getResource("/ics")) { "ics resources missing" }.toURI())

    /** File names of all fixtures, sorted. */
    fun names(): List<String> =
        directory.listFiles { file -> file.isFile && file.extension == "ics" }!!.map { it.name }.sorted()

    /** Fixture text with the line ends as stored in the working tree (LF). */
    fun read(name: String): String = File(directory, name).readBytes().toString(Charsets.UTF_8)
}

/** Unifies all line end forms (CRLF, LF, CR) to CRLF. */
fun String.withCrlf(): String = replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\r\n")

/** Splits written text into its physical lines (the text must use CRLF). */
fun String.physicalLines(): List<String> = removeSuffix("\r\n").split("\r\n")
