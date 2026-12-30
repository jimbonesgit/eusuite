import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eufiles desktop — the same file manager as the phone (the screens are
// ui-core's filesmanager, shared), over plain folders: link any folder,
// browse every device's folders, "If lost…", open or restore backup copies,
// and back up with eusync. No network, like the phone app: the inventories
// and backups live in the eumeter folder, which eusync carries.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // what the family look has only on a computer: the window's own bar, tabs shared between the apps (eu-look/desktop)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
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
    // standing in for GNOME's Files when the person turns it on: org.freedesktop.FileManager1 on the session bus (SystemFiles)
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)
    testImplementation(libs.junit)
}

// Same GNOME dock fix as eusync's/eumeter's deb: desktop entry named for WM_CLASS
// ("eufiles"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
tasks.matching { it.name == "packageDeb" }.configureEach {
    val debDirProvider = layout.buildDirectory.dir("compose/binaries/main/deb")
    val euOpen = rootProject.file("scripts/desktop-runtime/eu-open").absolutePath
    inputs.file(euOpen)
    val ownShare = layout.projectDirectory.dir("package/usr/share").asFile
    inputs.dir(ownShare)
    doLast {
        val debDir = debDirProvider.get().asFile
        val deb = debDir.listFiles()?.firstOrNull { it.name.endsWith(".deb") }
            ?: error("packageDeb produced no .deb in $debDir")
        val script = """
            set -e
            rm -rf patch-work
            dpkg-deb -R '${deb.name}' patch-work
            lib=patch-work/opt/eufiles/lib
            if [ -f "${'$'}lib/eufiles-eufiles.desktop" ]; then
                mv "${'$'}lib/eufiles-eufiles.desktop" "${'$'}lib/eufiles.desktop"
            fi
            f="${'$'}lib/eufiles.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/eufiles.png" ]; then
                cp "${'$'}lib/eufiles.png" "${'$'}lib/eufiles-mark-2.png"
                sed -i 's|^Icon=.*|Icon=/opt/eufiles/lib/eufiles-mark-2.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eufiles' >> "${'$'}f"
            # A FOLDER OPENER (Jim: "replacing inbuilt file managers"): eufiles
            # declares it opens folders and takes one on its command line, so the
            # desktop can offer it as the default for folders (Settings › Default
            # applications, or: xdg-mime default eufiles.desktop inode/directory).
            grep -q '%U' "${'$'}f" || sed -i '/^Exec=/ s/${'$'}/ %U/' "${'$'}f"
            # ASKED FOR AGAIN WHILE IT RUNS (the dock, xdg-open of a folder): the entry runs a small launcher that hands
            # the folder to the running eufiles over the family socket without starting Java, and starts the program
            # itself for everything else (scripts/desktop-runtime/eu-open; docs/FILES_ROADMAP.md 10.5).
            install -m 755 '$euOpen' patch-work/opt/eufiles/bin/eufiles-open
            sed -i 's#^Exec=/opt/eufiles/bin/eufiles %U#Exec=/opt/eufiles/bin/eufiles-open %U#' "${'$'}f"
            grep -q '^Exec=/opt/eufiles/bin/eufiles-open %U${'$'}' "${'$'}f"
            sed -i '/^MimeType=/d' "${'$'}f"
            echo 'MimeType=inode/directory;' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Files' >> "${'$'}f"
            echo 'Comment=Browse, move and open the files and folders on this computer' >> "${'$'}f"
            echo 'Keywords=folder;file manager;documents;downloads;' >> "${'$'}f"
            # EUFILES CAN BE THE DESKTOP'S FILE CHOOSER (PortalChooser): what tells the desktop so, and how the bus starts it,
            # are the package's own files, so they go when eufiles is removed. Nothing asks for them until the switch is on.
            for one in xdg-desktop-portal/portals/eufiles.portal dbus-1/services/org.freedesktop.impl.portal.desktop.eufiles.service; do
                install -D -m 644 "${ownShare.path}/${'$'}one" "patch-work/usr/share/${'$'}one"
            done
            chmod 755 patch-work/usr patch-work/usr/share patch-work/usr/share/xdg-desktop-portal patch-work/usr/share/xdg-desktop-portal/portals patch-work/usr/share/dbus-1 patch-work/usr/share/dbus-1/services
            for s in postinst prerm; do
                sed -i 's|eufiles-eufiles\.desktop|eufiles.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eufiles into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eufiles.desktop.MainKt"
        // THE DOCK (Jim, 2026-11-23: "can't be pinned to dock"): Main.kt pins the
        // window's class to "eufiles" by reflection, and on a stock JDK 17 that
        // field is closed without this --add-opens. It was missing here (eumeter
        // has it), so the reflection failed silently, the window kept the class
        // "com-eumeter-eufiles-desktop-MainKt", and GNOME matched it to no
        // launcher: a nameless gear with no "Pin to Dash". (awt.application.name
        // alone only works on JetBrains Runtime.)
        jvmArgs += listOf(
            "-Dawt.application.name=eufiles",
            "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED",
        )
        // Memory budget 768m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("768m")
        // IDLE MEMORY (Jim, 2026-11-30: "in background just sitting it can be using quite a lot"): measured idle, the
        // Java heap was ~25 MB of a ~350 MB resident program; the most of the rest was the C library's malloc arenas
        // (Skia's drawing, AWT, the JIT) holding memory already freed, which glibc keeps until asked. The JVM now gives
        // it back every half minute (JDK 17.0.9+, a product flag; jcmd System.trim_native_heap showed −59 MB at once).
        // Fewer compiler and GC threads: each keeps an arena of its own, and a file manager's work is not that heavy.
        jvmArgs += listOf("-XX:TrimNativeHeapInterval=30000", "-XX:CICompilerCount=2", "-XX:ParallelGCThreads=2", "-XX:ConcGCThreads=1")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            // dbus-java (SystemFiles) signs in to the session bus with the user's uid (com.sun.security.auth.module.UnixSystem)
            // and needs sun.misc.Unsafe, as euweather's tray does
            modules("jdk.unsupported", "jdk.security.auth")
            packageName = "eufiles"
            packageVersion = "0.1.0"
            description = "eufiles — every device's folders in one place"
            linux { iconFile.set(project.file("src/main/resources/eufiles-icon.png")) }
        }
    }
}
