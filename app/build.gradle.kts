import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

// Release signing comes from a gitignored `keystore.properties` at the repo root plus
// the keystore it points at (`secrets/opencook-release.jks`), the same layout iptvs and
// tremotesf use. Debug builds are signed with that key as well, so an iteration build
// replaces the installed app in place (same package, same signer) instead of appearing
// beside it as a second copy.
val releaseKeystoreProperties: Properties? = rootProject.file("keystore.properties")
    .takeIf { it.isFile }
    ?.let { file ->
        Properties().apply { file.inputStream().use { load(it) } }
    }
    ?.takeIf { props ->
        listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
            .all { !props.getProperty(it).isNullOrBlank() } &&
            rootProject.file(props.getProperty("storeFile")).isFile
    }

// Shared debug keystore: path read from local.properties (`debug.keystore=…`), kept out
// of VCS. Pinning both CLI Gradle and the Flatpak Android Studio to the same key means
// switching between the two no longer forces an uninstall on every install.
val sharedDebugKeystore: File? = run {
    val propsFile = rootProject.file("local.properties")
    if (!propsFile.exists()) return@run null
    val props = Properties()
    propsFile.inputStream().use { props.load(it) }
    val path = props.getProperty("debug.keystore") ?: return@run null
    File(path).takeIf { it.exists() }
}

// The version this build carries: **the next patch after the last release**, bumped right
// after publishing (see docs/wiki/developer/building.md → "Releasing"). A published version
// is never reused, so the release publishes this name as-is instead of bumping again.
val appVersionName = "1.0.2"

/**
 * Android's versionCode is derived from the version name, the same scheme iptvs uses
 * (`1.0.2` → 1_000_002): a release then always upgrades every earlier install, and a plain
 * incrementing counter cannot drift below a previously shipped code.
 */
fun versionCodeFromName(name: String): Int {
    val parts = name.split('.')
    require(parts.size == 3) { "Version name must be MAJOR.MINOR.PATCH, got '$name'" }
    val (major, minor, patch) = parts.map { it.toInt() }
    return major * 1_000_000 + minor * 1_000 + patch
}

android {
    namespace = "com.food.opencook"
    // compileSdk/targetSdk 37 (Android 17). Targeting 37 gates all LAN traffic behind the
    // ACCESS_LOCAL_NETWORK runtime permission — see data/discovery/LocalNetworkAccess.kt.
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // The application ID is the app's stable public identity — the name the
        // system reports as the package (settings, launcher, `pm list packages`).
        //
        // This fork publishes as `io.github.snbogdanov.opencook`, the same identity
        // scheme as this account's iptvs and tremotesf builds. Upstream publishes as
        // `com.food.opencook`, so this build is a *different* app to Android: it does
        // not update those installs, and they do not update it. The Kotlin
        // `namespace` above stays upstream's package on purpose — renaming the code
        // package is a large, purely cosmetic change (same choice as in iptvs and
        // tremotesf).
        applicationId = "io.github.snbogdanov.opencook"
        minSdk = 30
        targetSdk = 37
        versionCode = versionCodeFromName(appVersionName)
        versionName = appVersionName

        // Hilt-aware runner for the store screenshots (androidTest StoreScreenshotTest).
        testInstrumentationRunner = "com.food.opencook.ScreenshotTestRunner"

        // Launcher label as a generated resource so the second test identity can
        // override it (see the debug2 build type).
        resValue("string", "app_name", "openCook")
    }

    // F-Droid: keep the APK free of the Google-signed dependency-metadata block.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        // Use the shared keystore when configured (see local.properties); otherwise fall
        // back to Gradle's auto-generated default so a fresh checkout still builds.
        getByName("debug") {
            sharedDebugKeystore?.let {
                storeFile = it
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }

        create("release") {
            val props = releaseKeystoreProperties
            if (props == null) {
                project.logger.warn(
                    "keystore.properties is missing or incomplete at " +
                        "${rootProject.file("keystore.properties").absolutePath}. " +
                        "Release APKs stay unsigned until it points at an existing keystore.",
                )
            } else {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
                storePassword = props.getProperty("storePassword")
            }
        }
    }

    buildTypes {
        debug {
            // Same applicationId as release on purpose: with the shared signing key an
            // iteration build replaces the installed release app in place. The "DEV BUILD"
            // strip and the "openCook DEV" launcher label still make it obvious which build
            // is running (the version name stays clean, "0.4"); without `keystore.properties`
            // the debug key is used instead and the two can coexist.
            resValue("string", "app_name", "openCook DEV")
            // Same key as release (like iptvs and tremotesf); falls back to the shared
            // or auto-generated debug key when `keystore.properties` is absent.
            signingConfig = signingConfigs.getByName(
                if (releaseKeystoreProperties != null) "release" else "debug",
            )
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("debug2") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev2"
            isDebuggable = true
            resValue("string", "app_name", "openCook ②")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

// Room exports the schema JSON here (see OpenCookDatabase exportSchema=true). The
// committed app/schemas/.../1.json is the baseline for real migrations past v1.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Predictable APK filenames for GitHub releases / F-Droid: openCook-debug.apk and
// openCook-<versionName>-release.apk.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                output.outputFileName.set(
                    if (variant.name == "debug") "openCook-debug.apk"
                    else "openCook-$appVersionName-${variant.name}.apk",
                )
            }
        }
    }
}

dependencies {
    // Compose BOM aligns all Compose artifact versions
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

    // Core + Compose UI
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // Navigation + Lifecycle
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Dependency injection
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Local persistence
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)

    // Networking: Retrofit + OkHttp + kotlinx.serialization JSON
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization.converter)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.kotlinx.serialization.json)

    // Image loading
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Drag-to-reorder in the recipe editor
    implementation(libs.reorderable)

    // Camera capture
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    // Adaptive navigation (redesign): bottom bar (phone) ↔ rail/drawer (tablet)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.material3.window.size)

    // Barcode decoding: ZXing core decodes CameraX frames (no ML Kit — proprietary)
    implementation(libs.zxing.core)

    // Peer-to-peer LAN sync: the phone answers the same sync contract as the Python
    // server via an embedded Ktor server; lifecycle-process gates it to the foreground
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.androidx.lifecycle.process)

    // Background work: expedited upload + poll workers, Hilt-injected
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Unit tests
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    // Instrumented tests
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // Store screenshots (./gradlew connectedDebugAndroidTest, see StoreScreenshotTest)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.hilt.android.testing)
    kspAndroidTest(libs.hilt.compiler)

    // Debug tooling
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
