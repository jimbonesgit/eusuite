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
    // a comic packed as 7z or tar (CB7, CBT): Apache Commons Compress (Apache-2.0) and, for 7z's LZMA, XZ for Java (public domain).
    // 1.21 is the last that stands alone (later ones bring three more libraries); both are pure Java, on the phone too
    implementation("org.apache.commons:commons-compress:1.21")
    implementation("org.tukaani:xz:1.9")

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
