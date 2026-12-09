// Pure Kotlin database layer: SQLDelight schema, migrations and generated queries.
// Knows no other project module. Tests run against real SQLite through the JDBC driver.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.sqldelight)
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

sqldelight {
    databases {
        create("NcDatabase") {
            packageName.set("de.lulurobb.nckalender.store.db")
            // Android 13 ships SQLite 3.32; the 3.30 dialect rejects newer syntax at compile time.
            dialect(libs.sqldelight.dialect.sqlite330)
            schemaOutputDirectory.set(file("src/main/sqldelight/databases"))
            verifyMigrations.set(true)
        }
    }
}

dependencies {
    api(libs.sqldelight.runtime)
    api(libs.sqldelight.coroutines)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.sqldelight.sqlite.driver)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "512m"
    maxParallelForks = 1
}
