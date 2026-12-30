import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eubooks desktop — the library and the reader on THE SAME CODE AS THE PHONE:
// eubooks' shared/ (every screen, the page layout, the turn, the store) is
// compiled HERE AS SOURCE, as euweather's and eutime's are; the book formats,
// the Kindle import and the highlight rows are :eubooks-core. Only the window,
// the file chooser and the clipboard are desktop code (DeskHost). No network.
//
// Its icon is mark B3n2 (Jim, 2026-12-27; was B3a), drawn by scripts/family_icons.py
// (`lay eubooks`) from the phone's own vector, never a bitmap scaled up.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    sourceSets["main"].kotlin.srcDir("../eubooks/src/main/kotlin/com/eumeter/eubooks/shared")
    // the family's look, compiled as source (as every family app takes it)
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
}

dependencies {
    implementation(project(":eubooks-core"))
    implementation(project(":eu-common"))
    implementation(project(":eu-desk"))
    // the real passes of eusync, between two made-up devices (StartAgainTest)
    testImplementation(project(":eusync-core"))
    implementation(libs.org.json)
    // a PDF's letters, pictures and pages (what they mean is worked out in :eubooks-core, PdfBook)
    implementation(libs.pdfbox)
    // scanned pages stored as JBIG2 (many library scans): PDFBox's own reader for them, found by Java's picture readers
    // at run time (Apache License 2.0, as PDFBox). JPEG 2000 has no reader we can ship; such a page says so (PdfDesk.undrawn)
    runtimeOnly(libs.pdfbox.jbig2)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

// Same GNOME dock fix as eutime's deb: desktop entry named for WM_CLASS
// ("eubooks"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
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
            lib=patch-work/opt/eubooks/lib
            if [ -f "${'$'}lib/eubooks-eubooks.desktop" ]; then
                mv "${'$'}lib/eubooks-eubooks.desktop" "${'$'}lib/eubooks.desktop"
            fi
            f="${'$'}lib/eubooks.desktop"
            if [ -f "${'$'}lib/eubooks.png" ]; then
                cp "${'$'}lib/eubooks.png" "${'$'}lib/eubooks-mark-1.png"
                sed -i 's|^Icon=.*|Icon=/opt/eubooks/lib/eubooks-mark-1.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eubooks' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Office;Viewer;Literature;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that; set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=E-book reader' >> "${'$'}f"
            echo 'Comment=Read your own books: EPUB, PDF, Kindle files and more; bring your Kindle highlights' >> "${'$'}f"
            echo 'Keywords=ebook;epub;pdf;mobi;azw3;fb2;cbz;comic;book;reader;kindle;highlights;library;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eubooks-eubooks\.desktop|eubooks.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eubooks into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eubooks.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17 without it
        jvmArgs += listOf("-Dawt.application.name=eubooks", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 512m (docs/DESKTOP_INSTALL.md, "Memory budgets"): a book's pages and pictures are held while it is open
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("512m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eubooks"
            packageVersion = "0.1.0"
            description = "eubooks — read your own books, and bring your Kindle highlights"
            linux { iconFile.set(project.file("src/main/resources/eubooks-icon.png")) }
        }
    }
}
