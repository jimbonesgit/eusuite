import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUCALENDAR — the family's calendar (docs/EUCALENDAR.md; Jim, 2026-12-08:
// "keep it simple … reminders and managers and alarms and such already
// provide a solid basis … import gcal and outlook and any other narrow
// specific calendar service into a shared space, the eu way").
//
// ONE SHARED SPACE: its own events, calendar files (.ics) from any service,
// and the calendars already on the phone, each a named calendar with a dot
// and a switch.
//
// No INTERNET, ever (v1). READ_CALENDAR is its only permission that a person
// is asked for, and only when they tap "Show the calendars on this phone";
// it is its only permission at all (no notification of its own, 2026-12-14).
// eumeter gains nothing by it.
//
// BASICS ALONE, RICHER TOGETHER (INTEGRATION.md §10.1): with eumeter
// installed it shows eumeter's alarms and reminders on their days (read
// through the seam, opened in their home, never copied) and lends its days
// to eumeter's calendar glance (eu-common FamilyCalendar). Alone it is a
// whole calendar.
//
// core/ is plain Kotlin (the .ics reader and writer, repeats, the files),
// tested on the JVM (src/test); shared/ is every screen, in Compose with
// nothing of Android in it. The desktop module compiles both as source.
android {
    namespace  = "com.eumeter.eucalendar"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eucalendar"
        // its door to the rest of the family: provider com.eumeter.eucalendar.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eucalendar"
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
    // ONE COMPONENT PER CONTROL (Jim, 2026-11-20): the day and time fields, the segmented
    // chooser and the weekday row an event's editor uses are eumeter's own (ui-core time/, with the
    // reminder fields they are written beside), compiled as source the way eutime takes them. The
    // month's grid is eumeter's glance's (time/CalendarGlance.kt monthGrid).
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/time")
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/reminder")
}

// The edit items those fields bind to (AlarmEditItem & co) are one file of ui-core's util/: that
// ONE FILE is added to the compile, not the folder (as in eutime).
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("UnitTest")) source(
        rootProject.file("ui-core/src/main/kotlin/com/eumeter/ui/util/AlarmConfig.kt"),
    )
}

dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    // the family's plain shared code: the safe write, links, the shapes shared with eumeter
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
