plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.android)
}

// eu-seam — how one family app on the phone speaks to another
// (docs/INTEGRATION_BUILD.md §3–4).
//
//   - one permission, FAMILY_SEAM (signature: only apps signed alike hold it);
//   - one provider per app, authority com.eumeter.<name>.family, declared
//     HERE and named per app by a manifest placeholder (euFamilyName);
//   - one client, EuSeam.call: the other app's answer, or null — and a null,
//     an exception, a missing app and a slow one all mean "absent";
//   - EuSeam.open: hand an eu:// link to the app it names.
//
// No Compose, no network, no Android permission a person is asked for.
// eu-widget-kit stays beside it, as it is.
android {
    namespace  = "com.eumeter.seam"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(project(":eu-common"))
    testImplementation(libs.junit)
}
