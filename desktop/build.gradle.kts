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

    testImplementation(libs.junit)
}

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
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eumeter' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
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
        jvmArgs += listOf(
            "-Dawt.application.name=eumeter",
            "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED",
        )
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eumeter"
            packageVersion = "1.5.30"
            description = "eumeter — know thyself"
            linux {
                iconFile.set(project.file("src/main/resources/eumeter-icon.png"))
            }
        }
    }
}

