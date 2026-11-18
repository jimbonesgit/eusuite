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
// its own notification-listener grant, NO INTERNET, nothing from euhome,
// nothing shared with eumeter.
android {
    namespace  = "com.eumeter.eumessages"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eumessages"
        // its door to the rest of the family: provider com.eumeter.eumessages.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eumessages"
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
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md): palette, type, shapes, bar,
    // settings rows, labels, icons — eu-look/kotlin, compiled here as source
    // (the family's Compose code is shared as source: JetBrains and AndroidX
    // Compose jars collide). Plain Compose + Material, nothing else of eumeter's.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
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
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
