plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// THE FAMILY'S WIDGET KIT (2026-11-17). Every eu app's home-screen widget is
// a REAL Android app widget (RemoteViews — any launcher can host it, not only
// eumeter) drawn from the same parts, so they sit together as one family:
//
//   - one face (EuFace): the warm dark surface, amber accent, rounded like a
//     eumeter panel, laid out for the size it is given — from one eumeter
//     cell up to a launcher's 4×2 — and redrawn when it is resized;
//   - tones per widget (WidgetTones: background, accent, text), chosen on one
//     set-up screen (EuWidgetConfigActivity) in the manner of eumeter's own
//     colour pickers — presets, a custom colour, favourites;
//   - the favourites are eumeter's OWN list when eumeter is installed (its
//     ColourSeamProvider, signature seam), a list kept here when it is not.
//
// Plain RemoteViews rather than Glance: no extra library in any APK, and the
// apps' existing widgets were already drawn that way. The kit asks for no
// permission and never touches a network.
android {
    namespace  = "com.eumeter.widgetkit"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }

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

    testImplementation(libs.junit)
}
