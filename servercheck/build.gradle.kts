// Live server check suite against a real Nextcloud test server (docs/servertest-plan.md).
// NOT part of `gradlew test`: the live checks are tagged "live" and excluded there, they run only through
// the task `serverCheck`. Configuration comes from %USERPROFILE%\.nck\server-check.properties (outside the repo);
// without that file every check is skipped. Raw answers go to servercheck/recorded/ (git-ignored, sanitized).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // Compile against the JDK 17 API only (the app runs on Android 13, API 33): newer java.time members do not exist there.
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

dependencies {
    testImplementation(project(":remote"))
    testImplementation(project(":ical"))
    testImplementation(project(":model"))
    testImplementation(libs.okhttp)
    testImplementation(libs.kxml2)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// `gradlew test` runs only the offline unit tests (configuration, masking, skip logic). The live checks carry the
// JUnit tag "live" and are excluded here, so `test` never talks to a server.
tasks.test {
    useJUnitPlatform {
        excludeTags("live")
    }
}

val serverCheck by tasks.registering(Test::class) {
    group = "verification"
    description = "Runs the live checks against the Nextcloud test server of server-check.properties."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("live")
    }
    maxHeapSize = "512m"
    maxParallelForks = 1
    outputs.upToDateWhen { false }
    systemProperty("nck.servercheck.recorded", layout.projectDirectory.dir("recorded").asFile.absolutePath)
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}
