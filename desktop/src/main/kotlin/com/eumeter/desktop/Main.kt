package com.eumeter.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.Root

/** freedesktop autostart entry for eumeter itself (GNOME/KDE honor it). */
object EumeterAutostart {
    private val dir = java.io.File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "autostart",
    )
    private val entry = java.io.File(dir, "eumeter.desktop")
    fun isEnabled(): Boolean = entry.exists()
    fun set(enabled: Boolean) {
        if (!enabled) { entry.delete(); return }
        dir.mkdirs()
        entry.writeText(
            "[Desktop Entry]\n" +
                "Type=Application\n" +
                "Name=eumeter\n" +
                "Comment=know thyself\n" +
                "Exec=/opt/eumeter/bin/eumeter\n" +
                "X-GNOME-Autostart-enabled=true\n",
        )
    }
    fun installed(): Boolean = java.io.File("/opt/eumeter/bin/eumeter").exists()
}

fun main() {
    // Companion launch: bring the eusync tray up with eumeter (setting, not
    // forced). Plain process work — touches no AWT, so it is safe pre-UI.
    if (com.eumeter.desktop.store.Prefs.launchEusync()) {
        runCatching {
            val bin = java.io.File("/opt/eusync/bin/eusync")
            val running = ProcessBuilder("pgrep", "-f", "/opt/eusync")
                .start().waitFor() == 0
            if (bin.exists() && !running) {
                ProcessBuilder(bin.absolutePath, "--hidden").start()
            }
        }
    }

    // Display scaling: Java's detection of Linux fractional scaling can land
    // on the wrong factor (everything looks comically large or small). Honor
    // an explicit override — e.g. EUMETER_UI_SCALE=1.25 — set BEFORE any
    // AWT/Swing class loads. NOTE: deliberately NO look-and-feel override —
    // switching Swing to the GTK theme changed the scale detection for the
    // WHOLE app (everything went tiny); folder picking uses the system's own
    // dialog (zenity/kdialog) instead, so Swing theming stays untouched.
    System.getenv("EUMETER_UI_SCALE")?.takeIf { it.isNotBlank() }?.let {
        System.setProperty("sun.java2d.uiScale", it)
    }

    application {
        // X11 WM_CLASS: the stock JDK derives it from the main class
        // ("com-eumeter-desktop-MainKt"), which no desktop entry matches —
        // GNOME then shows a generic gear in the dock. There is no supported
        // API; the classic reflection fix (same one the big Swing apps use)
        // sets the toolkit's class name before the first window maps. Needs
        // the --add-opens java.desktop/sun.awt.X11 jvmArg from the build
        // file. MUST run INSIDE application{} — touching the AWT toolkit
        // back in main() initialized it before Compose configured display
        // scaling, freezing the app at 1x on scaled displays (the tiny-text
        // incident, round two).
        remember {
            runCatching {
                val toolkit = java.awt.Toolkit.getDefaultToolkit()
                val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
                field.isAccessible = true
                field.set(toolkit, "eumeter")
            }
        }
        // Reopen at whatever size it was left at.
        val windowState = rememberWindowState(
            width = com.eumeter.desktop.store.Prefs.windowWidth().dp,
            height = com.eumeter.desktop.store.Prefs.windowHeight().dp,
        )
        // Persist as it changes, so a crash or a kill still remembers.
        androidx.compose.runtime.LaunchedEffect(windowState) {
            androidx.compose.runtime.snapshotFlow { windowState.size }
                .collect { size ->
                    com.eumeter.desktop.store.Prefs.setWindowSize(
                        size.width.value.toInt(),
                        size.height.value.toInt(),
                    )
                }
        }
        Window(
            onCloseRequest = ::exitApplication,
            title = "eumeter",
            icon = painterResource("eumeter-icon.png"),
            state = windowState,
            onPreviewKeyEvent = { event ->
                // Escape first: it belongs to whatever overlay is open, and
                // only reaches the app's own hotkeys when nothing claims it.
                val escaped = event.type == KeyEventType.KeyDown &&
                    event.key == Key.Escape &&
                    com.eumeter.desktop.ui.dispatchEscape()
                escaped || com.eumeter.desktop.ui.Hotkeys.handler?.invoke(event) ?: false
            },
        ) {
            EumeterTheme { Root() }
        }
    }
}
