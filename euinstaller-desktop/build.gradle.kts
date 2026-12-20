import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// euinstaller desktop (docs/EUINSTALLER.md, "The computer's window"): the phone's store on the same code: the signed list
// and the pages (euinstaller core/) and every screen (euinstaller shared/) are compiled HERE AS SOURCE. What is desktop
// code is the window, what this computer has (dpkg, the update helper's folder), and asking the helper, as root through
// the system's own password question (pkexec), to put apps on.
//
// ITS PACKAGE IS ALSO THE HELPER'S: packageDeb ends with scripts/desktop-updates/make-deb.sh, which lays the update helper,
// its units and the list's key into the same .deb, so one download sets a computer up and keeps it up to date.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // shared with the phone module as source (see the note at the top)
    sourceSets["main"].kotlin.srcDir("../euinstaller/src/main/kotlin/com/eumeter/euinstaller/core")
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    sourceSets["main"].kotlin.srcDir("../euinstaller/src/main/kotlin/com/eumeter/euinstaller/shared")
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
    testImplementation(libs.junit)
}

// Same GNOME dock fix as eucalendar's deb: desktop entry named for WM_CLASS
// ("euinstaller"), StartupWMClass pinned, a version-stamped icon path (fresh cache key).
tasks.matching { it.name == "packageDeb" }.configureEach {
    val debDirProvider = layout.buildDirectory.dir("compose/binaries/main/deb")
    // read here, not inside doLast: a task that holds the project fails the whole family's build at its very end
    // ("cannot serialize … Project"), every app built and the build still red (2026-12-20)
    val makeDeb = rootProject.layout.projectDirectory.file("scripts/desktop-updates/make-deb.sh").asFile.absolutePath
    doLast {
        val debDir = debDirProvider.get().asFile
        val deb = debDir.listFiles()?.firstOrNull { it.name.endsWith(".deb") }
            ?: error("packageDeb produced no .deb in $debDir")
        val script = """
            set -e
            rm -rf patch-work
            dpkg-deb -R '${deb.name}' patch-work
            lib=patch-work/opt/euinstaller/lib
            if [ -f "${'$'}lib/euinstaller-euinstaller.desktop" ]; then
                mv "${'$'}lib/euinstaller-euinstaller.desktop" "${'$'}lib/euinstaller.desktop"
            fi
            f="${'$'}lib/euinstaller.desktop"
            # Cache-proof icon: GNOME caches absolute-path icons stubbornly —
            # a version-stamped filename guarantees a fresh cache key.
            if [ -f "${'$'}lib/euinstaller.png" ]; then
                cp "${'$'}lib/euinstaller.png" "${'$'}lib/euinstaller-mark-1.png"
                sed -i 's|^Icon=.*|Icon=/opt/euinstaller/lib/euinstaller-mark-1.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=euinstaller' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=System;PackageManager;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that ; set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=App store' >> "${'$'}f"
            echo 'Comment=The eu family: every app with its page, put on and kept up to date' >> "${'$'}f"
            echo 'Keywords=install;update;apps;store;software;eusuite;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|euinstaller-euinstaller\.desktop|euinstaller.desktop|g' "patch-work/DEBIAN/${'$'}s"
                if ! grep -q -- '--novendor' "patch-work/DEBIAN/${'$'}s"; then
                    sed -i 's|xdg-desktop-menu install |xdg-desktop-menu install --novendor |' "patch-work/DEBIAN/${'$'}s"
                    sed -i 's|xdg-desktop-menu uninstall |xdg-desktop-menu uninstall --novendor |' "patch-work/DEBIAN/${'$'}s"
                fi
            done
            # the update helper and its units, in the same package
            "$makeDeb" --into patch-work
            dpkg-deb --root-owner-group -Zxz -b patch-work '${deb.name}'
            rm -rf patch-work
        """.trimIndent()
        val proc = ProcessBuilder("fakeroot", "bash", "-c", script)
            .directory(debDir).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "desktop-entry patch failed:\n$output" }
        println("patched StartupWMClass=euinstaller into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.euinstaller.desktop.MainKt"
        // --add-opens: Main.kt sets the window class by reflection; closed on JDK 17
        // without it, and then the dock cannot pin the app (see eufiles-desktop).
        jvmArgs += listOf("-Dawt.application.name=euinstaller", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 384m, as eucalendar's (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            modules("jdk.crypto.ec", "jdk.unsupported")   // https and the list's signature
            packageName = "euinstaller"
            packageVersion = "0.1.0"
            description = "euinstaller — gets the eu family's apps and keeps them up to date"
            linux { iconFile.set(project.file("src/main/resources/euinstaller-icon.png")) }
        }
    }
}
