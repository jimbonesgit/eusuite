import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUMUSIC — one place to see and steer everything that plays, and the gate
// between them (docs/EUMUSIC.md; Jim, 2026-11-22: "just a centralized
// controller and gate rather than the engine. the thalamus of the media
// experiences … phone first is fine").
//
// It plays nothing itself and uses no service's interface: what it shows and
// the buttons it presses are the ones each app gives to the system. No
// internet. Nothing about what was played is written down. Its one access is
// Android's notification access, which is what lets an app see the others'
// players; it receives no notification through it (AndroidManifest.xml).
//
// core/ is plain Kotlin, tested on the JVM.
android {
    namespace  = "com.eumeter.eumusic"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eumusic"
        // its door to the rest of the family: provider com.eumeter.eumusic.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eumusic"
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
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}

// ONE GRID, EVERYWHERE (docs/FAMILY_UI.md §13): eumeter's home grid and its edit mode, taken file by file as eutime
// takes them, and eutime's adapter for a grid of keyed tiles.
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
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/cabinet/FoldedGroups.kt"),
        rootProject.file("eutime/src/main/kotlin/com/eumeter/euclock/shared/ClockGrid.kt"),
    )
}

dependencies {
    implementation(project(":eu-seam"))
    implementation(project(":eu-common"))
    implementation(project(":eu-widget-kit"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons.ext)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
