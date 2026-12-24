import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUSAFE — the keys app and security home of the eu family (docs/EUSAFE.md):
// a vault of passwords, one-time codes and secure notes, locked with a
// 24-word recovery phrase. The vault format and every rule live in
// :eusafe-core; the screens are shared with the desktop (../eusafe-ui).
//
// RENAMED 2026-11-22 (Jim: "eusafe is maybe a nicer name than eukeys"): this
// app was "eulock" until then. The module, the label and the family name
// (seam authority com.eumeter.eusafe.family, eu://eusafe links) changed; the
// Android id did not, and neither did anything it had written: the vault
// folder is still named eulock, its files *.eulock, the key labels "eulock/v1".
//
// The Android id is com.eumeter.keys (and always was): com.eumeter.eulock
// belongs to euhome, which carried the name eulock before this app did and
// kept that id so its granted accesses survived its own rename.
//
// No INTERNET. One permission (USE_BIOMETRIC, never asked for). Autofill is
// Android's own service, off until the person chooses eusafe in Android's
// settings. Not wired into any other eu app, and not in install-phone.sh,
// while it is proven.
// minSdk 30: the keystore key that needs the fingerprint on every
// use (setUserAuthenticationParameters) arrived in Android 11.
android {
    namespace  = "com.eumeter.keys"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.keys"   // unchanged by the rename to eusafe: the phone sees an update, never a second empty app
        // its door to the rest of the family: provider com.eumeter.eusafe.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eusafe"
        minSdk        = 30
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
        // WHAT install-phone.sh PUTS ON A PHONE (2026-12-24, docs/EUSAFE.md §14.45): release's code, NOT DEBUGGABLE,
        // under the debug key, which the script then signs over the family's way (scripts/release/family-sign.sh)
        // exactly as it does eumeter's fast build. Until this date it put on the debug build: a vault whose private
        // files anyone at a computer with USB debugging could read (adb run-as). Signed with the debug key so that a
        // checkout without the release key still makes a build a phone takes.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    sourceSets["main"].kotlin.srcDir("../eusafe-ui/kotlin")
    // the family's colours (eu-look), which eusafe's theme reads
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    implementation(project(":eusafe-core"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.coroutines.android)
    implementation(libs.documentfile)
    // Passkeys (docs/EUSAFE.md §14.10): Android's Credential Manager, the PROVIDER side only (what the system hands a
    // provider, and the entries it shows for one). Not the Play Services half; no permission comes with it.
    implementation(libs.credentials)
    // the keyboard strip's chips (Android 11+ inline suggestions): the one way Android gives to draw them (fill/FillOffers.kt)
    implementation("androidx.autofill:autofill:1.3.0")
    // eusafe › Protect: due backups run every few hours while eusafe is closed (ProtectWorker)
    implementation(libs.work.runtime.ktx)
    implementation(libs.compose.material.icons.ext)
    // Reading a QR code out of a picture, on the phone (the same reader
    // eusync carries). A decoder only: no camera, no network, no permission.
    implementation("com.google.zxing:core:3.5.3")

    testImplementation(libs.junit)
    // the tests build made-up vault entries: the real org.json, since the unit-test android.jar holds only stubs
    testImplementation(libs.org.json)
}
