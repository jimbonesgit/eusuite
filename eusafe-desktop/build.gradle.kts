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
// the family's desktop parts (the mouse's back button: eu-look DeskBack)
sourceSets["main"].kotlin.srcDir("../eu-look/desktop")

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

// What eusafe's Java machine is started with so that no other program of the account takes a dump of its memory
// through Java's own door, and Java's crash handler asks for no core file (Harden.kt says what each is for and what
// neither does). The same list as Harden.FLAGS; HardenTest holds the two together.
// (and, 2026-12-25: no crash report, which holds words of memory; and the doors' way to ask the kernel which process connected, Who.kt)
val hardenFlags = listOf("-XX:+DisableAttachMechanism", "-XX:-CreateCoredumpOnCrash", "-XX:+SuppressFatalErrorMessage", "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED")

// THE PACKED LAUNCHER CARRIES THEM, or no package is made (2026-12-24): the launcher's own list of Java options
// (lib/app/eusafe.cfg in the app as it is put together) is read, as checkPackedJava reads the packed Java's modules.
val checkPackedFlags = tasks.register("checkPackedFlags") {
    group = "verification"
    description = "The launcher packed with eusafe starts Java with the flags that keep its memory from being dumped"
    dependsOn("createDistributable")
    val cfg = layout.buildDirectory.file("compose/binaries/main/app/eusafe/lib/app/eusafe.cfg")
    val flags = hardenFlags
    inputs.file(cfg); inputs.property("flags", flags)
    val seen = layout.buildDirectory.file("checkPackedFlags.txt"); outputs.file(seen)
    doLast {
        val has = cfg.get().asFile.readLines().filter { it.startsWith("java-options=") }.map { it.removePrefix("java-options=") }
        val missing = flags.filter { it !in has }
        check(missing.isEmpty()) { "The launcher packed with eusafe does not start Java with ${missing.joinToString(", ")}: " +
            "another program could then take a dump of an unlocked eusafe's memory. No package is made without it (eusafe-desktop/build.gradle.kts, hardenFlags)." }
        seen.get().asFile.writeText("carries: ${flags.joinToString(" ")}\n")
    }
}
tasks.matching { it.name == "packageDeb" }.configureEach { dependsOn(checkPackedFlags) }

dependencies {
    // the family's desktop plumbing: socket, windows, paths (eu-desk)
    implementation(project(":eu-desk"))
    // the tray icon while eusafe stays with its window closed (eu-desk StayTray speaks D-Bus through dbus-java)
    // the C library's setrlimit, called once at the start (Harden.kt): the one JNA the family carries (eu-desk's)
    implementation(libs.jna)
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)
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
        // No heap dump through Java's own door, and no core file asked for by Java's crash handler (Harden.kt,
        // docs/EUSAFE.md §14.35). The packed launcher is checked for both: checkPackedFlags, below.
        jvmArgs += hardenFlags
        // Memory budget 384m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("384m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eusafe"
            packageVersion = "0.1.0"
            description = "eusafe — passwords, one-time codes and keys, locked with 24 words"
            // dbus-java (the tray icon) signs in to the session bus with the person's uid
            // jdk.net: asking the kernel who is at the other end of a socket (SO_PEERCRED: the bridge, the SSH agent, the
            // terminal command's door). Without it in the packed Java the door let nobody in, so `eusafe --get` never
            // worked in an installed eusafe, and the other two checked the folder's permissions only (found 2026-12-24).
            modules("jdk.security.auth", "jdk.net")
            linux { iconFile.set(project.file("src/main/resources/eusafe-icon.png")) }
        }
    }
}

// (checkPackedJava, which reads the packed Java against what eusafe's code uses before every package: the root build file)

// ModelFlowTest renders the main screens to PNGs when -Peusafe.shots=<dir> is given.
tasks.test {
    (project.findProperty("eusafe.shots") as String?)?.let { systemProperty("eusafe.shots", it) }
    // The end-to-end tests with eubrowser (EULOCK_E2E=1) work on a copy of the installed engine, which is not under a
    // test's own home: named here, -Peubrowser.engine=<folder> (Engine.kt; docs/TESTS.md).
    (project.findProperty("eubrowser.engine") as String?)?.let { systemProperty("eubrowser.engine", it) }
    // the released eusafe an update starts from, for the one test that runs it: -Peusafe.released=/opt/eusafe/lib/app (ReleasedEusafe.kt)
    (project.findProperty("eusafe.released") as String?)?.let { systemProperty("eusafe.released", it) }
    // the doors ask the kernel which process connected, as the packed eusafe does (Who.kt; hardenFlags above)
    jvmArgs("--add-opens=java.base/sun.nio.ch=ALL-UNNAMED")
    // The home, settings, data and socket folder of these tests are their own, as every module's are (the root build
    // script, "A test never sees the real home"): TravelRoomsWiringTest runs the family's real desktop programs
    // together in them and refuses to start anywhere else.
}
