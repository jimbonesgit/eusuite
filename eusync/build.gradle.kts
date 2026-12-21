import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace  = "com.eumeter.eusync"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.eumeter.eusync"
        // its door to the rest of the family: provider com.eumeter.eusync.family (eu-seam)
        manifestPlaceholders["euFamilyName"] = "eusync"
        minSdk        = libs.versions.minSdk.get().toInt()
        targetSdk     = libs.versions.targetSdk.get().toInt()
        // (the family's one number: gradle/eu-version.properties)
        versionCode   = rootProject.extra["euVersionCode"] as Int
        versionName   = rootProject.extra["euVersionName"] as String
    }

    // RELEASE SIGNING — from keystore.properties at the repo root
    // (gitignored; see the Play launch runbook). Absent file = unsigned
    // build, exactly as before, so nothing here breaks a dev machine.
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

    // THE PICKER KEY — the browser API key Google's folder chooser needs
    // (Cloud console → Credentials → API key, Picker API enabled, same
    // project as the OAuth client). Joining a Drive room cannot work
    // without it: drive.file only lets eusync see folders it created, and
    // the user picking the room in Google's own chooser is the one thing
    // that grants access to the host's folder.
    //
    // Kept OUT of git like the desktop's client secret, and read at
    // configuration time into a string resource — absent, the app says so
    // in plain words instead of opening a blank chooser.
    val pickerKey: String = rootProject.file("drive-picker.properties")
        .let { f ->
            if (!f.exists()) "" else f.readLines()
                .firstOrNull { it.startsWith("apiKey=") }
                ?.substringAfter("=")?.trim().orEmpty()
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    // WHICH CODE IS ON THE PHONE. Builds come from the working tree, and an
    // install that silently failed has cost an afternoon before (see
    // install-phone.sh) — so the app says when it was built, in Settings.
    defaultConfig {
        buildConfigField(
            "String", "BUILD_TIME",
            "\"" + SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date()) + "\"",
        )
    }

    // Only defined when there IS a key: DrivePicker treats a missing
    // resource as "not set up" and explains the gap, which is a better
    // failure than an empty string reaching Google.
    if (pickerKey.isNotEmpty()) {
        defaultConfig {
            resValue("string", "drive_picker_api_key", pickerKey)
        }
    }
    // The static JOIN PAGE (docs/play-store/join.html), when one is
    // published: invites then lead with one tappable link. Same file as
    // the picker key; blank = the message carries the code and the Drive
    // link only, exactly as before.
    val joinPage: String = rootProject.file("drive-picker.properties")
        .let { f ->
            if (!f.exists()) "" else f.readLines()
                .firstOrNull { it.startsWith("joinPage=") }
                ?.substringAfter("=")?.trim().orEmpty()
        }
    defaultConfig {
        resValue("string", "eusync_join_page", joinPage)
    }
}

android {
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md): palette, type, shapes, bar,
    // settings rows, labels, icons — eu-look/kotlin, compiled here as source
    // (the family's Compose code is shared as source: JetBrains and AndroidX
    // Compose jars collide). Plain Compose + Material, nothing else of eumeter's.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the phone's one host for the family's own status bar while the clock is hidden (EuClockBar)
    sourceSets["main"].kotlin.srcDir("../eu-look/android")
}


dependencies {
    // the family seam: one permission, one provider, one client (eu-seam)
    implementation(project(":eu-seam"))
    // Nearby's plain helpers are tested on the JVM (src/test)
    testImplementation(libs.junit)
    // The shared transport core: endpoint recipes, mirror sync, invite
    // codec — one algorithm for the Android and desktop couriers.
    implementation(project(":eusync-core"))

    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.documentfile)
    implementation(libs.coroutines.android)
    // The family's widget face and tone picker (the home-screen widget, Widget.kt).
    implementation(project(":eu-widget-kit"))
    implementation(libs.work.runtime.ktx)

    // Google sign-in + OAuth token for the Drive REST API (no heavy Drive
    // SDK — raw REST over HttpURLConnection keeps the app auditable).
    //
    // 21.5.0 IS A FLOOR, NOT A PREFERENCE. Joining a shared room needs
    // Google's own picker, and the only integration Google supports on
    // mobile is the one built into this library (AuthorizationRequest's
    // PICKER_* resource parameters). 21.4.0 can ASK for the picker but has
    // no AuthorizationResult.getTokenResponseParams(), so the app could
    // never read back which folder was chosen — the one thing the join
    // exists to learn. See DrivePicker.
    //
    // And a CEILING for now: 22.0.0 deletes GoogleSignIn, which is still
    // how this app finds its account and its token (MainActivity,
    // EusyncWorker). Moving to Credential Manager is its own change with
    // its own testing; it is not a thing to do on the way past while
    // fixing the join.
    implementation("com.google.android.gms:play-services-auth:21.6.0")

    // QR rendering (zxing) + scanning via Play Services' code scanner —
    // scanning runs in a Google-provided activity, so eusync itself still
    // needs NO camera permission (the app stays auditable).
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

}
