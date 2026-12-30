import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// eumessages on the computer. The phone app reads other apps' notifications;
// this one listens to the desktop's own notification bus the same way (what
// Signal, a WhatsApp Web tab, a mail program post there) and keeps them in
// one inbox. No network, no protocol of anybody's: only what the session
// already shows the person. Same store layout as the phone (messages.db).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin {
    jvmToolchain(17)
    // THE FAMILY'S LOOK (eu-look/kotlin, compiled here as source): the tide
    // (grounds follow the day and the seasons) and the settings row for it.
    sourceSets["main"].kotlin.srcDir("../eu-look/kotlin")
    // the family's desktop look: tabs shared between the apps (docs/SHARED_TABS.md §14)
    sourceSets["main"].kotlin.srcDir("../eu-look/desktop")
    // MAIL AS EUMESSAGES SHOWS IT (docs/EUMAIL.md §9): the phone's plain rules and shared screens, one copy
    // (MailView: the choices, eumail's shapes, the mix; MailParts: a thread's row, Settings › Mail's pieces)
    sourceSets["main"].kotlin.srcDir("../eumessages/src/main/kotlin/com/eumeter/eumessages/shared")
    // the stage of a box with a field in it, on a phone on its side with its keyboard up (eu-look LowBox; FAMILY_UI §7)
    sourceSets["test"].kotlin.srcDir("../eu-look/test/kotlin")
}

// THE GRID IS EUMETER'S OWN (docs/EUMESSAGES_CLIENTS.md §7b): the same files the phone's build.gradle.kts compiles,
// from where they live, for the shared PeopleGrid
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("Test")) source(
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/GridEdit.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/PanelGridLayout.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/EditTileGrid.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/BumpPreview.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/PageIndicatorDots.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/grid/TilePages.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/gesture/GestureSpec.kt",
        "../ui-core/src/main/kotlin/com/eumeter/ui/model/PanelModels.kt",
        // the family's one zoom arithmetic (euview's pictures, video and PDF pages): the picture viewer here zooms by it
        "../ui-core/src/main/kotlin/com/eumeter/ui/files/ZoomMath.kt",
    )
}

val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

dependencies {
    implementation(libs.org.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.xerial:sqlite-jdbc:3.41.2.2")
    // raising the window of the program a message came from (plain Xlib, as eumeter does)
    implementation(libs.jna)
    // the family's desktop plumbing: socket, windows, paths (eu-desk)
    implementation(project(":eu-desk"))
    // the tray icon while it listens with its window closed (eu-desk StayTray speaks D-Bus through dbus-java)
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.unixsocket)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
}

// Same GNOME dock fix as the family's other debs: desktop entry named for
// WM_CLASS ("eumessages"), StartupWMClass pinned, a version-stamped icon path.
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
            lib=patch-work/opt/eumessages/lib
            if [ -f "${'$'}lib/eumessages-eumessages.desktop" ]; then
                mv "${'$'}lib/eumessages-eumessages.desktop" "${'$'}lib/eumessages.desktop"
            fi
            f="${'$'}lib/eumessages.desktop"
            if [ -f "${'$'}lib/eumessages.png" ]; then
                cp "${'$'}lib/eumessages.png" "${'$'}lib/eumessages-mark-2.png"
                sed -i 's|^Icon=.*|Icon=/opt/eumessages/lib/eumessages-mark-2.png|' "${'$'}f"
            fi
            sed -i '/^StartupWMClass=/d' "${'$'}f"
            echo 'StartupWMClass=eumessages' >> "${'$'}f"
            sed -i 's/^Categories=.*/Categories=Network;InstantMessaging;/' "${'$'}f"
            # What it is and does, so the desktop's app search finds it by that (U77); set afresh on every run.
            sed -i -e '/^GenericName=/d' -e '/^Comment=/d' -e '/^Keywords=/d' "${'$'}f"
            echo 'GenericName=Messages' >> "${'$'}f"
            echo 'Comment=Chats and texts from every app in one inbox' >> "${'$'}f"
            echo 'Keywords=chat;sms;text;signal;whatsapp;inbox;' >> "${'$'}f"
            for s in postinst prerm; do
                sed -i 's|eumessages-eumessages\.desktop|eumessages.desktop|g' "patch-work/DEBIAN/${'$'}s"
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
        println("patched StartupWMClass=eumessages into ${deb.name}")
    }
}

compose.desktop {
    application {
        mainClass = "com.eumeter.eumessages.desktop.MainKt"
        // --add-opens: the window opens where it was left without a wrong first frame (eu-desk WindowMemory.seedInsets)
        jvmArgs += listOf("-Dawt.application.name=eumessages", "--add-opens", "java.desktop/sun.awt.X11=ALL-UNNAMED")
        // Memory budget 512m (docs/DESKTOP_INSTALL.md, "Memory budgets").
        @Suppress("UNCHECKED_CAST")
        jvmArgs += (rootProject.extra["euDesktopJvmArgs"] as (String) -> List<String>)("512m")
        javaHome = packagingJdk.get().metadata.installationPath.asFile.absolutePath
        nativeDistributions {
            targetFormats(TargetFormat.Deb)
            packageName = "eumessages"
            packageVersion = "0.1.0"
            description = "eumessages — messages from every program in one inbox"
            modules("java.sql", "jdk.unsupported", "jdk.security.auth")
            linux { iconFile.set(project.file("src/main/resources/eumessages-icon.png")) }
        }
    }
}

// ScreensTest renders the main screens to PNGs when -Peumessages.shots=<dir> is given.
tasks.test {
    (project.findProperty("eumessages.shots") as String?)?.let { systemProperty("eumessages.shots", it) }
    (project.findProperty("eumessages.live") as String?)?.let { systemProperty("eumessages.live", it) }
    testLogging { showStandardStreams = true }
}
