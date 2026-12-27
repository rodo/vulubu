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

// Google sign-in (CPT-5): the OAuth "Web" client ID of the Google Cloud project,
// the audience the server checks. A configuration value: set
// `vulubu.googleClientId` with -P, in gradle.properties or in local.properties.
// Empty: the "Continue with Google" button is hidden.
val googleClientId: String = providers.gradleProperty("vulubu.googleClientId").orNull
    ?: localProps.getProperty("vulubu.googleClientId")
    ?: ""

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("org.jlleitschuh.gradle.ktlint")
    id("jacoco")
}

android {
    namespace = "org.quiedeville.vulubu"
    // Compose (BOM 2026.12) requires compiling against Android 37.1.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "org.quiedeville.vulubu"
        minSdk = 26
        targetSdk = 37
        versionCode = vBuild
        versionName = "$vMajor.$vMinor.$vPatch"

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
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
            // Its own package: Google Cloud wants one Android OAuth client per package
            // (debug signing key), and debug and release can sit side by side.
            applicationIdSuffix = ".debug"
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

    // The exported Room schemas feed the migration tests (Robolectric reads
    // the assets of the variant under test, not those of the test source set).
    sourceSets {
        getByName("debug").assets.directories.add("$projectDir/schemas")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

// Room schemas are exported and committed: each version is the reference
// for the migration tests (docs/data-model.md § 9).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Navigation / UI tests (Robolectric) run in their own CI job:
//   -Ppartition=nav   only org.quiedeville.vulubu.ui.navigation.*
//   -Ppartition=other everything else
tasks.withType<Test>().configureEach {
    // Robolectric loads the app classes through its own class loader:
    // without this, JaCoCo records no coverage for them.
    extensions.configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
    val partition = providers.gradleProperty("partition").orNull
    when (partition) {
        "nav" -> filter { includeTestsMatching("org.quiedeville.vulubu.ui.navigation.*") }
        "other" -> filter { excludeTestsMatching("org.quiedeville.vulubu.ui.navigation.*") }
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
                "Version bumped to ${props["major"]}.${props["minor"]}.$newPatch (build $newBuild)"
            )
        }
    }
}

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")

    reports {
        xml.required.set(true)
        html.required.set(true)
    }

    val fileFilter = listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*",
        "**/ui/theme/**",
        "**/*\$*"
    )
    val kotlinDebugTree =
        fileTree(
            "${layout.buildDirectory.get()}/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
        ) {
            exclude(fileFilter)
        }

    classDirectories.setFrom(files(kotlinDebugTree))
    sourceDirectories.setFrom(files("src/main/java", "src/main/kotlin"))
    executionData.setFrom(
        fileTree(layout.buildDirectory.get()) {
            include(
                "jacoco/testDebugUnitTest.exec",
                "outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec"
            )
        }
    )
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

    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    // Custom Tabs: the independent bookshop links (issue #42)
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    // Local source of truth and sync (specifications.md § 6.3)
    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // Images (artwork)
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")

    // Barcode scan through Google Play services (OEU-3): no CAMERA permission
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    // Google sign-in through Credential Manager (CPT-5)
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("androidx.room:room-testing:$roomVersion")
    testImplementation("androidx.work:work-testing:2.12.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")

    // Navigation / Compose UI tests under Robolectric
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.navigation:navigation-testing:2.10.2")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
