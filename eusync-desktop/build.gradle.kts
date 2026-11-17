import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eusync desktop — the tray courier (docs/EUSYNC_SPEC.md): carries room
// folders between local mirrors and their endpoints, keeps syncing in the
// background (no Doze wars on desktop — a timer is enough), and shows
// status in the system tray. Same invite codes as the Android eusync; the
// sync algorithm and recipes live once in :eusync-core.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
}

val packagingJdk = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(17))
}

kotlin {
    sourceSets["main"].kotlin.srcDir(layout.buildDirectory.dir("generated/sharedFamilyLook"))
}

// THE FAMILY'S LOOK, shared rather than copied (docs/FAMILY_UI.md): the theme
// (eumeter's palette, type and shapes) and the common parts (bar, settings
// rows, one-line labels, the icon for each meaning) are ui-core's own files,
// taken in at build time exactly as eumessages takes them. Three files of
// plain Compose + Material: no ui-core dependency, nothing else of eumeter's
// comes with them.
val sharedFamilyLook = tasks.register<Sync>("sharedFamilyLook") {
    from("../ui-core/src/main/kotlin/com/eumeter/ui/files") { include("EuFamilyTheme.kt", "EuFamilyParts.kt", "EuGlyphs.kt") }
    into(layout.buildDirectory.dir("generated/sharedFamilyLook"))
}
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("Kotlin") }.configureEach { dependsOn(sharedFamilyLook) }

dependencies {
    implementation(project(":eusync-core"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.coroutines.swing)
    implementation("com.google.zxing:core:3.5.3")
    // Java's AWT tray drops PNG transparency on Linux (the opaque-square
    // saga) — dorkbox talks AppIndicator/SNI directly and composites right.
    implementation("com.dorkbox:SystemTray:4.4")

    testImplementation(libs.junit)
}

// Same GNOME dock fix as eumeter's deb: rename jpackage's desktop entry to
// match WM_CLASS ("eusync"), pin StartupWMClass, keep xdg happy (--novendor).
// Idempotent; fakeroot preserves root:root through the repack.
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
            lib=patch-work/opt/eusync/lib
            if [ -f "${'$'}lib/eusync-eusync.desktop" ]; then
                mv "${'$'}lib/eusync-eusync.desktop" "${'$'}lib/eusync.desktop"
            fi
            f="${'$'}lib/eusync.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/eusync.png" ]; then
                cp "${'$'}lib/eusync.png" "${'$'}lib/eusync-mark-1.10.png"
                sed -i 's|^Icon=.*|Icon=/opt/eusync/lib/eusync-mark-1.10.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eusync' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eusync-eusync\.desktop|eusync.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eusync into ${deb.name}")
    }
}

// The Drive key is gitignored, so a fresh clone builds a desktop app whose
// "Google Drive" button dead-ends. That used to ship silently and land the
// user in a dialog asking for an OAuth client id. Now every packaging run
// says so out loud.
//
// The message is decided at CONFIGURATION time and baked into a String,
// because a task action that reads anything script-shaped (a `val` holding
// a File, `logger`, `project`) keeps a `this$0` back-reference to the build
// script — which the configuration cache refuses to serialize, and which
// failed packageDeb outright. Capturing one already-built String, and
// registering the action only when there IS a warning, leaves nothing for
// the cache to choke on.
val driveKeyWarning: String? = project
    .file("src/main/resources/drive-client.properties")
    .let { f ->
        val lines = if (f.exists()) f.readLines() else emptyList()
        fun value(k: String) = lines.firstOrNull { it.startsWith("$k=") }
            ?.substringAfter("=")?.trim().orEmpty()
        if (value("clientId").isNotEmpty() && value("clientSecret").isNotEmpty()) {
            null
        } else {
            "\n*** eusync-desktop: no Google Drive key " +
                "(src/main/resources/drive-client.properties).\n" +
                "*** This build's \"Google Drive\" option will not work; " +
                "WebDAV is unaffected.\n" +
                "*** Fix: copy drive-client.properties.example beside it and " +
                "fill in a DESKTOP-type OAuth client (eusync/README.md).\n"
        }
    }

if (driveKeyWarning != null) {
    val warning: String = driveKeyWarning
    tasks.matching { it.name == "packageDeb" || it.name == "run" }.configureEach {
        doFirst { println(warning) }
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eusync.desktop.MainKt"
        jvmArgs += listOf(
            "-Dawt.application.name=eusync",
            "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED",
        )
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            // JNA (under dorkbox's tray) needs sun.misc.Unsafe from the
            // jlinked runtime — without this module the packaged app would
            // silently fall back to the broken AWT tray.
            modules("jdk.unsupported")
            packageName = "eusync"
            packageVersion = "1.16.12"
            description = "eusync — keeps eumeter in sync"
            linux {
                iconFile.set(project.file("src/main/resources/eusync-icon.png"))
            }
        }
    }
}
