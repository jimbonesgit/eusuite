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
// No INTERNET, no permissions at all: it reads only the file it is handed
// (ExoPlayer's network-state ask is stripped in the manifest).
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
        // its door to the rest of the family: provider com.eumeter.euview.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "euview"
        minSdk        = libs.versions.minSdk.get().toInt()
        targetSdk     = libs.versions.targetSdk.get().toInt()
        // (the family's one number: gradle/eu-version.properties)
        versionCode   = rootProject.extra["euVersionCode"] as Int
        versionName   = rootProject.extra["euVersionName"] as String
        // The office engine (OpenDocument.core) is native and ships per ABI: phones (arm64) and the
        // emulator (x86_64) only, as eumessages does.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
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
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated/sharedNoteMarkdown"))
    // THE UPSTREAM ENGINES (pdf.js, foliate-js; docs/EUVIEW.md "Engines"): fetched at pinned releases by
    // euview/fetch.sh into ../euview-engines, beside the repo, never committed. Shipped when present; when
    // not, the build still succeeds and PDFs and books open in the shared viewers instead.
    val engines = rootProject.file("../euview-engines/out/assets")
    if (engines.resolve("engines").isDirectory) sourceSets["main"].assets.srcDir(engines)
    else logger.lifecycle("euview: no engines at ${engines.path} - run euview/fetch.sh for pdf.js and foliate-js (building without them)")
}

// The one note file euview needs, copied in at build time (a srcDir must be
// a directory, and the rest of ui/note depends on the merge engine).
val sharedNoteMarkdown = tasks.register<Sync>("sharedNoteMarkdown") {
    from("../ui-core/src/main/kotlin/com/eumeter/ui/note") { include("NoteMarkdown.kt") }
    into(layout.buildDirectory.dir("generated/sharedNoteMarkdown"))
}
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("Kotlin") }.configureEach { dependsOn(sharedNoteMarkdown) }

// OpenDocument.core 7.8.0's AAR declares minCompileSdk 36 because it was built that way; its bindings are
// plain Java over JNI and use nothing from API 36. This build's AGP (8.7.3) stops at compileSdk 35, so the
// AAR-metadata check (only that check) is off for euview until the family moves AGP/compileSdk up.
tasks.matching { it.name.startsWith("check") && it.name.endsWith("AarMetadata") }.configureEach { enabled = false }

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
    implementation(libs.coroutines.android)
    // THE PLAYER (2026-11-18): Media3 ExoPlayer, the player Android's own apps use. The platform
    // MediaPlayer it replaces turned down whole classes of files (mkv/avi/flac in some builds, a
    // provider that hands out a pipe instead of a seekable file) and could only seek to keyframes.
    // ExoPlayer brings no permission of its own that euview keeps: the one its manifest asks for
    // (network state) is removed again in euview's manifest, and it is only ever given the file
    // euview was handed (content://, file://, or bytes from inside an archive).
    implementation("androidx.media3:media3-exoplayer:1.5.1")

    // THE BORROWED VIEWERS (docs/EUVIEW.md, docs/EUVIEW_BASE.md route C: open source over home-made).
    // Pictures: Telephoto (Apache-2.0) zooms and pans and SUB-SAMPLES — only the tiles on screen are
    // decoded, at the resolution the zoom needs — so a deep zoom stays sharp and never draws a too-big
    // bitmap (the old viewer's "goes dark"). Coil 3 (Apache-2.0) decodes: the platform's formats
    // (HEIF/AVIF where the phone has them), GIF and animated WebP, SVG, a video's frame for thumbnails.
    // No network module: Coil here only ever reads local files.
    implementation(libs.telephoto.zoomable.image.coil3)
    implementation(libs.coil3.compose)
    implementation(libs.coil3.gif)
    implementation(libs.coil3.svg)
    implementation(libs.coil3.video)
    // Code in colour: Highlights (Apache-2.0), a small pure-Kotlin highlighter (CodeColours.kt).
    implementation(libs.highlights)
    // The web engines' host (pdf.js, foliate-js): WebViewAssetLoader serves their files and the open
    // document from inside the app — never a socket, never the network (Engines.kt).
    implementation(libs.androidx.webkit)
    // Office: OpenDocument.core (MPL-2.0), the engine of OpenDocument Reader — ODF, OOXML, legacy
    // Office and iWork laid out as HTML pages, light editing written back (OfficeEngine.kt). Its Java
    // bindings are plain Java; the Kotlin stdlib it declares (2.2) is left out, as this build is on 2.0.
    // Its pages are served by asking the engine directly (HtmlService.write), never its localhost
    // server: euview keeps no INTERNET permission (docs/EUOFFICE_RESEARCH.md).
    implementation(libs.odr.core.android) { exclude(group = "org.jetbrains.kotlin") }

    testImplementation(libs.junit)
}
