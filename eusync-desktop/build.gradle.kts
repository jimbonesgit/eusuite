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
            packageVersion = "1.16.0"
            description = "eusync — keeps eumeter in sync"
            linux {
                iconFile.set(project.file("src/main/resources/eusync-icon.png"))
            }
        }
    }
}
