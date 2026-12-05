// eubooks' core (docs/EUBOOKS.md): what the reader and the Kindle import share and
// what has no screen — folding text for comparison, the highlight anchor, the
// annotation rows, the Kindle parsers (the apps' "Export notebook", the
// e-reader's My Clippings.txt), matching Kindle books to the library and
// placing each highlight in the person's own copy. Pure JVM, consumed by the
// phone and desktop apps when they exist. org.json is compileOnly for the
// same reason as :eusafe-core (Android ships it); JVM consumers add it.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":eu-common"))
    compileOnly(libs.org.json)
    // chapters (XHTML), the package file and the contents are read with jsoup (MIT); nothing is fetched
    implementation("org.jsoup:jsoup:1.19.1")

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
