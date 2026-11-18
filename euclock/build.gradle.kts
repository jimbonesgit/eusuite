import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUCLOCK — the family's home for time (docs/EUCLOCK.md). Stopwatches first
// (C1): several at once, laps, a notification each, a history of raw rows.
// eumeter keeps the ringing engine for alarms, timers and reminders; euclock
// will show and edit those through the seam (C3).
//
// No INTERNET, ever. The one permission is POST_NOTIFICATIONS, asked the
// first time a stopwatch is started (a running one's notification has Lap
// and Stop). No foreground service: a stopwatch is the moments it was started,
// paused and lapped, written down at once (core/Mark.kt), so nothing needs to
// stay alive for it to be right.
//
// The time maths, laps, pauses and file format are plain Kotlin in core/,
// tested on the JVM (src/test).
android {
    namespace  = "com.eumeter.euclock"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.euclock"
        // its door to the rest of the family: provider com.eumeter.euclock.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "euclock"
        minSdk        = libs.versions.minSdk.get().toInt()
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
    // the family look (eu-look/kotlin), compiled as source like every family app
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    // the family's plain shared code: Csv for the files, SafeFile for writing them
    implementation(project(":eu-common"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
}
