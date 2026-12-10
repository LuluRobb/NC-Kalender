// Pure Kotlin iCalendar handling: lossless text tree, values, time zones, recurrence,
// event reading and minimal editing. No Android dependency, tested on the JVM.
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
    api(project(":model"))
    implementation(libs.lib.recur)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    // Same getIDForWindowsID API as android.icu on the device (TE-12); tests only.
    testImplementation(libs.icu4j)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "512m"
    maxParallelForks = 1
}
