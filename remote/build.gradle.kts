// Pure Kotlin HTTP clients: CalDAV, Login Flow v2, OCS and GitHub releases (OkHttp).
// Knows no other project module; :core maps its types to :model. Tested on the JVM with MockWebServer.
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
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)
    // Android ships org.xmlpull.v1 itself, so kxml2 must never reach the runtime classpath of the app.
    compileOnly(libs.kxml2)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kxml2)
    // Used without its JUnit 5 extension (JUnit 6 is in use): start and stop in @BeforeEach/@AfterEach.
    testImplementation(libs.okhttp.mockwebserver)
    // Test certificates (HeldCertificate, HandshakeCertificates): generated in memory, no key material on disk.
    testImplementation(libs.okhttp.tls)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "512m"
    maxParallelForks = 1
}
