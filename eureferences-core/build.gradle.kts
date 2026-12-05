// eureferences' core (docs/EUREFERENCES.md): reading citations and reference
// lists by rule, matching them both ways, the library and its importers,
// resolving a loose reference to one work, writing citations and entries in a
// style, and proposing corrections. Pure JVM with no dependencies at all (its
// small JSON reader is its own), so euoffice, a desktop app and a phone app
// can each take it as it is, and the check runs from the jar alone.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit)
}
