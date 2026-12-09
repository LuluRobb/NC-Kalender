package de.lulurobb.nckalender

import java.io.File

/** Helpers shared by the source and asset tests, which look at the repository files. */
internal object RepoFiles {

    /** The repository root: the closest parent of the working directory that has settings.gradle.kts. */
    val root: File = generateSequence(File(requireNotNull(System.getProperty("user.dir"))).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    /** All modules: folders of the repository root that have a build.gradle.kts. */
    val modules: List<File> = root.listFiles { file -> file.isDirectory && File(file, "build.gradle.kts").isFile }
        .orEmpty()
        .sortedBy { it.name }
}
