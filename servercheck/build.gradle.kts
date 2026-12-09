// Live server check suite against a real Nextcloud test server (docs/servertest-plan.md).
// NOT part of `gradlew test`: the normal test task of this module is disabled, the checks run only through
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

// The plain test task stays off, so `gradlew test` never talks to a server.
tasks.test {
    enabled = false
}

val serverCheck by tasks.registering(Test::class) {
    group = "verification"
    description = "Runs the live checks against the Nextcloud test server of server-check.properties."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    maxHeapSize = "512m"
    maxParallelForks = 1
    outputs.upToDateWhen { false }
    systemProperty("nck.servercheck.recorded", layout.projectDirectory.dir("recorded").asFile.absolutePath)
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}
