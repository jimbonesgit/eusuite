// The portable transport core of eusync (docs/EUSYNC_SPEC.md): endpoint
// recipes (Drive REST, WebDAV), the dumb mirror sync, and the invite codec —
// pure JVM, consumed by :eusync (Android) and :eusync-desktop. org.json is
// compileOnly for the same reason as :core-sync (Android ships it); JVM
// consumers add the artifact.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly(libs.org.json)
    // Conflict copies must carry the exact names the merge engine heals.
    api(project(":core-sync"))
    // WebDAV needs nonstandard verbs (PROPFIND/MKCOL) that HttpURLConnection
    // refuses; OkHttp is the boring, ubiquitous answer.
    api("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation(libs.junit)
    // the vault's whole way, computer to phone, with eusafe's own code on both ends (VaultToPhoneTest)
    testImplementation(project(":eusafe-core"))
    // the library's whole way between two devices, with eureferences' own code on both ends (RefsPassTest)
    testImplementation(project(":eureferences-core"))
    testImplementation(libs.org.json)
}
