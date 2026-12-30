import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eureferences desktop (docs/EUREFERENCES.md): a window of its own on the rules
// in eureferences-core. The library in one plain file, "bring in from Zotero",
// and the live citations of Word documents.
//
// THE INTERNET ONLY WHEN ASKED: it asks the person's own Zotero on this computer
// (localhost) when they press "From Zotero", and a public record of works (Crossref)
// only when they press "Check online" and then "Ask", after the page has shown to
// whom and every address that is sent. Nothing else, ever, and nothing by itself.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

val eubooksPdf = tasks.register<Sync>("eubooksPdf") {
    from("../eubooks-desktop/src/main/kotlin/com/eumeter/eubooks/desktop/PdfDesk.kt")
    // what both implement to draw a page: one small file, borrowed with them
    from("../eubooks/src/main/kotlin/com/eumeter/eubooks/shared/PagePainter.kt")
    into(layout.buildDirectory.dir("eubooks-pdf"))
}

val madeUpZotero = tasks.register<Sync>("madeUpZotero") {
    from("../eureferences-core/src/test/kotlin/com/eumeter/eureferences/MadeUpZotero.kt")
    into(layout.buildDirectory.dir("made-up-zotero"))
}

kotlin {
    jvmToolchain(17)
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    // every screen and the store, the phone's too (eureferences/)
    sourceSets["main"].kotlin.srcDir("../eureferences/src/main/kotlin/com/eumeter/eureferences/shared")
    // the family's PDF reading, eubooks' (what a PDF holds: :eubooks-core PdfSource; PDFBox behind it: eubooks-desktop
    // PdfDesk.kt), compiled here as it stands and never written a second time
    sourceSets["main"].kotlin.srcDir(eubooksPdf)
    // the made-up Zotero folder the core's tests build, for this window's tests too (one builder, never a second)
    sourceSets["test"].kotlin.srcDir(madeUpZotero)
    // the family's stage for a box with a field, on a phone on its side with its keyboard up (FAMILY_UI §7)
    sourceSets["test"].kotlin.srcDir("../eu-look/test/kotlin")
}

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

dependencies {
    implementation(project(":eureferences-core"))
    // a PDF's pages, letters and outline, as eubooks reads them (PdfSource), and the library behind it
    implementation(project(":eubooks-core"))
    implementation(libs.pdfbox)
    implementation(project(":ui-core"))
    implementation(project(":eu-common"))
    implementation(project(":eu-desk"))
    // the real passes of eusync, between two made-up devices (StartAgainTest)
    testImplementation(project(":eusync-core"))
    implementation(libs.org.json)
    // Zotero's own folder is read here (ZoteroData): a private copy of its database, opened with the driver eumessages uses already
    implementation("org.xerial:sqlite-jdbc:3.41.2.2")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

// Same GNOME dock fix as eutime's deb: desktop entry named for WM_CLASS
// ("eureferences"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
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
            lib=patch-work/opt/eureferences/lib
            if [ -f "${'$'}lib/eureferences-eureferences.desktop" ]; then
                mv "${'$'}lib/eureferences-eureferences.desktop" "${'$'}lib/eureferences.desktop"
            fi
            f="${'$'}lib/eureferences.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/eureferences.png" ]; then
                cp "${'$'}lib/eureferences.png" "${'$'}lib/eureferences-mark-1.png"
                sed -i 's|^Icon=.*|Icon=/opt/eureferences/lib/eureferences-mark-1.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eureferences' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Office;Education;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that ; set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=References' >> "${'$'}f"
            echo 'Comment=Your references in one place, cited and listed in any style' >> "${'$'}f"
            echo 'Keywords=references;citations;bibliography;zotero;bibtex;papers;library;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eureferences-eureferences\.desktop|eureferences.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eureferences into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eureferences.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17
        // without it, and then the dock cannot pin the app (see eufiles-desktop).
        jvmArgs += listOf("-Dawt.application.name=eureferences", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            // asking Zotero on this computer, and a public record when the person asks, goes through java.net.http, which the small packaged Java leaves out unless named
            modules("java.net.http", "java.sql", "jdk.unsupported")
            packageName = "eureferences"
            packageVersion = "0.1.0"
            description = "eureferences — your references in one place, cited and listed in any style"
            linux { iconFile.set(project.file("src/main/resources/eureferences-icon.png")) }
        }
    }
}
