// eustudio desktop (docs/EUSTUDIO.md): the first window of the studio. The
// project format, the instruments, the engine and the ways in are all
// :eustudio-core; here are only the window, the sound card (javax.sound:
// output line, microphone, MIDI in), the folder watcher and the screens.
//
// No network, no AI inside: a helper such as Claude Code works from outside,
// on the project's plain files, and this window follows what changes.
//
// Its mark is S6 (Jim, 2026-12-04), the window's icon
// (src/main/resources/eustudio-icon.png, drawn from docs/marks/eustudio/mark-S6.xml
// by `python3 scripts/family_icons.py lay eustudio`). No tray, no .deb and no
// line in install-desktop.sh yet: it is started with
// `scripts/gb :eustudio-desktop:run`.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // the family's look, compiled as source (as every family app takes it)
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
}

dependencies {
    implementation(project(":eustudio-core"))
    implementation(project(":eu-common"))
    implementation(project(":eu-desk"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

compose.desktop {
    application {
        mainClass = "com.eumeter.eustudio.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection (the family's dock fix)
        jvmArgs += listOf("-Dawt.application.name=eustudio", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
    }
}
