import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// euview desktop — the phone file viewer's Linux twin (Jim, 2026-11-22:
// "desktop euview — yes, should have"). The viewers and the editor ARE the
// phone's (ui-core/files, shared source): this module is only what a desktop
// supplies to them — files by path, the system's own dialogs, Trash and
// "Open with…", windows, keys, and a picture view for a mouse. No network,
// like the phone app. What it shows is what the shared viewers draw without a
// phone-only engine, plus PDF pages drawn by the system's poppler tools
// (Poppler.kt: pdftoppm, pdfinfo, pdftotext — nothing bundled, the package
// poppler-utils recommended by the .deb). Annotations are written into a PDF
// by Apache PDFBox (PdfMarks.kt), which only writes: poppler draws. Sound and video are
// played by the system's VLC engine (Vlc.kt: libvlc5 and vlc-plugin-base, recommended the same way).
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
    implementation(libs.pdfbox)
    implementation(libs.jna)                 // Vlc.kt speaks to the system's libvlc
    testImplementation(libs.junit)
}

// Tests that drive the real screens (ScreensHarnessTest) open files, which euview remembers: that must land in
// the build folder, never in ~/.local/share/euview of whoever runs them. Session honours this for tests only.
tasks.withType<Test>().configureEach {
    systemProperty("euview.testDir", layout.buildDirectory.dir("test-home").get().asFile.absolutePath)
    systemProperty("java.awt.headless", "true")
}

// Same GNOME dock fix as eufiles' deb: desktop entry named for WM_CLASS
// ("euview"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
tasks.matching { it.name == "packageDeb" }.configureEach {
    val debDirProvider = layout.buildDirectory.dir("compose/binaries/main/deb")
    val euOpen = rootProject.file("scripts/desktop-runtime/eu-open").absolutePath
    inputs.file(euOpen)
    doLast {
        val debDir = debDirProvider.get().asFile
        val deb = debDir.listFiles()?.firstOrNull { it.name.endsWith(".deb") }
            ?: error("packageDeb produced no .deb in $debDir")
        // EXACTLY the kinds that open here (F6: the desktop can hand them over; and never a kind that would only
        // meet "can't be shown"): text and data, tables, pictures Skia or Java decode, the documents, sheets,
        // decks, books, archives, mails and cards the shared readers read, PDF, and the usual sound and video.
        val mimes = listOf(
            "text/plain", "text/markdown", "text/x-markdown", "text/csv", "text/tab-separated-values", "text/x-log",
            "application/json", "application/xml", "text/xml", "application/yaml", "application/x-yaml", "application/toml",
            "text/html", "application/xhtml+xml", "application/pdf",
            "image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp", "image/x-icon", "image/vnd.microsoft.icon", "image/tiff", "image/svg+xml",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword",
            "application/vnd.oasis.opendocument.text", "application/rtf", "text/rtf", "application/epub+zip",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.oasis.opendocument.spreadsheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.oasis.opendocument.presentation",
            "application/zip", "application/x-tar", "application/x-compressed-tar", "application/gzip",
            "message/rfc822", "text/calendar", "text/vcard", "text/x-vcard",
            "audio/mpeg", "audio/mp4", "audio/x-m4a", "audio/aac", "audio/ogg", "audio/x-vorbis+ogg", "audio/x-opus+ogg", "audio/flac", "audio/x-wav", "audio/vnd.wave", "audio/webm", "audio/AMR",
            "video/mp4", "video/x-matroska", "video/webm", "video/quicktime", "video/x-msvideo", "video/vnd.avi", "video/x-ms-wmv", "video/mpeg", "video/3gpp", "video/ogg",
        ).joinToString(";") + ";"
        val script = """
            set -e
            rm -rf patch-work
            dpkg-deb -R '${deb.name}' patch-work
            lib=patch-work/opt/euview/lib
            if [ -f "${'$'}lib/euview-euview.desktop" ]; then
                mv "${'$'}lib/euview-euview.desktop" "${'$'}lib/euview.desktop"
            fi
            f="${'$'}lib/euview.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/euview.png" ]; then
                cp "${'$'}lib/euview.png" "${'$'}lib/euview-mark-2.png"
                sed -i 's|^Icon=.*|Icon=/opt/euview/lib/euview-mark-2.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=euview' >> "${'$'}f"
            # A FILE OPENER: it takes files on its command line (%F: several at once, each in its own
            # window), so the desktop offers it under "Open with" and can make it the default for a kind
            # (Settings › Default applications, or: xdg-mime default euview.desktop text/markdown).
            grep -q '%F' "${'$'}f" || sed -i '/^Exec=/ s/${'$'}/ %F/' "${'$'}f"
            # ASKED FOR AGAIN WHILE IT RUNS ("Open with euview", a double click on a file, the dock): the entry runs
            # the family's small launcher, which hands the files to the running euview over the family socket without
            # starting Java, and starts the program itself for everything else: none running, --edit, any other
            # option (scripts/desktop-runtime/eu-open, as eufiles has it; docs/FILES_ROADMAP.md 10.5).
            install -m 755 '$euOpen' patch-work/opt/euview/bin/euview-open
            sed -i 's#^Exec=/opt/euview/bin/euview %F#Exec=/opt/euview/bin/euview-open %F#' "${'$'}f"
            grep -q '^Exec=/opt/euview/bin/euview-open %F${'$'}' "${'$'}f"
            sed -i 's/^Name=.*/Name=euview/' "${'$'}f"
            sed -i '/^MimeType=/d' "${'$'}f"
            echo 'MimeType=$mimes' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;Viewer;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=File viewer' >> "${'$'}f"
            echo 'Comment=Open text, pictures, PDFs, documents, tables and archives, play sound and video, write on PDFs and edit text' >> "${'$'}f"
            echo 'Keywords=pdf;annotate;image;photo;text;markdown;viewer;editor;document;music;audio;video;player;' >> "${'$'}f"
            # PDF pages are drawn by the system's poppler tools (pdftoppm, pdfinfo, pdftotext). RECOMMENDED, not required:
            # apt brings poppler-utils along, while a bare 'dpkg -i' still installs euview whole — which then says, on a
            # PDF, exactly what to install. The same for VLC's engine (libvlc5, vlc-plugin-base), which plays sound and video. Idempotent; a control file it can't be written into fails the build, loudly.
            c=patch-work/DEBIAN/control
            if grep -q '^Recommends:' "${'$'}c"; then
                grep -q '^Recommends:.*poppler-utils' "${'$'}c" || sed -i 's/^Recommends:\(.*\)${'$'}/Recommends:\1, poppler-utils, libvlc5, vlc-plugin-base/' "${'$'}c"
            else
                sed -i '0,/^Description:/ s/^Description:/Recommends: poppler-utils, libvlc5, vlc-plugin-base\nDescription:/' "${'$'}c"
            fi
            grep -q '^Recommends:.*poppler-utils' "${'$'}c" || { echo "DEBIAN/control took no Recommends: poppler-utils"; exit 1; }
            for s in postinst prerm; do
                sed -i 's|euview-euview\.desktop|euview.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=euview into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.euview.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17
        // without it, and then the dock cannot pin the app (see eufiles-desktop).
        jvmArgs += listOf("-Dawt.application.name=euview", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 768m (docs/DESKTOP_INSTALL.md, "Memory budgets"): a 64 MB document read whole, with room.
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("768m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "euview"
            packageVersion = "0.1.0"
            description = "euview — open text, pictures, PDFs, documents, tables and archives, and edit text"
            linux { iconFile.set(project.file("src/main/resources/euview-icon.png")) }
        }
    }
}
