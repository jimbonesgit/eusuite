import java.time.Duration
import java.text.SimpleDateFormat
import java.util.Date
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eumeter desktop (Linux) — file-first client over the SAME backup folder the
// Android app writes (docs/SYNC_ENGINE_SPEC.md stage 5, pulled forward). The
// folder IS the database: this app is simply another sync writer — it reads
// data.json + journals, edits in memory, and writes through the shared merge
// engine in :core-sync. No server, no accounts, no second database.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // what the family look has only on a computer: tabs shared between the apps (eu-look/desktop)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
}

// Full JDK 17 (foojay-provisioned) for the packaging tasks — jlink/jpackage
// are stripped from JetBrains Runtime, so the Gradle JVM can't package.
val packagingJdk = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(17))
}

dependencies {
    implementation(project(":core-sync"))
    // The shared home surface — the SAME panel rendering the phone uses.
    implementation(project(":ui-core"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    // Lets javax.sound.sampled open the phone's .m4a recordings.
    implementation(libs.jaad)
    // DESKTOP NOTIFICATIONS posted by eumeter itself over the session bus
    // (Jim, 2026-11-03), so a dismissal comes back to it — GNOME tells
    // only the connection that posted. Pure Java, Unix-socket transport.
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)
    // X11 WINDOW FOCUS (Jim, 2026-11-07: an app tile brings the app's
    // open window to the front instead of starting another). Xlib through
    // JNA — _NET_CLIENT_LIST_STACKING to find it, _NET_ACTIVE_WINDOW to
    // raise it; no external tool needed.
    implementation(libs.jna)
    // the family's desktop plumbing: socket, windows, paths (eu-desk)
    implementation(project(":eu-desk"))

    testImplementation(libs.junit)
}

// euweather's graph is platform-neutral (euweather/…/core). The TEST source
// set compiles it so GraphPreviewTest can render it to a PNG — a look at the
// graph without a phone. Test-only: nothing of euweather ships in the desktop app.
kotlin.sourceSets["test"].kotlin.srcDir("../euweather/src/main/kotlin/com/eumeter/euweather/core")
kotlin.sourceSets["test"].kotlin.srcDir("../euweather/src/preview/kotlin")
// the stage of a box with a field in it, on a phone on its side with its keyboard up (eu-look LowBox; FAMILY_UI §7)
kotlin.sourceSets["test"].kotlin.srcDir("../eu-look/test/kotlin")

// Tests that drive the real screens (EditorLeaveHarnessTest and friends)
// would otherwise write carets and folds into ~/.config/eumeter — the live
// preferences of whoever runs them. Prefs honours this property for tests only.
tasks.withType<Test>().configureEach {
    // A fresh test process every 12 classes (2026-12-07): the harness tests draw off-screen frames held outside
    // Java's heap; whatever one of them forgets to close is given back when its process ends, so the suite as a
    // whole cannot grow without limit (it reached 7 GB and twice took the machine's memory).
    forkEvery = 12
    // The suite ends by itself (2026-12-07): one harness test deadlocked (its own thread drawing a scene while the
    // event thread flushed the same scene) and the run sat for 25 minutes holding the family's build lock.
    // That test now touches its scene from the event thread only and has its own four-minute limit (2026-12-13);
    // this limit stays for whatever hangs next.
    timeout.set(Duration.ofMinutes(60))
    systemProperty("eumeter.prefsDir", layout.buildDirectory.dir("test-prefs").get().asFile.absolutePath)
    // Nor knock on the eusync that is RUNNING on this machine: opening and leaving a note asks eusync for a quick
    // exchange when its port file (under the config home) answers. A test's config home is its own, with its home and
    // every other folder a program keeps things in: the root build script, "A test never sees the real home".
}

// A BUILD STAMP, so what is running can be read off the screen and out of
// the probe log instead of guessed (Jim, 2026-09-23: a deb with the same
// version number was silently skipped and an old build was being tested).
val buildStampDir = layout.buildDirectory.dir("generated/stamp")
val writeBuildStamp by tasks.registering {
    val out = buildStampDir.map { it.file("build-stamp.txt") }
    outputs.file(out)
    outputs.upToDateWhen { false }
    doLast {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date())
        out.get().asFile.apply { parentFile.mkdirs(); writeText("1.5.30 \u00b7 built $stamp") }
    }
}
sourceSets["main"].resources.srcDir(buildStampDir)
// the family's marks as tiles wear them (family-marks/<app>.png), the same files the phone app carries
sourceSets["main"].resources.srcDir("../ui-core/src/marks")
tasks.named("processResources") { dependsOn(writeBuildStamp) }

// jpackage's generated .desktop entry lacks StartupWMClass, so GNOME cannot
// match the running window (WM_CLASS "eumeter") to the launcher entry — the
// taskbar/dock then shows a generic icon. Patch it into the deb post-package
// (fakeroot keeps root:root ownership through the repack).
tasks.matching { it.name == "packageDeb" }.configureEach {
    // Resolved at configuration time — the doLast closure must not touch the
    // Project (configuration cache).
    val debDirProvider = layout.buildDirectory.dir("compose/binaries/main/deb")
    doLast {
        val debDir = debDirProvider.get().asFile
        val deb = debDir.listFiles()?.firstOrNull { it.name.endsWith(".deb") }
            ?: error("packageDeb produced no .deb in $debDir")
        // GNOME's most reliable window↔launcher match is desktop-file basename
        // == WM_CLASS ("eumeter"/"Eumeter") — rename jpackage's
        // eumeter-eumeter.desktop to eumeter.desktop, keep StartupWMClass as
        // belt-and-braces, and point the control scripts at the new name
        // (--novendor: xdg-desktop-menu refuses unprefixed names without it).
        // Every step is idempotent so re-patching an already-patched deb is safe.
        val script = """
            set -e
            rm -rf patch-work
            dpkg-deb -R '${deb.name}' patch-work
            lib=patch-work/opt/eumeter/lib
            if [ -f "${'$'}lib/eumeter-eumeter.desktop" ]; then
                mv "${'$'}lib/eumeter-eumeter.desktop" "${'$'}lib/eumeter.desktop"
            fi
            f="${'$'}lib/eumeter.desktop"
            # Cache-proof icon (as the other family apps): GNOME caches absolute-path
            # icons stubbornly; a stamped filename is a fresh cache key. Stamp 2 =
            # the mark on the family's rounded dark tile (2026-11-23); stamp 3 = the
            # family icon standard (scripts/family_icons.py, same day). Every family
            # app's stamp moves when its icon is relaid.
            if [ -f "${'$'}lib/eumeter.png" ]; then
                cp "${'$'}lib/eumeter.png" "${'$'}lib/eumeter-mark-3.png"
                sed -i 's|^Icon=.*|Icon=/opt/eumeter/lib/eumeter-mark-3.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eumeter' >> "${'$'}f"
            # THE FAMILY'S eu:// LINKS (FAM-9, docs/INTEGRATION.md §3.1): eumeter takes every eu:// link the desktop
            # hands out (a browser, a mail, a document) and passes it to its app over the family socket: a new tab
            # in that app's open window, else the app starts with it. Main.kt: FamilyOpen.dispatch.
            grep -q '%U' "${'$'}f" || sed -i '/^Exec=/ s/${'$'}/ %U/' "${'$'}f"
            sed -i '/^MimeType=/d' "${'$'}f"
            echo 'MimeType=x-scheme-handler/eu;' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Notes and tracker' >> "${'$'}f"
            echo 'Comment=Notes, habits and anything you track, kept on this computer (know thyself)' >> "${'$'}f"
            echo 'Keywords=notes;habits;tracker;journal;metrics;reminders;alarm;know thyself;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eumeter-eumeter\.desktop|eumeter.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eumeter into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.desktop.MainKt"
        // X11 WM_CLASS defaults to the mangled main-class name
        // ("com-eumeter-desktop-MainKt"), which no desktop entry matches —
        // GNOME then shows a generic gear in the dock. Main.kt pins it to
        // "eumeter" via the toolkit reflection fix; this open makes that
        // field reachable. (awt.application.name alone only works on
        // JetBrains Runtime, not the stock JDK — verified empirically.)
        // Memory budget 2g (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("2g")
        jvmArgs += listOf(
            "-Dawt.application.name=eumeter",
            "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED",
        )
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            // dbus-java signs in to the session bus with the user's uid
            // (com.sun.security.auth.module.UnixSystem) — not in the default runtime.
            modules("jdk.security.auth")
            packageName = "eumeter"
            packageVersion = "1.5.30"
            description = "eumeter — know thyself"
            linux {
                iconFile.set(project.file("src/main/resources/eumeter-tile.png"))
            }
        }
    }
}


// THE SIDESCROLL PROBE (SwipeProbe.kt): a window that shows every pointer
// event the trackpad delivers and runs the real page-flip code on them.
//   java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :desktop:swipeProbe
tasks.register<JavaExec>("swipeProbe") {
    group = "eumeter"
    description = "Open the sidescroll probe window"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.eumeter.desktop.SwipeProbeKt")
}
