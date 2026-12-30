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
    // THE FAMILY'S LOOK (docs/FAMILY_UI.md): palette, type, shapes, bar,
    // settings rows, labels, icons — eu-look/kotlin, compiled here as source
    // (the family's Compose code is shared as source: JetBrains and AndroidX
    // Compose jars collide). Plain Compose + Material, nothing else of eumeter's.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // its window as a tab of another family app, and theirs in it (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    // the stage of a box with a field in it, on a phone on its side with its keyboard up (eu-look LowBox; FAMILY_UI §7)
    sourceSets["test"].kotlin.srcDir("../eu-look/test/kotlin")
}


// ONE JNA, EU-DESK'S (see libs.jna in gradle/libs.versions.toml). Plain
// "jna" beside "jna-jpms" is two copies of the same classes; the older one
// winning is what broke the tray (then a library over JNA) on 2026-11-21. Whatever
// a shared module asks for later, the plain one never reaches this program, and
// the check below fails the build if any second copy does.
configurations.all { exclude(group = "net.java.dev.jna", module = "jna") }
val checkOneJna by tasks.registering {
    // A plain file collection, not the configuration itself: the configuration cache
    // (which install-desktop.sh builds with) cannot store the latter.
    val files: FileCollection = files(configurations.named("runtimeClasspath"))
    inputs.files(files)
    doLast {
        val jna = files.files.map { it.name }.filter { Regex("^jna(-jpms)?-\\d.*\\.jar$").matches(it) }
        check(jna.size == 1) { "eusync-desktop must carry exactly one JNA (two copies break whichever loads second); found: $jna" }
    }
}
tasks.matching { it.name == "createDistributable" || it.name == "packageDeb" || it.name == "run" || it.name == "test" }
    .configureEach { dependsOn(checkOneJna) }

dependencies {
    implementation(project(":eusync-core"))
    implementation(project(":eu-desk"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.coroutines.swing)
    implementation("com.google.zxing:core:3.5.3")
    // the tray (DeskTray): the family's tray icon, eu-desk FamilyTray, over D-Bus
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)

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
                cp "${'$'}lib/eusync.png" "${'$'}lib/eusync-mark-3.png"
                sed -i 's|^Icon=.*|Icon=/opt/eusync/lib/eusync-mark-3.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eusync' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Sync' >> "${'$'}f"
            echo "Comment=Carries eumeter's record between your devices" >> "${'$'}f"
            echo 'Keywords=sync;backup;devices;' >> "${'$'}f"
            # Nearby (docs/DEVICE_LINK.md): the launcher's right-click "Send clipboard to phone", and the
            # command a keyboard shortcut can be bound to; set afresh on every run.
            sed -i -e '/^Actions=/d' -e '/^\[Desktop Action send-clipboard\]/,${'$'}d' "${'$'}f"
            echo 'Actions=send-clipboard;' >> "${'$'}f"
            printf '\n[Desktop Action send-clipboard]\nName=Send clipboard to phone\nExec=/opt/eusync/bin/eusync --send-clipboard\n' >> "${'$'}f"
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
        // Memory budget 768m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("768m")
        jvmArgs += listOf(
            "-Dawt.application.name=eusync",
            "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED",
        )
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            // JNA (eu-desk's windows) needs sun.misc.Unsafe from the
            // jlinked runtime — without this module the packaged app would
            // silently lose them.
            // dbus-java signs in to the session bus with the user's uid (jdk.security.auth).
            modules("jdk.unsupported", "jdk.security.auth")
            packageName = "eusync"
            packageVersion = "1.16.12"
            description = "eusync — keeps eumeter in sync"
            linux {
                iconFile.set(project.file("src/main/resources/eusync-tile.png"))
            }
        }
    }
}
