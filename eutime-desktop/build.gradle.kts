import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eutime desktop (docs/EUTIME.md C5) — Clock · Alarms · Timers · Stopwatch
// on the same code as the phone: the time maths, laps and own alarms
// (eutime core/) and the tabs and stopwatch pieces (eutime shared/) are
// compiled HERE AS SOURCE, the way ui-core is shared with eumeter's phone —
// one set of files, two toolchains. Only the window, the store files, the
// eumeter door client and the own engine's notifications are desktop code.
//
// BASICS ALONE, RICHER TOGETHER: with eumeter desktop running, every alarm,
// timer and reminder is eumeter's, read and changed through its family
// socket (FamilyClock ops, answered by eumeter's ClockDesk); eumeter's own
// engine does the notifying and eutime rings nothing. Without it, eutime's
// plain own alarms and timers notify while eutime runs. No network.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // shared with the phone module as source (see the note at the top)
    sourceSets["main"].kotlin.srcDir("../eutime/src/main/kotlin/com/eumeter/euclock/core")
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    sourceSets["main"].kotlin.srcDir("../eutime/src/main/kotlin/com/eumeter/euclock/shared")
    // the phone's JVM tests of core/ run here too (the very same files)
    sourceSets["test"].kotlin.srcDir("../eutime/src/test/kotlin")
    // the stage of a box with a field in it, on a phone on its side with its keyboard up (eu-look LowBox; FAMILY_UI §7)
    sourceSets["test"].kotlin.srcDir("../eu-look/test/kotlin")
}

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

dependencies {
    implementation(project(":ui-core"))
    implementation(project(":eu-common"))
    implementation(project(":eu-desk"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

// Same GNOME dock fix as eusync's/eumeter's deb: desktop entry named for WM_CLASS
// ("eutime"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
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
            lib=patch-work/opt/eutime/lib
            if [ -f "${'$'}lib/eutime-eutime.desktop" ]; then
                mv "${'$'}lib/eutime-eutime.desktop" "${'$'}lib/eutime.desktop"
            fi
            f="${'$'}lib/eutime.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/eutime.png" ]; then
                cp "${'$'}lib/eutime.png" "${'$'}lib/eutime-mark-2.png"
                sed -i 's|^Icon=.*|Icon=/opt/eutime/lib/eutime-mark-2.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eutime' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;Clock;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Clock' >> "${'$'}f"
            echo 'Comment=Clock, world clocks, alarms, timers and stopwatches' >> "${'$'}f"
            echo 'Keywords=alarm;timer;stopwatch;world clock;time;reminder;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eutime-eutime\.desktop|eutime.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eutime into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.euclock.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17
        // without it, and then the dock cannot pin the app (see eufiles-desktop).
        jvmArgs += listOf("-Dawt.application.name=eutime", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eutime"
            packageVersion = "0.1.0"
            description = "eutime — the clock, every alarm and timer, and stopwatches"
            linux { iconFile.set(project.file("src/main/resources/eutime-icon.png")) }
        }
    }
}
