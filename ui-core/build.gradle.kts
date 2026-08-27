// The portable home surface — panel rendering, grid layout, colour model and
// gesture semantics. Pure Kotlin + Compose + org.json, no Android.
//
// WHY THIS MODULE COMPILES FOR DESKTOP ONLY, yet is SHARED with :app
// ------------------------------------------------------------------
// Android resolves Compose from `androidx.compose.*` artifacts; desktop
// resolves it from `org.jetbrains.compose.*`. Both expose the SAME
// `androidx.compose.*` package names, so the SOURCE is portable — but a
// single precompiled jar is not: whichever Compose it was built against
// would collide on the other platform.
//
// So the sharing happens at the source level. :desktop depends on this
// module normally; :app adds `ui-core/src/main/kotlin` to its own source
// set (see app/build.gradle.kts) and compiles the same files against
// androidx Compose. One set of files, one set of rules, two toolchains —
// and no way for the platforms to drift apart again.
//
// org.json is compileOnly for the same reason it is in :core-sync — Android
// ships it in the platform, so bundling a second copy would clash.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    compileOnly(libs.org.json)

    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
