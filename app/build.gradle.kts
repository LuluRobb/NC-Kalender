// NC Kalender Android app. AGP 9 compiles Kotlin itself (built-in Kotlin),
// so only the Compose compiler plugin is applied in addition to the Android plugin.
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing. Each value comes from an NCK_* environment variable (CI) or from
// keystore.properties in the repo root (local builds, never committed). Without any value the
// release APK stays unsigned. No key is created or stored by the project.
// keystore.properties is a Java properties file: a backslash starts an escape sequence, so paths
// in storeFile and devStoreFile must use forward slashes (C:/keys/release.jks, never C:\keys\...).
// A relative path is resolved against the repo root.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun signingValue(env: String, property: String): String? =
    providers.environmentVariable(env).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }

val releaseSigning = mapOf(
    "storeFile" to signingValue("NCK_KEYSTORE_FILE", "storeFile"),
    "storePassword" to signingValue("NCK_KEYSTORE_PASSWORD", "storePassword"),
    "keyAlias" to signingValue("NCK_KEY_ALIAS", "keyAlias"),
    "keyPassword" to signingValue("NCK_KEY_PASSWORD", "keyPassword"),
)
val hasReleaseSigning = releaseSigning.values.all { it != null }
if (!hasReleaseSigning && releaseSigning.values.any { it != null }) {
    val missing = releaseSigning.filterValues { it == null }.keys
    throw GradleException("Release signing is incomplete, missing: ${missing.joinToString()}")
}
if (hasReleaseSigning) {
    // Fail early with a clear message instead of deep inside the signing task.
    val storeFile = rootProject.file(releaseSigning.getValue("storeFile")!!)
    if (!storeFile.isFile) {
        throw GradleException("Release signing: storeFile '$storeFile' does not exist")
    }
}

// Dev signing for the "dev" build type (dev channel, installs next to the release app). Own key, own
// names: NCK_DEV_* environment variables (GitHub environment "dev") or the dev* entries of
// keystore.properties. It never falls back to the release values. Without any value the dev APK is
// signed with the debug key, so it still installs on an emulator. NCK_REQUIRE_DEV_SIGNING=true (set
// by the dev workflow) makes missing values fatal, so CI can never publish a debug-signed dev APK.
val devSigning = mapOf(
    "storeFile" to signingValue("NCK_DEV_KEYSTORE_FILE", "devStoreFile"),
    "storePassword" to signingValue("NCK_DEV_KEYSTORE_PASSWORD", "devStorePassword"),
    "keyAlias" to signingValue("NCK_DEV_KEY_ALIAS", "devKeyAlias"),
    "keyPassword" to signingValue("NCK_DEV_KEY_PASSWORD", "devKeyPassword"),
)
val hasDevSigning = devSigning.values.all { it != null }
val requireDevSigning = providers.environmentVariable("NCK_REQUIRE_DEV_SIGNING").orNull == "true"
if (!hasDevSigning && (requireDevSigning || devSigning.values.any { it != null })) {
    val missing = devSigning.filterValues { it == null }.keys
    throw GradleException("Dev signing is incomplete or required, missing: ${missing.joinToString()}")
}
if (hasDevSigning) {
    val storeFile = rootProject.file(devSigning.getValue("storeFile")!!)
    if (!storeFile.isFile) {
        throw GradleException("Dev signing: storeFile '$storeFile' does not exist")
    }
}

// Versioning. The base version (x.y.z) is maintained by hand and is the only thing a release
// shows: versionName = <base>. Keep the line below exactly as `val baseVersion = "x.y.z"`,
// release tooling reads it. CI passes its run number as NCK_BUILD_NUMBER: versionCode = N.
// Local builds have no build number: versionCode 1, versionName <base>-dev.
// The "dev" build type keeps the same versionCode but names its version <base>-dev.N
// (e.g. 0.1.0-dev.7), or <base>-dev without a build number (see androidComponents below).
val baseVersion = "0.1.0"
val buildNumber: Int? = providers.environmentVariable("NCK_BUILD_NUMBER").orNull
    ?.takeIf { it.isNotBlank() }
    ?.let { raw ->
        raw.toIntOrNull()?.takeIf { it > 0 }
            ?: throw GradleException("NCK_BUILD_NUMBER must be a positive integer, got '$raw'")
    }

// Build info for the About screen. CI provides the commit as GITHUB_SHA and the build time as
// NCK_BUILD_TIME (UTC, ISO-8601). Local builds have neither: both stay empty, so nothing changes
// from build to build. No git call and no clock here, which keeps the Gradle task inputs stable.
val buildCommit: String = providers.environmentVariable("GITHUB_SHA").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.also { raw ->
        if (!Regex("[0-9a-fA-F]{7,64}").matches(raw)) throw GradleException("GITHUB_SHA must be a hex commit id, got '$raw'")
    }
    ?.lowercase()
    .orEmpty()
val buildTime: String = providers.environmentVariable("NCK_BUILD_TIME").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.also { raw ->
        try {
            Instant.parse(raw)
        } catch (e: DateTimeParseException) {
            throw GradleException("NCK_BUILD_TIME must be an ISO-8601 instant like 2026-12-09T12:00:00Z, got '$raw'")
        }
    }
    .orEmpty()

// GitHub repository for the update check (UP-01), form owner/repo. Empty = update check off.
// Gradle property nck.updateRepo or environment variable NCK_UPDATE_REPO; the repository does not exist yet.
val updateRepo: String = (
    providers.gradleProperty("nck.updateRepo").orNull
        ?: providers.environmentVariable("NCK_UPDATE_REPO").orNull
    )
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?.also { raw ->
        if (!Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+").matches(raw)) {
            throw GradleException("nck.updateRepo / NCK_UPDATE_REPO must look like owner/repo, got '$raw'")
        }
    }
    .orEmpty()

android {
    namespace = "de.lulurobb.nckalender"
    compileSdk = 37

    defaultConfig {
        applicationId = "de.lulurobb.nckalender"
        minSdk = 33
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = buildNumber ?: 1
        // The release name is the plain base version, the build number only lives in versionCode.
        versionName = if (buildNumber != null) baseVersion else "$baseVersion-dev"
        // Empty for local builds (see buildCommit above).
        buildConfigField("String", "COMMIT", "\"$buildCommit\"")
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                // Relative paths are resolved against the repo root.
                storeFile = rootProject.file(releaseSigning.getValue("storeFile")!!)
                storePassword = releaseSigning.getValue("storePassword")
                keyAlias = releaseSigning.getValue("keyAlias")
                keyPassword = releaseSigning.getValue("keyPassword")
            }
        }
        if (hasDevSigning) {
            create("dev") {
                storeFile = rootProject.file(devSigning.getValue("storeFile")!!)
                storePassword = devSigning.getValue("storePassword")
                keyAlias = devSigning.getValue("keyAlias")
                keyPassword = devSigning.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8: code shrinking and optimization plus resource shrinking. No obfuscation
            // (see proguard-rules.pro). Keep rules live next to the code that needs them.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            // The map library (TE-03) ships its native code per ABI, about 8 to 11 MB each. Release and dev APKs
            // carry arm64-v8a only (every current phone, owner decision 10.12.2026); the dev build type copies this
            // through initWith. The debug build stays unfiltered so the x86_64 emulator can run the map.
            ndk { abiFilters += "arm64-v8a" }
        }
        // Test builds of the dev channel: same R8 setup and keep rules as release, but a separate app
        // (suffix .dev, name "NC Kalender Dev" and a green icon, see src/dev/res) that installs next to
        // the release app. No debug source set (gallery). Never signed with the release key: the dev
        // key, or the debug key when no dev values exist locally.
        create("dev") {
            initWith(getByName("release"))
            applicationIdSuffix = ".dev"
            // The libraries only have debug and release.
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName(if (hasDevSigning) "dev" else "debug")
            // No update check: the dev app has another package name and key than the releases, so
            // it could never install their APK (UP-05). Dev builds come from the "dev" release page.
            buildConfigField("String", "UPDATE_REPO", "\"\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // Tells Android 13+ which languages the app has (preparation for DA-04); the only
        // language is set in src/main/res/resources.properties (unqualifiedResLocale).
        generateLocaleConfig = true
    }
}

androidComponents {
    // The unit tests already run for debug and release; a third run for dev would only repeat them.
    beforeVariants(selector().withBuildType("dev")) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = false
    }
    onVariants(selector().withBuildType("dev")) { variant ->
        variant.outputs.forEach { output ->
            output.versionName.set(if (buildNumber != null) "$baseVersion-dev.$buildNumber" else "$baseVersion-dev")
        }
    }
}

dependencies {
    // The screens work against :model and :viewlogic (AppPlatform). Only the wiring (package wiring: NcPlatformAdapter,
    // NcApplication) uses :platform and, through its api dependency, the service types of :core. :ical, :remote and
    // :store stay implementation details of :platform and are not visible here.
    implementation(project(":platform"))
    implementation(project(":model"))
    implementation(project(":viewlogic"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    // The map of "Ort wählen" (TE-03): MapView and camera types. :platform only prepares the library (MapSupport).
    implementation(libs.maplibre.opengl)
    // Home screen widgets (WI-01 to WI-04).
    implementation(libs.androidx.glance.appwidget)

    debugImplementation(libs.androidx.compose.ui.tooling)
    // Instrumented Compose tests (app/src/androidTest). The manifest artifact only registers
    // the empty ComponentActivity that createComposeRule needs, so it is debug-only.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit4)

    // Only the unit test of the map model (TE-03) uses :remote: it runs the real PlaceLookup behind a fake PlaceApi. The app code does not see it.
    testImplementation(project(":remote"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// Third-party notices (architektur.md 10.5). Every module in the resolved runtime classpath of
// the release variant must match a pattern of assets/licenses/third_party.tsv, so the licenses
// page never misses a library. Without a plugin; the resolution result is passed as a Provider,
// which keeps the task compatible with the configuration cache.
abstract class VerifyThirdPartyNoticesTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val noticesFile: RegularFileProperty

    @get:Input
    abstract val rootComponent: Property<ResolvedComponentResult>

    @TaskAction
    fun verify() {
        val patterns = noticesFile.get().asFile.readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() }
            .mapIndexed { index, line ->
                val columns = line.split('\t')
                if (columns.size != 4 || columns.any { it.isBlank() }) {
                    throw GradleException(
                        "third_party.tsv line ${index + 1}: expected 4 tab separated columns " +
                            "(pattern, name, SPDX id, project address)",
                    )
                }
                // Pattern "group:name" where * matches any characters. A leading * would match every library.
                if (columns[0].startsWith("*")) {
                    throw GradleException("third_party.tsv line ${index + 1}: pattern '${columns[0]}' must not start with *")
                }
                columns[0] to Regex(columns[0].split('*').joinToString(".*") { Regex.escape(it) })
            }

        val modules = sortedSetOf<String>()
        val unresolved = sortedSetOf<String>()
        val visited = hashSetOf<Any>()
        fun visit(component: ResolvedComponentResult) {
            if (!visited.add(component.id)) return
            val id = component.id
            if (id is ModuleComponentIdentifier) modules.add("${id.group}:${id.module}")
            component.dependencies.forEach { dependency ->
                when (dependency) {
                    is ResolvedDependencyResult -> visit(dependency.selected)
                    else -> unresolved.add(dependency.requested.displayName)
                }
            }
        }
        visit(rootComponent.get())

        // A library that could not be resolved cannot be checked, so this is an error and not skipped.
        if (unresolved.isNotEmpty()) {
            throw GradleException("Unresolved dependencies, notices cannot be checked:\n" + unresolved.joinToString("\n") { "  $it" })
        }

        val missing = modules.filter { module -> patterns.none { (_, regex) -> regex.matches(module) } }
        patterns.filter { (_, regex) -> modules.none { regex.matches(it) } }.forEach { (pattern, _) ->
            logger.warn("Pattern '$pattern' in third_party.tsv matches no library of the release runtime classpath")
        }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "No entry in app/src/main/assets/licenses/third_party.tsv for:\n" +
                    missing.joinToString("\n") { "  $it" },
            )
        }
        logger.lifecycle("Third-party notices: ${modules.size} modules, all covered.")
    }
}

val verifyThirdPartyNotices = tasks.register<VerifyThirdPartyNoticesTask>("verifyThirdPartyNotices") {
    group = "verification"
    description = "Fails if a library of the release runtime classpath has no entry in third_party.tsv."
    noticesFile.set(layout.projectDirectory.file("src/main/assets/licenses/third_party.tsv"))
    rootComponent.set(
        configurations.named("releaseRuntimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent },
    )
}

tasks.named("check") {
    dependsOn(verifyThirdPartyNotices)
}

tasks.configureEach {
    if (name == "assembleRelease") dependsOn(verifyThirdPartyNotices)
}
