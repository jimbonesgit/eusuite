import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EULOCK — the keys app and security home of the eu family (docs/EULOCK.md):
// a vault of passwords, one-time codes and secure notes, locked with a
// 24-word recovery phrase. The vault format and every rule live in
// :eulock-core; the screens are shared with the desktop (../eulock-ui).
//
// The Android id is com.eumeter.keys: euhome (the old eulock) kept
// com.eumeter.eulock so its granted accesses survived its rename.
//
// No INTERNET. One permission (USE_BIOMETRIC, never asked for). Autofill is
// Android's own service, off until the person chooses eulock in Android's
// settings. Not wired into any other eu app, and not in install-phone.sh,
// while it is proven.
// minSdk 30: the keystore key that needs the fingerprint on every
// use (setUserAuthenticationParameters) arrived in Android 11.
android {
    namespace  = "com.eumeter.keys"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.keys"
        // its door to the rest of the family: provider com.eumeter.eulock.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eulock"
        minSdk        = 30
        targetSdk     = libs.versions.targetSdk.get().toInt()
        versionCode   = 1
        versionName   = "0.1.0"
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
    sourceSets["main"].kotlin.srcDir("../eulock-ui/kotlin")
    // the family's colours (eu-look), which eulock's theme reads
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    implementation(project(":eulock-core"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.coroutines.android)
    implementation(libs.documentfile)
    // eulock › Protect: due backups run every few hours while eulock is closed (ProtectWorker)
    implementation(libs.work.runtime.ktx)
    implementation(libs.compose.material.icons.ext)
    // Reading a QR code out of a picture, on the phone (the same reader
    // eusync carries). A decoder only: no camera, no network, no permission.
    implementation("com.google.zxing:core:3.5.3")

    testImplementation(libs.junit)
}
