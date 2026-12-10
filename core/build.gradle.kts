// Pure Kotlin business logic without Android: sync engine and queue, local store access,
// occurrences, reminder planning, event service, account. Defines the ports that :platform
// implements. Tested on the JVM against a real SQLite database and fakes.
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
    api(libs.kotlinx.coroutines.core)
    implementation(project(":ical"))
    implementation(project(":remote"))
    implementation(project(":store"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.sqldelight.sqlite.driver)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.kxml2)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "512m"
    maxParallelForks = 1
}
