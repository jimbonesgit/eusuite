package com.eumeter.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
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
    //
    // "Is it running?" is answered by KNOCKING ON ITS SOCKET, never by
    // grepping the process table. The old `pgrep -f /opt/eusync` matched
    // any process whose command line happened to contain that string —
    // one such bystander at startup and the launch was silently skipped,
    // which is exactly the "it's checked but eusync doesn't start" report.
    // The socket has no such failure mode: a live listener answers, a
    // stale port file or a half-dead process does not, and then we start
    // it. ensureRunningHidden also swallows the double-start case —
    // eusync's own single-instance lock makes a redundant launch exit.
    if (com.eumeter.desktop.store.Prefs.launchEusync()) {
        runCatching { com.eumeter.desktop.store.EusyncCall.ensureRunningHidden() }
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
        // Reopen WHERE it was left too, not just how big (Jim).
        // Maximised is remembered as a STATE, not as a size (see Prefs).
        val savedPos = com.eumeter.desktop.store.Prefs.windowPosition()
        val windowState = rememberWindowState(
            placement = if (com.eumeter.desktop.store.Prefs.windowMaximized()) {
                WindowPlacement.Maximized
            } else {
                WindowPlacement.Floating
            },
            width = com.eumeter.desktop.store.Prefs.windowWidth().dp,
            height = com.eumeter.desktop.store.Prefs.windowHeight().dp,
            position = savedPos?.let { (x, y) ->
                androidx.compose.ui.window.WindowPosition(x.dp, y.dp)
            } ?: androidx.compose.ui.window.WindowPosition.PlatformDefault,
        )
        // Persist as it changes, so a crash or a kill still remembers.
        // Size and position are only worth keeping while the window is
        // FLOATING: maximised, both describe the screen, and un-maximising
        // later would otherwise come back to a window the size of the
        // screen instead of the one the user had shaped.
        androidx.compose.runtime.LaunchedEffect(windowState) {
            androidx.compose.runtime.snapshotFlow { windowState.placement to windowState.size }
                .collect { (placement, size) ->
                    if (placement != WindowPlacement.Floating) return@collect
                    com.eumeter.desktop.store.Prefs.setWindowSize(
                        size.width.value.toInt(),
                        size.height.value.toInt(),
                    )
                }
        }
        androidx.compose.runtime.LaunchedEffect(windowState) {
            androidx.compose.runtime.snapshotFlow { windowState.placement to windowState.position }
                .collect { (placement, pos) ->
                    if (placement != WindowPlacement.Floating) return@collect
                    if (pos.isSpecified) {
                        com.eumeter.desktop.store.Prefs.setWindowPosition(
                            pos.x.value.toInt(), pos.y.value.toInt(),
                        )
                    }
                }
        }
        androidx.compose.runtime.LaunchedEffect(windowState) {
            androidx.compose.runtime.snapshotFlow { windowState.placement }
                .collect { placement ->
                    // Fullscreen is a moment, not a way of leaving the app.
                    if (placement == WindowPlacement.Fullscreen) return@collect
                    com.eumeter.desktop.store.Prefs.setWindowMaximized(
                        placement == WindowPlacement.Maximized,
                    )
                }
        }
        Window(
            // The phone saves on ON_PAUSE; closing the window is the
            // desktop's pause. Flush every open editor BEFORE exiting —
            // exitApplication() does not promise the composition a dispose.
            onCloseRequest = {
                com.eumeter.desktop.ui.EditorFlush.all()
                // Preferences are written a beat after they change (off the
                // UI thread); closing must not lose that beat.
                com.eumeter.desktop.store.Prefs.flush()
                exitApplication()
            },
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
