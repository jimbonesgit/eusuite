import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// euhome on the desktop (Jim, 2026-11-29: "euhome could provide a nice holistic view of euapps on
// desktop … when itd be so chaotic of eusuite stuff you dont want any one app to be named thats
// euhome's job, head of family vibe"). A window that is no app in particular: its own strip takes
// any family app's tab, and its home page shows the family on this desktop: the apps, their windows,
// their tabs, to open, gather or bring here. The phone's euhome (euhome/, app id com.eumeter.eulock) is
// another program and is not touched by this one.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // the family look, compiled here as source; and what it has only on a computer (the one bar, shared tabs)
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
}

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

dependencies {
    implementation(project(":eu-common"))
    implementation(project(":eu-desk"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

// The desktop entry named for the window's class ("euhome") with StartupWMClass pinned, as eufiles' deb does.
tasks.matching { it.name == "packageDeb" }.configureEach {
    val debDirProvider = layout.buildDirectory.dir("compose/binaries/main/deb")
    doLast {
        val debDir = debDirProvider.get().asFile
        val deb = debDir.listFiles()?.firstOrNull { it.name.endsWith(".deb") } ?: error("packageDeb produced no .deb in $debDir")
        val script = """
            set -e
            rm -rf patch-work
            dpkg-deb -R '${deb.name}' patch-work
            lib=patch-work/opt/euhome/lib
            if [ -f "${'$'}lib/euhome-euhome.desktop" ]; then mv "${'$'}lib/euhome-euhome.desktop" "${'$'}lib/euhome.desktop"; fi
            f="${'$'}lib/euhome.desktop"
            sed -i '/^StartupWMClass=/d' "${'$'}f"; echo 'StartupWMClass=euhome' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;/' "${'$'}f"
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=The eu family' >> "${'$'}f"
            echo 'Comment=Every eu app on this computer, their windows and tabs, gathered in one place' >> "${'$'}f"
            echo 'Keywords=eu;family;tabs;windows;home;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|euhome-euhome\.desktop|euhome.desktop|g' "patch-work/DEBIAN/${'$'}s"
                if ! grep -q -- '--novendor' "patch-work/DEBIAN/${'$'}s"; then
                    sed -i 's|xdg-desktop-menu install |xdg-desktop-menu install --novendor |' "patch-work/DEBIAN/${'$'}s"
                    sed -i 's|xdg-desktop-menu uninstall |xdg-desktop-menu uninstall --novendor |' "patch-work/DEBIAN/${'$'}s"
                fi
            done
            dpkg-deb -b patch-work '${deb.name}'
            rm -rf patch-work
        """.trimIndent()
        val proc = ProcessBuilder("fakeroot", "bash", "-c", script).directory(debDir).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "desktop-entry patch failed:\n$output" }
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.euhome.desktop.MainKt"
        jvmArgs += listOf("-Dawt.application.name=euhome", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "euhome"
            packageVersion = "0.1.0"
            description = "euhome — the eu family on this computer"
            // euhome's own mark, the file as it is (euhome/art/euhome-icon.png)
            linux { iconFile.set(project.file("src/main/resources/euhome-icon.png")) }
        }
    }
}
