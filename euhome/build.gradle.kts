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
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
}
