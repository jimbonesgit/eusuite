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

fun main(args: Array<String>) {
    // The grounds follow the day and seasons unless this computer said not.
    com.eumeter.look.EuTide.enabled = com.eumeter.desktop.store.Prefs.tonesFollow()
    // `--link=eu://eumeter/…`: open that once up (or hand it to the running one).
    FamilyDoor.openAtStart(args)
    // ONE EUMETER PER PERSON (the family socket, eu-desk): a second launch
    // brings the running one forward and leaves, instead of a second eumeter
    // writing the same folder under the same writer id.
    if (!FamilyDoor.start()) return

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
        // SIZE AND POSITION ARE SAVED AND RESTORED THROUGH THE SAME DOOR
        // (Jim, 2026-09-24: "sizing changed after close/reinstall"). They
        // used to be saved from Compose's WindowState as it changed —
        // INCLUDING the first moments after launch — and handed back to
        // rememberWindowState, which applies them before the window is on
        // screen. On X11 the title bar's size is unknown until the window
        // manager frames the window, so the restore counted it one way and
        // the save another; the adjusted geometry was saved straight back
        // and the window reopened a little different every time. Now: the
        // window opens at the saved values as a first guess, then once it
        // is shown and framed the AWT bounds are set exactly, and only
        // AFTER that is anything saved — from the same AWT bounds the
        // restore used. See the ComponentListener in the Window below.
        val geometryRestored = androidx.compose.runtime.remember { java.util.concurrent.atomic.AtomicBoolean(false) }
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
                // The window as it stands at close is the one to reopen.
                if (geometryRestored.get() && windowState.placement == WindowPlacement.Floating) {
                    runCatching {
                        val b = java.awt.Window.getWindows().firstOrNull { it.isShowing && it is java.awt.Frame }?.bounds
                        if (b != null) {
                            com.eumeter.desktop.store.Prefs.setWindowSize(b.width, b.height)
                            com.eumeter.desktop.store.Prefs.setWindowPosition(b.x, b.y)
                        }
                    }
                }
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
            val awt = window
            androidx.compose.runtime.DisposableEffect(awt) {
                fun saveBounds() {
                    if (!geometryRestored.get()) return
                    if (windowState.placement != WindowPlacement.Floating) return
                    if (awt.extendedState != java.awt.Frame.NORMAL || !awt.isShowing) return
                    val b = awt.bounds
                    com.eumeter.desktop.store.Prefs.setWindowSize(b.width, b.height)
                    com.eumeter.desktop.store.Prefs.setWindowPosition(b.x, b.y)
                }
                val listener = object : java.awt.event.ComponentAdapter() {
                    override fun componentResized(e: java.awt.event.ComponentEvent?) = saveBounds()
                    override fun componentMoved(e: java.awt.event.ComponentEvent?) = saveBounds()
                }
                awt.addComponentListener(listener)
                onDispose { awt.removeComponentListener(listener) }
            }
            androidx.compose.runtime.LaunchedEffect(awt) {
                // Wait until the window manager has framed the window (its
                // insets are known), then place it exactly where it was left.
                var waited = 0
                while ((!awt.isShowing || awt.insets.top == 0) && waited < 40) {
                    kotlinx.coroutines.delay(50); waited++
                }
                kotlinx.coroutines.delay(150)
                if (windowState.placement == WindowPlacement.Floating) {
                    val pos = com.eumeter.desktop.store.Prefs.windowPosition()
                    val w = com.eumeter.desktop.store.Prefs.windowWidth()
                    val h = com.eumeter.desktop.store.Prefs.windowHeight()
                    val screens = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
                        .map { it.defaultConfiguration.bounds }
                    // Only where some screen can still show it — a monitor
                    // unplugged since must not strand the window off-screen.
                    val onScreen = pos != null && screens.any { it.intersects(java.awt.Rectangle(pos.first, pos.second, w, h)) }
                    if (onScreen) awt.setBounds(pos!!.first, pos.second, w, h) else awt.setSize(w, h)
                    kotlinx.coroutines.delay(200)
                }
                geometryRestored.set(true)
            }
            EumeterTheme { Root() }
        }
    }
}
