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
// :app reaches these files through com.eumeter.ui.*, converting its own
// Room-backed domain models at the edge (app/ui/PanelAdapters.kt). Platform
// differences that genuinely exist are injected rather than forked:
// LocalPointerDialect (touch vs mouse timings) and LocalDismissHandler
// (system back vs Escape), both provided by each platform's EumeterTheme.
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
    // THE FAMILY LOOK (eu-look): shared as source like this module itself,
    // so the desktop apps that take ui-core as a jar get it with ui-core.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
}

dependencies {
    compileOnly(libs.org.json)
    // The diff colour grammar (note/DiffColors) is keyed by the merge
    // engine's piece kinds, so the two apps cannot colour a change
    // differently. :app compiles these sources itself and already has it.
    implementation(project(":core-sync"))

    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
