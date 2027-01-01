package com.eumeter.desktop

import androidx.compose.runtime.remember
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

fun main(args: Array<String>) {
    // The grounds follow the day and seasons unless this computer said not.
    com.eumeter.look.EuTide.enabled = com.eumeter.desktop.store.Prefs.tonesFollow()
    // THE DESKTOP'S eu:// HANDLER (its desktop entry claims x-scheme-handler/eu): a link to another family app
    // is handed to that app (a new tab in its open window, else it starts with it; eu-desk FamilyOpen) and this
    // launch leaves without a window.
    if (com.eumeter.desk.FamilyOpen.dispatch(com.eumeter.common.EuApps.EUMETER, args)) return
    // `--link=eu://eumeter/…` or a bare link: open that once up as a new tab (or hand it to the running one).
    FamilyDoor.openAtStart(args)
    // ONE EUMETER PER PERSON (the family socket, eu-desk): a second launch
    // brings the running one forward and leaves, instead of a second eumeter
    // writing the same folder under the same writer id.
    if (com.eumeter.look.desk.HostTabs.WAIT in args) FamilyDoor.windowWanted.value = false
    if (!FamilyDoor.start()) return
    runCatching { com.eumeter.ui.room.SessionSwitches.open(com.eumeter.desktop.store.Prefs.sessionSwitches()) { com.eumeter.desktop.store.Prefs.setSessionSwitches(it) } }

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
        // Made where it was left (eu-desk WindowMemory.opening), so its first frame is there: the family's one door,
        // eumeter's older Prefs only the first guess until it has its own.
        val opening = remember {
            val prefs = com.eumeter.desktop.store.Prefs
            com.eumeter.desk.WindowMemory.opening(
                "eumeter", prefs.windowWidth(), prefs.windowHeight(),
                first = prefs.windowPosition().let { pos ->
                    com.eumeter.desk.WindowMemory.Saved(pos?.first, pos?.second, prefs.windowWidth(), prefs.windowHeight(), prefs.windowMaximized())
                },
            )
        }
        val windowState = rememberWindowState(
            placement = if (opening.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating,
            width = opening.width.dp,
            height = opening.height.dp,
            position = if (opening.x != null && opening.y != null) androidx.compose.ui.window.WindowPosition((opening.x ?: 0).dp, (opening.y ?: 0).dp)
            else androidx.compose.ui.window.WindowPosition.PlatformDefault,
        )
        // Size, place and maximised are kept by the family's one door (eu-desk WindowMemory), followed in the
        // Window below; the values above, from before it, are only the first guess until it has its own.
        // The phone saves on ON_PAUSE; closing the window is the
        // desktop's pause. Flush every open editor BEFORE exiting —
        // exitApplication() does not promise the composition a dispose.
        val end = {
            com.eumeter.desk.EndSure.leaving()   // closed is gone, whatever a step below does (docs/FAMILY_UI.md §22)
            com.eumeter.desktop.ui.EditorFlush.all()
            FamilyDoor.shell.value?.let { runCatching { it.persist() } }
            // Preferences are written a beat after they change (off the
            // UI thread); closing must not lose that beat.
            com.eumeter.desktop.store.Prefs.flush()
            exitApplication()
        }
        val owner = FamilyDoor.owner
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit):
        // every open editor saved first, as closing the window does; a tab standing in another app comes home with it
        com.eumeter.desk.FamilyQuit.way = { javax.swing.SwingUtilities.invokeLater { if (owner.lent.isNotEmpty()) runCatching { owner.quitting(false) }; end() } }
        // A TAB OF EUMETER'S STANDS IN ANOTHER APP: closing this window closes what is in this window (docs/SHARED_TABS.md
        // §25), and that tab is not. The window goes; eumeter goes on until that tab is closed or comes home.
        val closeWindow: () -> Unit = {
            if (owner.lent.isEmpty()) end()
            else {
                com.eumeter.desktop.ui.EditorFlush.all()
                val away = { FamilyDoor.windowWanted.value = false }
                FamilyDoor.tabs?.closeThen(away) ?: away()
            }
        }
        // started only for a tab pinned elsewhere, or closed while one stood there: done when none does any more
        val wanted = FamilyDoor.windowWanted.value
        androidx.compose.runtime.LaunchedEffect(owner.lent.isEmpty(), wanted) {
            if (wanted || owner.lent.isNotEmpty()) return@LaunchedEffect
            kotlinx.coroutines.delay(if (FamilyDoor.everLent) 1_500 else 60_000)
            if (owner.lent.isEmpty() && !FamilyDoor.windowWanted.value) end()
        }
        // a lent tab's page, over the page of the app it stands in
        com.eumeter.look.desk.OwnerPages(owner, painterResource("eumeter-tile.png"), onKey = { item, e -> FamilyDoor.keysOf(item.id).onKey(e) }) { item ->
            FamilyDoor.shell.value?.let { sh -> sh.wsOf(item.id)?.let { ws -> com.eumeter.desktop.ui.LentPage(sh, ws, FamilyDoor.keysOf(item.id)) } }
        }
        // the last tab's ✕ is this same close (docs/SHARED_TABS.md §16)
        com.eumeter.desktop.FamilyDoor.closeWindow = closeWindow
        Window(
            onCloseRequest = closeWindow,
            visible = wanted,
            title = "eumeter",
            // the window's and the launcher's icon is the mark on the family's rounded dark tile, as every
            // family app's is (2026-11-23); the mark alone (eumeter-icon.png) is what the app draws inside itself
            icon = painterResource("eumeter-tile.png"),
            state = windowState,
            // (Escape first, to whatever overlay is open; then the app's own shortcuts: WindowKeys)
            onPreviewKeyEvent = { event -> com.eumeter.desktop.ui.Hotkeys.onKey(event) },
            // (and last, what no menu, page or field took: Escape steps back, WindowKeys.after)
            onKeyEvent = { event -> com.eumeter.desktop.ui.Hotkeys.onKeyAfter(event) },
        ) {
            val awt = window
            com.eumeter.desktop.FamilyDoor.window = awt
            // shown again (a tab came home, eumeter was asked for): in front, once it is there
            androidx.compose.runtime.LaunchedEffect(wanted) { if (wanted && FamilyDoor.everLent) { kotlinx.coroutines.delay(120); com.eumeter.desk.SelfWindow.raise() } }
            // the family's dark ground until Compose paints, never Swing's pale grey (eu-desk WindowGround)
            androidx.compose.runtime.remember(awt) { com.eumeter.desk.WindowGround.lay(awt) }
            androidx.compose.runtime.DisposableEffect(awt) {
                val prefs = com.eumeter.desktop.store.Prefs
                val memory = com.eumeter.desk.WindowMemory.follow(
                    awt,
                    "eumeter",
                    first = prefs.windowPosition().let { pos ->
                        com.eumeter.desk.WindowMemory.Saved(
                            pos?.first, pos?.second, prefs.windowWidth(), prefs.windowHeight(), prefs.windowMaximized(),
                        )
                    },
                )
                onDispose { memory.close() }
            }
            EumeterTheme { Root() }
        }
    }
}
