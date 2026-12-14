// eusafe's core (docs/EUSAFE.md): the recovery phrase, key derivation, the
// sealed-line vault format, one-time codes and the password generator. Pure
// JVM on the platform's own crypto (javax.crypto, java.security) — no crypto
// library — consumed by :eusafe (Android) and :eusafe-desktop. org.json is
// compileOnly for the same reason as :core-sync (Android ships it); JVM
// consumers add the artifact.
//
// recovery/Recover.java is NOT compiled here: it is a single-file program for
// `java Recover.java <folder>` on any machine with a JDK, kept beside the core
// and exercised by RecoverToolTest against vaults this core writes.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // the safe write (eu-common): the family's plain shared code
    api(project(":eu-common"))
    compileOnly(libs.org.json)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

tasks.test {
    inputs.file("recovery/Recover.java")
    // The hardening suite (docs/EUSAFE.md §14.3): its property and fuzz tests run a few seconds each by default.
    // EUSAFE_SOAK=<seconds> gives each of them that long instead; EUSAFE_SEED=<n> starts them at that seed (a
    // failure prints the seed that reproduces it).
    systemProperty("eusafe.soak", System.getenv("EUSAFE_SOAK") ?: "")
    systemProperty("eusafe.seed", System.getenv("EUSAFE_SEED") ?: "")
    maxHeapSize = "1g"
}
