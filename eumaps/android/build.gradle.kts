import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// EUMAPS for Android (Jim, 2026-10-30: "eumaps is supposed to be an Android
// app at heart"). ONE eumaps: the app carries the very same engine and screens
// as the web build — eumaps/web is this APK's assets, served from a private
// https origin inside the app — and Android supplies only what a phone app
// owns: location asked on the tap of ◎ and never before, Back closing what is
// open, links handed to the Google Maps app, copy to the clipboard, and
// reopening exactly where you were. The family rule (one implementation,
// platform differences injected, never forked) — no second copy of the
// search to drift. The pinned MapLibre (the bytes the web page's integrity
// hashes name) travels in the APK too, so no CDN is needed to start.
android {
    namespace  = "com.eumeter.eumaps"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eumaps"
        // its door to the rest of the family: provider com.eumeter.eumaps.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eumaps"
        minSdk        = 28
        targetSdk     = libs.versions.targetSdk.get().toInt()
        // (the family's one number: gradle/eu-version.properties)
        versionCode   = rootProject.extra["euVersionCode"] as Int
        versionName   = rootProject.extra["euVersionName"] as String
    }

    // The baked food layer (bake/out/food, from bake/bake.py) rides along when it has been baked:
    // the page finds it at ./food/ and loads whole cities from it without asking Overpass.
    sourceSets["main"].assets.srcDirs("../web", "vendor-assets", "../bake/out")

    // Signed like the rest of the family (keystore.properties at the repo
    // root): the family's signature seams only work between apps signed alike.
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
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    // The family's widget face and tone picker (the home-screen widget, Widget.kt).
    // It is what brings Compose into this APK: the widget's colour screen is drawn with it.
    implementation(project(":eu-widget-kit"))
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
