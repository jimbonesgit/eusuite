import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUFILES — the eu family's file MANAGER (Jim, 2026-11-13: "a eu app that
// really does act as umbrella and manage them all together, easy to find and
// view and move or copy files between … even when the files are not backed
// up the other devices can see the organization and which files are there
// … if a phone gets bricked, see what was on it where").
//
// - Links folders on this device (whatever keeps them in sync: Dropbox, the
//   Drive app, a server mount, nothing) through the system folder picker.
// - Writes a small INVENTORY of each (names, sizes, times — never contents)
//   into the eumeter folder, which eusync already carries, so every device
//   sees every device's folders. Files open in euview.
// - NO INTERNET, like eumeter: providers reach it as folders; anything that
//   needs the network belongs to eusync. docs/FILES_ROADMAP.md §5.1.
//
// Source sharing like euview's: the engine and viewers compile straight from
// ui-core/src/main/kotlin/com/eumeter/ui/files (self-contained by design).
android {
    namespace  = "com.eumeter.eufiles"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eufiles"
        // its door to the rest of the family: provider com.eumeter.eufiles.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eufiles"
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
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/files")
    // the family look (eu-look/kotlin), used by the viewers
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
    // the shared eufiles screens (FilesManager over FilesHost) — the same files the desktop app compiles
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/filesmanager")
}

// eumeter's grid and its EDIT MODE (2026-11-20: "match eumeter" = the same code): an arranged folder places its
// tiles by eumeter's rules (grid/GridEdit.kt, pure arithmetic) and is arranged in eumeter's own edit grid
// (grid/EditTileGrid.kt, with the bump preview beside it and the gesture tuning it reads, gesture/GestureSpec.kt).
// Just those files — plus the grid's column count (PanelGridLayout), eumeter's pages put together (grid/TilePages.kt with
// grid/PageIndicatorDots.kt) and the plain panel data it names (model/PanelModels); the rest of ui-core is eumeter's.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("Test")) source(
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/GridEdit.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/PanelGridLayout.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/EditTileGrid.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/BumpPreview.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/PageIndicatorDots.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/TilePages.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/gesture/GestureSpec.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/model/PanelModels.kt",
    )
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    // the family's plain shared code (CSV, links, the matcher): ui-core's files folder uses it
    implementation(project(":eu-common"))
    // eumeter's own journal reader (core-sync Journal, MergeCore): the record navigator reads a room's newest rows
    // — a session started minutes ago — the way eumeter does, never a copy of its own (pure Kotlin, no Android)
    implementation(project(":core-sync"))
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
}
