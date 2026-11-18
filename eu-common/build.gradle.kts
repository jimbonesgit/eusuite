// eu-common — the eu family's plain shared code (docs/INTEGRATION_BUILD.md §3).
//
// What every app, phone or desktop, would otherwise write for itself: the
// safe file write, CSV, the family's app list and `eu://` links, conflict-copy
// names, the search matcher, the use-stream shape. Pure Kotlin on the JVM:
// no Android, no Compose, nothing of eumeter's record — so an app with
// internet may depend on it and still never hold record-reading code.
//
// Depends on nothing in the repo. org.json is compileOnly for the same reason
// as :core-sync (Android ships it); JVM consumers add the artifact.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly(libs.org.json)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
