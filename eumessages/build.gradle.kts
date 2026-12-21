import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUMESSAGES — messages from every app in one place (Jim, 2026-11-13: "the
// way blackberry used to … sort navigate share, all the most convenient
// stuff in shared space"). Stage 1 is the NOTIFICATION tier: it reads the
// messages other apps post as notifications and replies through the
// notification's own reply action, so it works for Signal, WhatsApp, SMS,
// mail and the rest alike without touching their services. Self-contained:
// its own notification-listener grant, nothing from euhome, nothing shared
// with eumeter. Since 2026-11-20 (Jim: "of course a messaging app needs
// internet") it also carries conversations ITSELF where that can be done
// properly (docs/EUMESSAGES_CLIENTS.md): text messages as the phone's SMS
// app, and Signal as a linked device through libsignal. Mail is eumail's.
android {
    namespace  = "com.eumeter.eumessages"
    compileSdk = libs.versions.compileSdk.get().toInt()
    // The NDK lets the build strip libsignal's debug symbols from its native
    // libraries (~130 MB each otherwise). AGP 8.7's own default version;
    // Gradle installs it into the SDK if missing (Jim, 2026-11-20).
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.eumeter.eumessages"
        // its door to the rest of the family: provider com.eumeter.eumessages.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eumessages"
        minSdk        = libs.versions.minSdk.get().toInt()
        targetSdk     = libs.versions.targetSdk.get().toInt()
        // (the family's one number: gradle/eu-version.properties)
        versionCode   = rootProject.extra["euVersionCode"] as Int
        versionName   = rootProject.extra["euVersionName"] as String
        // libsignal ships native code for each phone architecture: the 64-bit phone and the emulator only
        // (an armv7 phone would need "armeabi-v7a" added here).
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val haveKeystore = keystoreProps.getProperty("storeFile") != null
    signingConfigs {
        if (haveKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            if (haveKeystore) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // libsignal-android asks for it (newer java.* APIs on older Android)
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
        // libsignal's Kotlin classes are compiled by a newer Kotlin (2.2) than this repo's (2.0.21); their
        // metadata is read regardless. Only this module carries the flag.
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }
    packaging {
        // libsignal-client (pulled in by libsignal-android) carries its DESKTOP native libraries as resources: never in the APK
        resources.excludes += listOf("libsignal_jni*.so", "libsignal_jni*.dylib", "signal_jni*.dll", "libsignal_jni_testing*")
        // libsignal-android also ships a TESTING build of its native library: never in the APK
        jniLibs.excludes += "**/libsignal_jni_testing.so"
        // NOTE: libsignal's .so come with debug symbols (~130 MB per architecture). Android's build strips them only
        // when an NDK is installed (none on this machine yet): install one (sdkmanager "ndk;<version>") to shrink the APK.
    }
    buildFeatures { compose = true }
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md): palette, type, shapes, bar,
    // settings rows, labels, icons — eu-look/kotlin, compiled here as source
    // (the family's Compose code is shared as source: JetBrains and AndroidX
    // Compose jars collide). Plain Compose + Material, nothing else of eumeter's.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}

// eumeter's grid and its EDIT MODE (Jim, 2026-11-20: "why are not all the grids sharing the code"): the people grid
// (TileGrid.kt) is drawn by eumeter's PanelGridLayout and arranged in eumeter's own edit grid (grid/EditTileGrid.kt, with
// the bump preview and the gesture tuning it reads), its placement answered by eumeter's rules (grid/GridEdit.kt).
// Just those files, as eufiles takes them — plus eumeter's pages put together (grid/TilePages.kt, grid/PageIndicatorDots.kt)
// and the plain panel data they name (model/PanelModels); the rest of ui-core is eumeter's.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("Test")) source(
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/GridEdit.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/PanelGridLayout.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/EditTileGrid.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/BumpPreview.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/PageIndicatorDots.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/TilePages.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/gesture/GestureSpec.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/model/PanelModels.kt",
        // the family's one zoom arithmetic (euview's pictures, video and PDF pages): the picture viewer here zooms by it
        "../ui-core/src/main/kotlin/com/eumeter/ui/files/ZoomMath.kt",
    )
}


dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons.ext)
    implementation(libs.coroutines.android)
    // The family's widget face and tone picker (the home-screen widget, Widget.kt).
    implementation(project(":eu-widget-kit"))
    // SIGNAL as a linked device (signal/): libsignal, Signal's own official library — AGPL-3.0, accepted by
    // Jim 2026-11-20 for eumessages. From Signal's Maven repository (settings.gradle.kts).
    implementation("org.signal:libsignal-android:0.108.3")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")   // GPL-2.0 with Classpath Exception (Google's)
    // the QR code for linking (the same library eusync uses), Apache-2.0
    implementation("com.google.zxing:core:3.5.3")
    // the 15-minute Signal fetch, Apache-2.0
    implementation(libs.work.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    // libsignal on the JVM with its Linux native library, for the offline protocol tests (signal/SignalCoreTest)
    testImplementation("org.signal:libsignal-client:0.108.3")
    // SQLite on the JVM, for the WhatsApp backup tests (wabackup/): a synthetic database built, encrypted, opened and read
    // by the same code the phone uses (the version the desktop already uses)
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
}
