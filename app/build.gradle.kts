import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace   = "com.eumeter.app"
    compileSdk  = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId  = "com.eumeter.app"
        // its door to the rest of the family: provider com.eumeter.eumeter.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eumeter"
        minSdk         = libs.versions.minSdk.get().toInt()
        targetSdk      = libs.versions.targetSdk.get().toInt()
        // (the family's one number: gradle/eu-version.properties)
        versionCode    = rootProject.extra["euVersionCode"] as Int
        versionName    = rootProject.extra["euVersionName"] as String
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    // RELEASE SIGNING — from keystore.properties at the repo root
    // (gitignored; see the Play launch runbook). Absent file = unsigned
    // build, exactly as before, so nothing here breaks a dev machine.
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
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // THE PHONE BUILD THAT FEELS LIKE THE REAL ONE (2026-10-30): release's
        // code (R8, not debuggable, so ART compiles it) under the DEBUG key, so
        // it installs over the debug build without an uninstall — data kept —
        // and stays signed alike with the debug eusync/euhome the seam needs.
        // A debuggable build runs Compose largely interpreted.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            proguardFile("proguard-fast.pro")
            matchingFallbacks += listOf("release")
        }
    }

    // Android's own classes answer with nothing in a unit test instead of throwing: eumeter's real view models and
    // database run there on a stand-in phone (src/test/…/testphone)
    testOptions { unitTests.isReturnDefaultValues = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    // WHICH CODE IS ON THE PHONE. Builds come from the working tree, and an
    // install that silently failed has cost an afternoon before (see
    // install-phone.sh) — so the app says when it was built, in Settings.
    defaultConfig {
        buildConfigField(
            "String", "BUILD_TIME",
            "\"" + SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date()) + "\"",
        )
    }

    // THE SHARED HOME SURFACE, SHARED FOR REAL.
    //
    // :ui-core cannot be consumed as a jar — it is built against
    // org.jetbrains.compose while :app resolves androidx.compose, and the two
    // collide (see ui-core/build.gradle.kts). So the sharing happens at the
    // SOURCE level: the same files are compiled twice, once per toolchain.
    //
    // Until this line existed, ui-core/build.gradle.kts DESCRIBED this wiring
    // but nothing implemented it, so :app carried its own copies of the panel
    // renderer and they drifted (PanelGestures by 62 lines, NumericPanelContent
    // by 42). One source, one set of rules, two toolchains — as intended.
    sourceSets {
        getByName("main") {
            kotlin.srcDir("../ui-core/src/main/kotlin")
            // the phone-only shared pieces beside it (the ring sound: picker,
            // vocabulary, per-ring pick), also compiled by eutime
            kotlin.srcDir("../ui-core/src/phone/kotlin")
            // the family look (eu-look), which ui-core's screens use
            kotlin.srcDir("../eu-look/kotlin")
            // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
            kotlin.srcDir("../eu-look/android")
            // the family's marks (family-marks/<app>.png), for the tiles of apps that are not on this phone
            assets.srcDir("../ui-core/src/marks")
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    // The portable sync engine (merge/journals/ingest planning) — shared with :desktop
    implementation(project(":core-sync"))

    // Core
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons.ext)
    implementation(libs.lifecycle.runtime.compose)

    // Navigation
    implementation(libs.navigation.compose)

    // Glance — home-screen app widgets
    implementation(libs.glance.appwidget)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // DataStore
    implementation(libs.datastore.preferences)

    // DocumentFile (SAF)
    implementation(libs.documentfile)

    // WorkManager
    implementation(libs.work.runtime.ktx)

    // Coroutines
    implementation(libs.coroutines.android)

    // Charts
    implementation(libs.vico.compose.m3)

    // Testing
    testImplementation(libs.junit)
    // Real org.json for JVM unit tests — android.jar's stubs throw "not mocked".
    // Lets domain/sync (MergeCore) be tested off-device.
    testImplementation(libs.org.json)
    // A real SQLite for the migration tests (the version eumessages' tests already use).
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}
