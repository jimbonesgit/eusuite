// The portable sync engine (docs/SYNC_ENGINE_SPEC.md): merge, identity,
// journals, ingest planning — pure Kotlin + org.json, no Android. Consumed by
// :app (Android) and :desktop (Linux). org.json is compileOnly here because
// Android SHIPS it in the platform — bundling a second copy would clash;
// :desktop adds the real artifact itself.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // conflict-copy names, the safe write: the family's shared plain code
    api(project(":eu-common"))
    compileOnly(libs.org.json)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
