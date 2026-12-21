import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUHOME (was eulock — renamed 2026-10-29, "sounds like encryption"; the
// name eulock then went to the keys app, itself renamed eusafe on
// 2026-11-22 — docs/EUSAFE.md — so today no app is called eulock): the
// accesses eumeter will never hold itself — the accessibility service
// that can press the power button (lock the screen, open the power menu,
// pull the shade), notification presence, and Android's usage access for
// phone use. A separate app, so each access is granted to a program that
// does nothing else, and eumeter stays an app with no special access at
// all (Jim, 2026-10-28/29). eumeter asks it over the HOME_SEAM
// signature permission; both apps must be signed with the same key.
//
// THE SAME APP, RENAMED (Jim, 2026-10-29: "I'd prefer it seeing euhome
// as the same app with a rename, not a whole new independent app"): the
// applicationId stays com.eumeter.eulock, and the two services Android
// writes into its settings keep their old class names
// (com.eumeter.eulock.LockService / .NotifService), so the accessibility,
// notification and usage accesses already granted keep standing through
// the update. Everything else — module, namespace, Kotlin package, seam,
// authorities, label, art — is euhome.
android {
    namespace  = "com.eumeter.euhome"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eulock"   // unchanged on purpose — see above
        // its door to the rest of the family: provider com.eumeter.euhome.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "euhome"
        minSdk        = 28   // GLOBAL_ACTION_LOCK_SCREEN
        // TARGET 32 ON PURPOSE (Jim, 2026-11-07: "every time I use a
        // toggle it says 'euhome is asking to turn off bluetooth, allow?'
        // — can't we make it so it has the general permission"). Android
        // 13 took BluetoothAdapter.enable()/disable() away from apps that
        // TARGET 13 or newer (compat change RESTRICT_ENABLE_DISABLE, keyed
        // on the target level, not the phone's version); such an app can
        // only raise Android's own one-tap "turn Bluetooth on/off?" dialog
        // every single time. An app targeting 32 keeps switching outright
        // with the one "Nearby devices" grant, on every Android so far.
        // euhome posts no notifications and runs no foreground service,
        // so nothing above 32 is lost; it is sideloaded beside eumeter,
        // never shipped through Play, so Play's target floor does not
        // apply (the matching lint check is switched off below).
        targetSdk     = 32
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
    // Play's target floor is not ours (see targetSdk above).
    lint { disable += setOf("ExpiredTargetSdkVersion", "ExpiringTargetSdkVersion") }
}

android {
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md): palette, type, shapes, bar,
    // settings rows, labels, icons — eu-look/kotlin, compiled here as source
    // (the family's Compose code is shared as source: JetBrains and AndroidX
    // Compose jars collide). Plain Compose + Material, nothing else of eumeter's.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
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
    // the words for "on / on but not running / off" are plain Kotlin and tested (BlockWordsTest)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
