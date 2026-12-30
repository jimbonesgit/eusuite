import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eucalendar desktop (docs/EUCALENDAR.md) — the phone's calendar on the same
// code: the .ics reader and writer, repeats and the files (eucalendar core/)
// and every screen (eucalendar shared/) are compiled HERE AS SOURCE, the way
// eutime's and euweather's are: one set of files, two toolchains. Only the
// window, the file dialogs and the family socket are desktop code.
//
// BASICS ALONE, RICHER TOGETHER: with eumeter desktop running, its alarms and
// reminders show on their days (read over its family socket, opened in their
// home), and eumeter's calendar glance is lent the days. The calendars "on
// this device" are the phone's thing (Android's calendar provider): the
// desktop does not offer them. No network.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // shared with the phone module as source (see the note at the top)
    sourceSets["main"].kotlin.srcDir("../eucalendar/src/main/kotlin/com/eumeter/eucalendar/core")
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    sourceSets["main"].kotlin.srcDir("../eucalendar/src/main/kotlin/com/eumeter/eucalendar/shared")
    // the phone's JVM tests of core/ run here too (the very same files)
    sourceSets["test"].kotlin.srcDir("../eucalendar/src/test/kotlin")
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

// Same GNOME dock fix as eutime's deb: desktop entry named for WM_CLASS
// ("eucalendar"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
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
            lib=patch-work/opt/eucalendar/lib
            if [ -f "${'$'}lib/eucalendar-eucalendar.desktop" ]; then
                mv "${'$'}lib/eucalendar-eucalendar.desktop" "${'$'}lib/eucalendar.desktop"
            fi
            f="${'$'}lib/eucalendar.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/eucalendar.png" ]; then
                cp "${'$'}lib/eucalendar.png" "${'$'}lib/eucalendar-mark-1.png"
                sed -i 's|^Icon=.*|Icon=/opt/eucalendar/lib/eucalendar-mark-1.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eucalendar' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Office;Calendar;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that ; set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Calendar' >> "${'$'}f"
            echo 'Comment=Your own events and every calendar you bring in, in one place' >> "${'$'}f"
            echo 'Keywords=calendar;events;agenda;ics;icalendar;month;reminder;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eucalendar-eucalendar\.desktop|eucalendar.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eucalendar into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eucalendar.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17
        // without it, and then the dock cannot pin the app (see eufiles-desktop).
        jvmArgs += listOf("-Dawt.application.name=eucalendar", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eucalendar"
            packageVersion = "0.1.0"
            description = "eucalendar — your own events and every calendar you bring in"
            linux { iconFile.set(project.file("src/main/resources/eucalendar-icon.png")) }
        }
    }
}
