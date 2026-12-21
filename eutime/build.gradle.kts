import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUTIME — the family's home for time (docs/EUTIME.md): a clock face and
// other zones, every alarm / timer / reminder in one list, timers, and
// stopwatches with laps that can be given to eumeter's metrics.
//
// BASICS ALONE, RICHER TOGETHER (INTEGRATION.md §10.1): with eumeter
// installed, eumeter keeps the record and THE ONE RINGING ENGINE — eutime
// lists, edits and starts eumeter's alarms, timers and reminders through the
// seam (eu-common FamilyClock; eumeter's ClockDoor). Without eumeter,
// eutime's own plain engine rings (OwnEngine: exact alarm-clock signals, a
// foreground ring service, boot-safe); it stands aside when eumeter arrives.
//
// No INTERNET, ever. The permissions in the manifest are the notification
// and the standalone alarm's (exact alarm, foreground ring, boot, wake).
//
// The time maths, laps, pauses, own alarms and file formats are plain Kotlin
// in core/, tested on the JVM (src/test).
//
// THE SAME APP, RENAMED (Jim, 2026-11-22: eutime "would remove the room for
// error" beside eulock/eusafe): it was "euclock" until then. The module, the
// label and the family name (seam authority com.eumeter.eutime.family,
// eu://eutime links; eu://euclock links still open here) changed. The
// applicationId, the namespace and the Kotlin package stay com.eumeter.euclock,
// as euhome kept its id: Android must see an update of the installed app, with
// its alarms, timers and stopwatches, never a second empty one.
android {
    namespace  = "com.eumeter.euclock"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.euclock"   // unchanged on purpose: the old word IS this app to Android (see above)
        // its door to the rest of the family: provider com.eumeter.eutime.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eutime"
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
    // the family look (eu-look/kotlin), compiled as source like every family app
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
    // ONE ALARM, ONE EDITOR (Jim, 2026-11-20: alarms "are shared and the
    // same … dont want duplicating work"): eumeter's own time vocabulary and
    // alarm/timer fields (ui-core time/ + reminder/, the schedule rows they
    // draw), compiled as source the way eufiles takes ui-core/files, and the
    // phone-shared ring sound (ui-core/src/phone: picker, random pick).
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/time")
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/reminder")
    sourceSets["main"].kotlin.srcDir("../ui-core/src/phone/kotlin")
}

// The edit items those fields bind to (AlarmEditItem & co) are one file of
// ui-core's util/ — its neighbours there need the whole home surface — so
// that ONE FILE is added to the compile, not the folder.
//
// ONE GRID, EVERYWHERE (FAMILY_UI §13; docs/EUTIME.md §8): the stopwatches and
// the timers stand on eumeter's home grid and are arranged in its edit mode —
// ui-core's grid files, as eufiles and eumessages take them, with eufiles'
// placement rules (filesmanager/FolderLayout.kt). And every chooser folds
// (cabinet/FoldedGroups.kt): the stopwatch's metric picker.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("UnitTest")) source(
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/util/AlarmConfig.kt"),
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
    )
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
