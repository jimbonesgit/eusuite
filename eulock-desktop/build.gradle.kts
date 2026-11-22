import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eulock desktop (docs/EULOCK.md) — the keys app on the computer. The screens
// are shared with the phone (../eulock-ui, compiled into both); the core is
// :eulock-core. No network. Not wired into any other app yet, and not in
// install-desktop.sh: it is installed by hand while it is being proven.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin { jvmToolchain(17) }

sourceSets["main"].kotlin.srcDir("../eulock-ui/kotlin")
// the family's colours (eu-look), which eulock's theme reads
sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

dependencies {
    // the family's desktop plumbing: socket, windows, paths (eu-desk)
    implementation(project(":eu-desk"))
    implementation(project(":eulock-core"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

// Same GNOME dock fix as the family's other debs: desktop entry named for
// WM_CLASS ("eulock"), StartupWMClass pinned, a version-stamped icon path.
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
            lib=patch-work/opt/eulock/lib
            if [ -f "${'$'}lib/eulock-eulock.desktop" ]; then
                mv "${'$'}lib/eulock-eulock.desktop" "${'$'}lib/eulock.desktop"
            fi
            f="${'$'}lib/eulock.desktop"
            if [ -f "${'$'}lib/eulock.png" ]; then
                cp "${'$'}lib/eulock.png" "${'$'}lib/eulock-mark-0.1.png"
                sed -i 's|^Icon=.*|Icon=/opt/eulock/lib/eulock-mark-0.1.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eulock' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;Security;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Passwords and keys' >> "${'$'}f"
            echo "Comment=The family's security home: logins, one-time codes, notes" >> "${'$'}f"
            echo 'Keywords=password;login;2fa;authenticator;one-time code;vault;keys;security;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eulock-eulock\.desktop|eulock.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eulock into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.keys.desktop.MainKt"
        jvmArgs += listOf("-Dawt.application.name=eulock")
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eulock"
            packageVersion = "0.1.0"
            description = "eulock — passwords, one-time codes and keys, locked with 24 words"
            linux { iconFile.set(project.file("src/main/resources/eulock-icon.png")) }
        }
    }
}

// ModelFlowTest renders the main screens to PNGs when -Peulock.shots=<dir> is given.
tasks.test {
    (project.findProperty("eulock.shots") as String?)?.let { systemProperty("eulock.shots", it) }
}
