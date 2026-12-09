// Android library with the platform glue of the app: database driver, keystore credentials,
// settings, network state, WorkManager workers, alarms, notifications, installer. It implements
// the ports of :core; :app wires it to the screens through NcPlatform.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "de.lulurobb.nckalender.platform"
    compileSdk = 37

    defaultConfig {
        minSdk = 33
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core"))
    implementation(project(":remote"))
    implementation(project(":store"))
    implementation(project(":ical"))
    // StateFlow and suspend functions are part of the public API of NcPlatform.
    api(libs.kotlinx.coroutines.android)
    // Periodic and one-off background sync (SY-05, SY-06).
    implementation(libs.androidx.work.runtime)
    implementation(libs.sqldelight.android.driver)
    // Custom Tab for Login Flow v2 (KO-02).
    implementation(libs.androidx.browser)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
