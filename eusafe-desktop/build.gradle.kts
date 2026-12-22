import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eusafe desktop (docs/EUSAFE.md) — the keys app on the computer. The screens
// are shared with the phone (../eusafe-ui, compiled into both); the core is
// :eusafe-core. No network. Not wired into any other app yet, and not in
// install-desktop.sh: it is installed by hand while it is being proven.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin { jvmToolchain(17) }

sourceSets["main"].kotlin.srcDir("../eusafe-ui/kotlin")
// the family's colours (eu-look), which eusafe's theme reads
sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

dependencies {
    // the family's desktop plumbing: socket, windows, paths (eu-desk)
    implementation(project(":eu-desk"))
    implementation(project(":eusafe-core"))
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    // Drawing the QR code a guest's phone scans to join a Wi-Fi network (the library the phone already carries for
    // reading codes, and eusync for its invite). An encoder: no camera, no network.
    implementation("com.google.zxing:core:3.5.3")
    testImplementation(project(":eusync-core"))   // the whole way of a vault between two devices (VaultOnItsWayTest)
    // eusync on the computer itself, asked over the family socket as the installed eusafe asks it (TravelRoomsWiringTest)
    testImplementation(project(":eusync-desktop"))
    testImplementation(libs.junit)
}

// Same GNOME dock fix as the family's other debs: desktop entry named for
// WM_CLASS ("eusafe"), StartupWMClass pinned, a version-stamped icon path.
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
            lib=patch-work/opt/eusafe/lib
            if [ -f "${'$'}lib/eusafe-eusafe.desktop" ]; then
                mv "${'$'}lib/eusafe-eusafe.desktop" "${'$'}lib/eusafe.desktop"
            fi
            f="${'$'}lib/eusafe.desktop"
            if [ -f "${'$'}lib/eusafe.png" ]; then
                cp "${'$'}lib/eusafe.png" "${'$'}lib/eusafe-mark-2.png"
                sed -i 's|^Icon=.*|Icon=/opt/eusafe/lib/eusafe-mark-2.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eusafe' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Utility;Security;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Passwords and keys' >> "${'$'}f"
            echo "Comment=The family's security home: logins, one-time codes, notes" >> "${'$'}f"
            echo 'Keywords=password;login;2fa;authenticator;one-time code;vault;keys;security;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eusafe-eusafe\.desktop|eusafe.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eusafe into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.keys.desktop.MainKt"
        // --add-opens: Main.kt sets the window class ("eusafe", the dock's match) by reflection, and the window opens
        // where it was left without a wrong first frame (eu-desk WindowMemory.seedInsets); both closed on JDK 17 without it.
        jvmArgs += listOf("-Dawt.application.name=eusafe", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eusafe"
            packageVersion = "0.1.0"
            description = "eusafe — passwords, one-time codes and keys, locked with 24 words"
            linux { iconFile.set(project.file("src/main/resources/eusafe-icon.png")) }
        }
    }
}

// ModelFlowTest renders the main screens to PNGs when -Peusafe.shots=<dir> is given.
tasks.test {
    (project.findProperty("eusafe.shots") as String?)?.let { systemProperty("eusafe.shots", it) }
    // A HOME OF THE TESTS' OWN. A test that runs the family's real desktop programs together (eusafe asking eusync over
    // the family socket, TravelRoomsWiringTest) reads and writes where those programs keep their settings. That is
    // never the person's: settings, data, the socket folder and the home folder itself are folders made new for each
    // run, and such a test refuses to start anywhere else. The socket folder is short on purpose (a socket's path
    // holds 108 bytes).
    val home = layout.buildDirectory.dir("test-home").get().asFile
    val run = File(System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() } ?: System.getProperty("java.io.tmpdir"), "eusafe-test-run")
    doFirst {
        home.deleteRecursively(); run.deleteRecursively()
        listOf("config", "data", "cache").forEach { File(home, it).mkdirs() }
        run.mkdirs()
        run.setReadable(false, false); run.setWritable(false, false); run.setExecutable(false, false)
        run.setReadable(true, true); run.setWritable(true, true); run.setExecutable(true, true)
    }
    doLast { run.deleteRecursively() }
    systemProperty("user.home", home.path)
    systemProperty("eu.test.home", home.path)
    systemProperty("eu.test.run", run.path)
    environment("XDG_CONFIG_HOME", File(home, "config").path)
    environment("XDG_DATA_HOME", File(home, "data").path)
    environment("XDG_CACHE_HOME", File(home, "cache").path)
    environment("XDG_RUNTIME_DIR", run.path)
}
