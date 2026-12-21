import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// EUINSTALLER: puts the family's apps on a phone and keeps them up to date (docs/EUINSTALLER.md; Jim, 2026-12-18:
// "eusync as the updater ... consider whether should be eusync itself or a new app, euinstaller or suchlike, since
// principle is slightly different. euinstaller could house fr-droid or open source repos").
//
// A new app, not eusync: eusync holds the record and the sign-in to the person's cloud; an installer holds the power
// to put programs on the phone. Each keeps only its own. It reads one signed list from the public releases
// (scripts/release/make-index.py), and installs only files that list names, signed with the family's key.
//
// core/ is plain Kotlin, tested on the JVM.
android {
    namespace  = "com.eumeter.euinstaller"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.euinstaller"
        // its door to the rest of the family: provider com.eumeter.euinstaller.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "euinstaller"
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

dependencies {
    implementation(project(":eu-seam"))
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
    testImplementation(libs.org.json)
}
