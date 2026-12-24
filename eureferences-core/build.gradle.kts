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
    // only the tests: they make a made-up Zotero folder (zotero.sqlite) and read it back. The program itself brings the
    // reader with the desktop app (eureferences-desktop), and this module still depends on nothing.
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
}

// WordFileTest reads two of Collabora's own test documents where the sources euoffice is built from are fetched:
// beside this repo by default (euoffice/fetch.sh), or the folder named with -Peuoffice.collabora=<folder>.
tasks.test {
    systemProperty(
        "euoffice.collabora",
        providers.gradleProperty("euoffice.collabora").orNull ?: rootDir.resolveSibling("euoffice-collabora").path,
    )
}
