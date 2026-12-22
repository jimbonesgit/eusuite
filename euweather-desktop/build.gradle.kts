import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.time.Duration

// euweather desktop — the forecast graph, the folds, Climate, Explore's data
// and tables, places and settings, on THE SAME CODE AS THE PHONE: euweather's
// core/ (parsing, the graph, the tables, the explorer, the plots) and shared/
// (every screen, the store) are compiled HERE AS SOURCE, the way euweather's
// are — one set of files, two toolchains. What the platform does its own way
// is injected through shared/Host.kt (WeatherHost), never forked: here that
// is the window, Escape for Back, the save dialog, the desktop's notifications
// and the family socket.
//
// Same services, same caches, same manners as the phone: Open-Meteo for the
// forecast, the models, climate and search (core/OpenMeteo, the same URLs and
// User-Agent), a kept answer per place renewed only when older than half an
// hour, never more than once a minute by hand. No map (the phone's is a
// WebView): the radar round a place is drawn by euweather itself
// (shared/RadarView.kt — RainViewer's frame list and nine small tiles a
// picture, asked only while a radar is open).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // shared with the phone module as source (see the note at the top)
    sourceSets["main"].kotlin.srcDir("../euweather/src/main/kotlin/com/eumeter/euweather/core")
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    sourceSets["main"].kotlin.srcDir("../euweather/src/main/kotlin/com/eumeter/euweather/shared")
    // the phone's JVM tests run here too (the very same files), against the same captured answers — nothing touches the network
    sourceSets["test"].kotlin.srcDir("../euweather/src/test/kotlin")
}
sourceSets["test"].resources.srcDir("../euweather/src/test/resources")

// ONE JNA (eusync-desktop's build says why: two copies turned its tray into a white square).
configurations.all { exclude(group = "net.java.dev.jna", module = "jna") }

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
    // THE TRAY (DeskTray): the family's tray icon, eu-desk FamilyTray, over D-Bus (2026-11-27: no tray library)
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)
    testImplementation(libs.junit)
}

// Same GNOME dock fix as eusync's/eumeter's deb: desktop entry named for WM_CLASS
// ("euweather"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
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
            lib=patch-work/opt/euweather/lib
            if [ -f "${'$'}lib/euweather-euweather.desktop" ]; then
                mv "${'$'}lib/euweather-euweather.desktop" "${'$'}lib/euweather.desktop"
            fi
            f="${'$'}lib/euweather.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/euweather.png" ]; then
                cp "${'$'}lib/euweather.png" "${'$'}lib/euweather-mark-2.png"
                sed -i 's|^Icon=.*|Icon=/opt/euweather/lib/euweather-mark-2.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=euweather' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Weather' >> "${'$'}f"
            echo 'Comment=The forecast as one graph, every figure with its source' >> "${'$'}f"
            echo 'Keywords=forecast;rain;temperature;radar;wind;climate;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|euweather-euweather\.desktop|euweather.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=euweather into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.euweather.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17
        // without it, and then the dock cannot pin the app (see eufiles-desktop).
        jvmArgs += listOf("-Dawt.application.name=euweather", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 512m (docs/DESKTOP_INSTALL.md, "Memory budgets"): thirty years of daily
        // climate per place and Explore's tables of several places since 1940 are held while shown.
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("512m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            // JNA (eu-desk's X11) needs sun.misc.Unsafe from the jlinked runtime; dbus-java (the tray, eu-desk
            // FamilyTray) signs in to the session bus with the user's uid (com.sun.security.auth.module.UnixSystem)
            modules("jdk.unsupported", "jdk.security.auth")
            packageName = "euweather"
            packageVersion = "0.1.0"
            description = "euweather — the forecast as one graph, with its figures and sources"
            linux { iconFile.set(project.file("src/main/resources/euweather-icon.png")) }
        }
    }
}

// A fresh test process for every class (2026-12-22): these tests draw off-screen frames held outside Java's heap,
// and run in one process the suite reached the 7 GB cap of scripts/gb and was ended by the kernel every time, so
// it had never run whole. Same cure as eumeter's computer suite (desktop/build.gradle.kts).
tasks.withType<Test>().configureEach {
    forkEvery = 1
    timeout.set(Duration.ofMinutes(45))
}
