import java.util.Properties

val versionFile = file("version.properties")
val versionProps = Properties().also { versionFile.inputStream().use(it::load) }
val vMajor = versionProps["major"].toString().toInt()
val vMinor = versionProps["minor"].toString().toInt()
val vPatch = versionProps["patch"].toString().toInt()
val vBuild = versionProps["build"].toString().toInt()

val keystoreProps = Properties()
val keystoreFile = rootProject.file("keystore.properties")
if (keystoreFile.exists()) {
    keystoreFile.inputStream().use { keystoreProps.load(it) }
}

val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) {
    localPropsFile.inputStream().use { localProps.load(it) }
}

// API base URL: a configuration value, never hard-coded in Kotlin
// (specifications.md § 6.1). Set `vulubu.apiBaseUrl` with -P, in
// gradle.properties or in local.properties (e.g. http://10.0.2.2:8000/api/v1/
// to target a local server from the emulator).
val apiBaseUrl: String = providers.gradleProperty("vulubu.apiBaseUrl").orNull
    ?: localProps.getProperty("vulubu.apiBaseUrl")
    ?: "https://vulubu.quiedeville.org/api/v1/"

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jlleitschuh.gradle.ktlint")
}

android {
    namespace = "org.quiedeville.vulubu.admin"
    // Compose (BOM 2026.12) requires compiling against Android 37.1.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "org.quiedeville.vulubu.admin"
        minSdk = 26
        targetSdk = 37
        versionCode = vBuild
        versionName = "$vMajor.$vMinor.$vPatch"

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "VERSION_FULL", "\"$vMajor.$vMinor.$vPatch+$vBuild\"")
    }

    val storeFilePath = keystoreProps.getProperty("storeFile") ?: System.getenv("KEYSTORE_PATH")
    val storePass = keystoreProps.getProperty("storePassword") ?: System.getenv("KEYSTORE_PASSWORD")
    val keyAliasVal = keystoreProps.getProperty("keyAlias") ?: System.getenv("KEY_ALIAS")

    if (storeFilePath != null && storePass != null && keyAliasVal != null) {
        signingConfigs {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = storePass
                keyAlias = keyAliasVal
                keyPassword = keystoreProps.getProperty("keyPassword")
                    ?: System.getenv("KEY_PASSWORD")
                    ?: storePass
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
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

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

// Each local assembleDebug/Release bumps the build and patch numbers.
// The CI passes -PskipVersionBump.
tasks.configureEach {
    if (name.matches(Regex("assemble(Debug|Release)"))) {
        val skipVersionBump = project.hasProperty("skipVersionBump")
        doLast {
            if (skipVersionBump) return@doLast
            val props = Properties().also { versionFile.inputStream().use(it::load) }
            val newBuild = props["build"].toString().toInt() + 1
            val newPatch = props["patch"].toString().toInt() + 1
            props["build"] = newBuild.toString()
            props["patch"] = newPatch.toString()
            versionFile.outputStream().use { props.store(it, null) }
            logger.lifecycle(
                "Admin version bumped to ${props["major"]}.${props["minor"]}.$newPatch (build $newBuild)"
            )
        }
    }
}

dependencies {
    implementation(project(":core"))

    // Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.squareup.retrofit2:retrofit:3.0.0")

    // Charts of the dashboard (ADM-1)
    implementation("com.patrykandpatrick.vico:compose-m3:3.4.0")
    implementation("com.patrykandpatrick.vico:compose:3.4.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test.ext:junit:1.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
