import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUREFERENCES on the phone (docs/EUREFERENCES.md; Jim, 2026-12-20: "no
// eureferences in mobile?"): the window's own screens and store (shared/,
// compiled by eureferences-desktop too) on the rules in eureferences-core.
// What differs is handed in through shared/Store.kt's Side.
//
// No INTERNET and no permission at all. Files come and go through Android's
// own choosers and Share.
android {
    namespace  = "com.eumeter.eureferences"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eureferences"
        // its door to the rest of the family: provider com.eumeter.eureferences.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eureferences"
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
    // the family's PDF reading, eubooks' (:eubooks-core PdfSource; the phone's side of it: eubooks PdfPhone.kt), compiled
    // here as it stands and never written a second time
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("eubooks-pdf"))
}

val eubooksPdf = tasks.register<Sync>("eubooksPdf") {
    from("../eubooks/src/main/kotlin/com/eumeter/eubooks/PdfPhone.kt")
    // what both implement to draw a page: one small file, borrowed with them
    from("../eubooks/src/main/kotlin/com/eumeter/eubooks/shared/PagePainter.kt")
    into(layout.buildDirectory.dir("eubooks-pdf"))
}
tasks.named("preBuild") { dependsOn(eubooksPdf) }

dependencies {
    implementation(project(":eureferences-core"))
    // a PDF's pages, letters and outline, as eubooks reads them (PdfSource); PDFBox's Android port reads the letters,
    // Android's own renderer draws the pages. Bouncy Castle left out as in eubooks (only for certificate-locked PDFs)
    implementation(project(":eubooks-core"))
    implementation(libs.pdfbox.android) { exclude(group = "org.bouncycastle") }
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
