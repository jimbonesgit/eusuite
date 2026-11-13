import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUVIEW — the eu family's file VIEWER (and later editor). History,
// 2026-11-13: built as euview, renamed eufiles, then split in two the same
// day (Jim: "j for eufiles as a file manager and i3 … as euview for the
// viewer … two distinct functions that both warrant an app"):
//   euview  = where any file is OPENED (Open with / Share from any app),
//   eufiles = where files are ORGANISED across systems and devices (not built
//             yet; docs/FILES_ROADMAP.md §5.1).
// euview: any app's "Open with" /
// Share can hand it a file, and it shows it with the viewers eumeter itself
// uses (ui-core/files, docs/FILES_ROADMAP.md §3). Kept out of eumeter's own
// manifest so eumeter never appears in every "Open with" sheet on the phone.
// No INTERNET, no permissions at all: it reads only the file it is handed.
//
// SOURCE SHARING, like :app's: the viewers are compiled straight from
// ui-core/src/main/kotlin/com/eumeter/ui/files (self-contained by design),
// plus the note markdown renderer (NoteMarkdown.kt, dependency-free) so a
// .md file reads exactly as a note does in eumeter.
android {
    namespace  = "com.eumeter.euview"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.euview"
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
    sourceSets["main"].kotlin.srcDir("../ui-core/src/main/kotlin/com/eumeter/ui/files")
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated/sharedNoteMarkdown"))
}

// The one note file euview needs, copied in at build time (a srcDir must be
// a directory, and the rest of ui/note depends on the merge engine).
val sharedNoteMarkdown = tasks.register<Sync>("sharedNoteMarkdown") {
    from("../ui-core/src/main/kotlin/com/eumeter/ui/note") { include("NoteMarkdown.kt") }
    into(layout.buildDirectory.dir("generated/sharedNoteMarkdown"))
}
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("Kotlin") }.configureEach { dependsOn(sharedNoteMarkdown) }

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.coroutines.android)
}
