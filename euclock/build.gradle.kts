import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUCLOCK — the family's home for time (docs/EUCLOCK.md): a clock face and
// other zones, every alarm / timer / reminder in one list, timers, and
// stopwatches with laps that can be given to eumeter's metrics.
//
// BASICS ALONE, RICHER TOGETHER (INTEGRATION.md §10.1): with eumeter
// installed, eumeter keeps the record and THE ONE RINGING ENGINE — euclock
// lists, edits and starts eumeter's alarms, timers and reminders through the
// seam (eu-common FamilyClock; eumeter's ClockDoor). Without eumeter,
// euclock's own plain engine rings (OwnEngine: exact alarm-clock signals, a
// foreground ring service, boot-safe); it stands aside when eumeter arrives.
//
// No INTERNET, ever. The permissions in the manifest are the notification
// and the standalone alarm's (exact alarm, foreground ring, boot, wake).
//
// The time maths, laps, pauses, own alarms and file formats are plain Kotlin
// in core/, tested on the JVM (src/test).
android {
    namespace  = "com.eumeter.euclock"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.euclock"
        // its door to the rest of the family: provider com.eumeter.euclock.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "euclock"
        minSdk        = libs.versions.minSdk.get().toInt()
        targetSdk     = libs.versions.targetSdk.get().toInt()
        versionCode   = 2
        versionName   = "0.2.0"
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
    implementation(libs.compose.material.icons.ext)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    // Android's own org.json is a stub in JVM unit tests; this is the real one.
    testImplementation(libs.org.json)
}
