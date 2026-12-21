import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUWEATHER — the eu family's weather app (Jim, 2026-11-13): a forecast
// read as ONE graph, every meteorological depth one "More" away. Open model
// data (Open-Meteo: no key, no account), nothing else leaves the phone.
//
// It holds INTERNET — so, like eumaps, it is its own app and never part of
// eumeter. Location is used only when the person taps "Use my location",
// and is rounded (Places.kt) before it goes anywhere.
//
// com/eumeter/euweather/core is PLATFORM-NEUTRAL on purpose (no android.*
// imports: org.json, java.net, java.time, Compose only), so a desktop host
// can compile the same directory the way :app compiles :ui-core's.
android {
    namespace  = "com.eumeter.euweather"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.euweather"
        // its door to the rest of the family: provider com.eumeter.euweather.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "euweather"
        minSdk        = libs.versions.minSdk.get().toInt()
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
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // THE MAP shares eumaps' base to the byte: the page (assets/map) names the
    // same pinned MapLibre, and it is served from eumaps' own vendored copy.
    sourceSets["main"].assets.srcDirs("src/main/assets", "../eumaps/android/vendor-assets")
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md): palette, type, shapes, bar,
    // settings rows, labels, icons — eu-look/kotlin, compiled here as source
    // (the family's Compose code is shared as source: JetBrains and AndroidX
    // Compose jars collide). Plain Compose + Material, nothing else of eumeter's.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}

// ONE GRID, EVERYWHERE (docs/FAMILY_UI.md §13; docs/GRID_PRINCIPLE.md): a place's page is arranged in
// eumeter's own edit mode — ui-core's grid files, as eufiles, eumessages and eutime take them, with
// eufiles' placement rules (filesmanager/FolderLayout.kt). The rest of ui-core is eumeter's.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("UnitTest")) source(
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/grid/GridEdit.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/grid/PanelGridLayout.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/grid/EditTileGrid.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/grid/BumpPreview.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/grid/PageIndicatorDots.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/grid/TilePages.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/gesture/GestureSpec.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/model/PanelModels.kt"),
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/filesmanager/FolderLayout.kt"),
    )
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
    // the edit grid's own icons (ui-core grid/EditTileGrid.kt)
    implementation(libs.compose.material.icons.ext)
    implementation(libs.coroutines.android)
    // The family's widget face and tone picker (the home-screen widgets, Widget.kt).
    implementation(project(":eu-widget-kit"))

    testImplementation(libs.junit)
    // Android's own org.json is a stub in JVM unit tests; this is the real one.
    testImplementation(libs.org.json)
}
