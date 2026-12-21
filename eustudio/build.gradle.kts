import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUSTUDIO ON THE PHONE (docs/EUSTUDIO.md; Jim, 2026-12-09: "eustudio phone
// app of course would be cool yes"). Making music from nothing, in the hand:
// tap a rhythm, hum a tune, play a touch keyboard or pads, write notes in a
// grid made for fingers, draw a sound.
//
// THE SAME STUDIO AS THE COMPUTER'S. `:eustudio-core` (the project format,
// the instruments, the engine, hum and tap) is used as it is, and the open
// project with everything done to it (studio/Studio.kt, in this module) is
// compiled by the desktop too. What differs is behind studio/Host.kt: here
// AudioTrack, AudioRecord, Android's MIDI, the app's own files folder and the
// system's file chooser. The screens (phone/) are the phone's own, made for
// touch; the desktop's are a mouse's.
//
// A project is a folder of plain files, as on the computer, kept in the app's
// own files; it leaves and comes back as ONE zip through the system's chooser,
// which needs no storage permission.
//
// No INTERNET, ever. RECORD_AUDIO is its only permission, asked when the
// person first taps Record, never before; everything else works without it.
android {
    namespace  = "com.eumeter.eustudio.phone"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eustudio"
        // its door to the rest of the family: provider com.eumeter.eustudio.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eustudio"
        minSdk        = libs.versions.minSdk.get().toInt()
        targetSdk     = libs.versions.targetSdk.get().toInt()
        // (the family's one number: gradle/eu-version.properties)
        versionCode   = rootProject.extra["euVersionCode"] as Int
        versionName   = rootProject.extra["euVersionName"] as String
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
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // the family look (eu-look/kotlin), compiled as source like every family app
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}

dependencies {
    // the studio without a screen: the format, the instruments, the engine, the ways in
    implementation(project(":eustudio-core"))
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    implementation(project(":eu-common"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons.ext)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
}
