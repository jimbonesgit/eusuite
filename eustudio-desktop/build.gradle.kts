import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
// by `python3 scripts/family_icons.py lay eustudio`), and the launcher's icon in
// the .deb. Installed like its siblings: `./install-desktop.sh eustudio` (a .deb
// with a menu entry; docs/DESKTOP_UPDATES.md). No tray, as eutime and eubooks
// have none: it is a window that is opened and closed. While developing it is
// started with `scripts/gb :eustudio-desktop:run`.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // the family's look, compiled as source (as every family app takes it)
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // its window as a tab of another family app, and theirs in it (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    // THE STUDIO ITSELF (the open project and everything done to it) is shared with the phone: one file set, compiled by both
    sourceSets["main"].kotlin.srcDir("../eustudio/src/main/kotlin/com/eumeter/eustudio/studio")
    // THE PHONE'S SCREENS, for the tests only (PhoneSceneTest): drawn at a phone's size without a phone. What is Android's
    // stays out (the activity, its sound, its Back); the tests have their own in its place (phone/PhoneStandIn.kt).
    sourceSets["test"].kotlin.srcDir("../eustudio/src/main/kotlin/com/eumeter/eustudio/phone")
    sourceSets["test"].kotlin.exclude("MainActivity.kt", "PhoneAudio.kt", "Back.kt")
    // the stage of a box with a field in it, on a phone on its side with its keyboard up (eu-look LowBox; FAMILY_UI §7)
    sourceSets["test"].kotlin.srcDir("../eu-look/test/kotlin")
}

dependencies {
    implementation(project(":eustudio-core"))
    implementation(project(":eu-common"))
    implementation(project(":eu-desk"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    implementation(libs.org.json)   // the family socket and the shared tab strip
    testImplementation(libs.junit)
}

// each test class in a Java of its own: eu-look decides once, at its first use, whether it draws a phone or a computer
tasks.withType<Test>().configureEach { setForkEvery(1) }

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

// Same GNOME dock fix as eutime's and eubooks' deb: desktop entry named for WM_CLASS
// ("eustudio"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
tasks.matching { it.name == "packageDeb" }.configureEach {
    val debDirProvider = layout.buildDirectory.dir("compose/binaries/main/deb")
    doLast {
        val debDir = debDirProvider.get().asFile
        val deb = debDir.listFiles()?.firstOrNull { it.name.endsWith(".deb") }
            ?: error("packageDeb produced no .deb in $debDir")
        val script = """
            set -e
            rm -rf patch-work
            dpkg-deb -R '${deb.name}' patch-work
            lib=patch-work/opt/eustudio/lib
            if [ -f "${'$'}lib/eustudio-eustudio.desktop" ]; then
                mv "${'$'}lib/eustudio-eustudio.desktop" "${'$'}lib/eustudio.desktop"
            fi
            f="${'$'}lib/eustudio.desktop"
            if [ -f "${'$'}lib/eustudio.png" ]; then
                cp "${'$'}lib/eustudio.png" "${'$'}lib/eustudio-mark-1.png"
                sed -i 's|^Icon=.*|Icon=/opt/eustudio/lib/eustudio-mark-1.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eustudio' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=AudioVideo;Audio;Music;Sequencer;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that; set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Music studio' >> "${'$'}f"
            echo 'Comment=Make music from nothing: draw a sound, hum a tune, tap a beat' >> "${'$'}f"
            echo 'Keywords=music;studio;sequencer;piano roll;midi;synth;drums;record;hum;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eustudio-eustudio\.desktop|eustudio.desktop|g' "patch-work/DEBIAN/${'$'}s"
                if ! grep -q -- '--novendor' "patch-work/DEBIAN/${'$'}s"; then
                    sed -i 's|xdg-desktop-menu install |xdg-desktop-menu install --novendor |' "patch-work/DEBIAN/${'$'}s"
                    sed -i 's|xdg-desktop-menu uninstall |xdg-desktop-menu uninstall --novendor |' "patch-work/DEBIAN/${'$'}s"
                fi
            done
            dpkg-deb -b patch-work '${deb.name}'
            rm -rf patch-work
        """.trimIndent()
        val proc = ProcessBuilder("fakeroot", "bash", "-c", script)
            .directory(debDir).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "desktop-entry patch failed:\n$output" }
        println("patched StartupWMClass=eustudio into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eustudio.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection (the family's dock fix)
        jvmArgs += listOf("-Dawt.application.name=eustudio", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        @Suppress("UNCHECKED_CAST")
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets"): the project is small files; an export holds
        // the whole piece as samples for a moment (about 16 MB a minute), and one too long for that is refused in words (Studio.export).
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eustudio"
            packageVersion = "0.1.0"
            description = "eustudio — make music from nothing: draw a sound, hum a tune, tap a beat"
            linux { iconFile.set(project.file("src/main/resources/eustudio-icon.png")) }
        }
    }
}
