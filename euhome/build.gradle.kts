import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUHOME (was eulock — renamed 2026-10-29, "sounds like encryption"; the
// name eulock now belongs to the keys app, docs/ENCRYPTED_ROOMS.md): the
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
    // Play's target floor is not ours (see targetSdk above).
    lint { disable += setOf("ExpiredTargetSdkVersion", "ExpiringTargetSdkVersion") }
}

android {
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated/sharedFamilyLook"))
}

// THE FAMILY'S LOOK, shared rather than copied (docs/FAMILY_UI.md): the theme
// (eumeter's palette, type and shapes) and the common parts (bar, settings
// rows, one-line labels, the icon for each meaning) are ui-core's own files,
// taken in at build time exactly as eumessages takes them. Three files of
// plain Compose + Material: no ui-core dependency, nothing else of eumeter's
// comes with them.
val sharedFamilyLook = tasks.register<Sync>("sharedFamilyLook") {
    from("../ui-core/src/main/kotlin/com/eumeter/ui/files") { include("EuFamilyTheme.kt", "EuFamilyParts.kt", "EuGlyphs.kt") }
    into(layout.buildDirectory.dir("generated/sharedFamilyLook"))
}
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("Kotlin") }.configureEach { dependsOn(sharedFamilyLook) }

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
}
