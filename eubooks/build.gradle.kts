import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUBOOKS — the family's reader for the person's own books, and the way a
// Kindle life comes over (docs/EUBOOKS.md). No INTERNET, no permissions.
//
// com/eumeter/eubooks/shared is PLATFORM-NEUTRAL on purpose (Compose and the
// JVM only, no android.*): eubooks-desktop compiles the same directory. The
// book formats, the Kindle import and the highlight rows are :eubooks-core.
android {
    namespace  = "com.eumeter.eubooks"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eubooks"
        // its door to the rest of the family: provider com.eumeter.eubooks.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eubooks"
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
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md), compiled here as source as every family app takes it
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}

dependencies {
    implementation(project(":eubooks-core"))
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.coroutines.android)
    // a PDF's letters and pictures (Apache PDFBox's Android port, Apache-2.0); its pages are drawn by Android's own PdfRenderer.
    // Left out: Bouncy Castle, which it wants only for PDFs locked with a certificate (some 8 MB)
    implementation(libs.pdfbox.android) { exclude(group = "org.bouncycastle") }

    testImplementation(libs.junit)
    // Android's own org.json is a stub in JVM unit tests; this is the real one.
    testImplementation(libs.org.json)
}
