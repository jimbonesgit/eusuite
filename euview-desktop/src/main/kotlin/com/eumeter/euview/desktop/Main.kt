package com.eumeter.euview.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.SelfWindow
import com.eumeter.desk.XdgPaths
import com.eumeter.ui.files.FileCommands
import kotlinx.coroutines.launch

/**
 * euview on the desktop: `euview <file>…` opens each file in a window; with
 * no file, the start screen (recents, "Open a file…", drop). The viewers and
 * the editor are the phone's (ui-core/files, shared).
 *
 * euview's family socket (eu-desk): `show`, and `open {files, edit}` — a
 * second launch hands its files to the running euview and leaves, so
 * "Open with euview" from a file manager never starts a second program.
 */
private val door = FamilySocket("euview", offers = listOf(OpenArgs.OP_OPEN)) { op, req ->
    when (op) {
        "show" -> { onUi { Session.open(OpenAsk(emptyList(), emptyList(), false)); SelfWindow.raise() }; FamilySocket.ok() }
        OpenArgs.OP_OPEN -> {
            val ask = OpenArgs.handed(req)
            onUi { Session.open(ask); SelfWindow.raise() }
            FamilySocket.ok()
        }
        else -> null
    }
}

/** The windows and what they show are touched on the UI thread only; the socket answers on its own. */
private fun onUi(run: () -> Unit) = java.awt.EventQueue.invokeLater { runCatching(run) }

fun main(args: Array<String>) {
    val ask = OpenArgs.parse(args)
    if (!door.start() && !SelfWindow.secondCopyAllowed) {
        // Another euview runs: it takes the files and comes forward. Only if it does not answer (stuck, or too old
        // to know "open") do they open here after all — a file asked for is never silently left unopened.
        val running = XdgPaths.socket("euview")
        if (OpenArgs.handOver(ask).all { FamilySocket.ask(running, it, 4_000) != null }) return
    }
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("euview") { com.eumeter.look.EuTide.enabled = it }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    // THE LAST MOMENT THAT IS SURE TO RUN (logout, a kill from the install script): what is typed and unsaved is
    // parked now. It is parked a beat after every key anyway; this covers the beat.
    Runtime.getRuntime().addShutdownHook(Thread({ runCatching { Session.drafts.flush() } }, "euview-park"))
    run(ask)
}

private fun run(ask: OpenAsk) = application {
    // X11 WM_CLASS pinned to "euview" so the dock matches the desktop entry —
    // the family's reflection fix, and like theirs it MUST run inside
    // application{} (early AWT init freezes display-scale detection).
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "euview")
        }
        Session.load()
        Session.open(ask)
    }
    // the last window closed is the program closed (nothing of euview lingers in a tray)
    LaunchedEffect(Session.windows.size) { if (Session.windows.isEmpty()) exitApplication() }
    for (win in Session.windows.toList()) key(win.id) { EuviewWindow(win) }
}

@Composable
private fun EuviewWindow(win: Win) {
    // each new window a step down and right of the last, so a second file never hides the first exactly
    val state = rememberWindowState(
        size = DpSize(1000.dp, 780.dp),
        position = if (win.id == 1) WindowPosition.PlatformDefault else WindowPosition((60 + (win.id % 8) * 36).dp, (40 + (win.id % 8) * 36).dp),
    )
    // full screen and back to how the window was (floating or maximised)
    val before = remember { arrayOf(WindowPlacement.Floating) }
    LaunchedEffect(win.full) {
        if (win.full) { if (state.placement != WindowPlacement.Fullscreen) before[0] = state.placement; state.placement = WindowPlacement.Fullscreen }
        else if (state.placement == WindowPlacement.Fullscreen) state.placement = before[0]
    }
    val name = win.source?.name
    Window(
        onCloseRequest = { Session.requestClose(win) },
        // (a dot before the name while there are unsaved changes, as editors on this desktop do)
        title = (if (win.unsaved) "• " else "") + (if (name != null) "$name — euview" else "euview"),
        icon = painterResource("euview-icon.png"),
        state = state,
        onPreviewKeyEvent = { e -> Keys.first(win, e) },
        onKeyEvent = { e -> Keys.unclaimed(win, e) },
    ) {
        DisposableEffect(window) {
            win.awt = window
            // THE WINDOW STOPS BEING THE ONE IN USE (another app, another window): the phone's onStop. Unsaved
            // typing is parked now, whatever happens to this program while the person is elsewhere.
            val l = object : java.awt.event.WindowAdapter() {
                override fun windowDeactivated(e: java.awt.event.WindowEvent?) { runCatching { Session.drafts.flush() } }
            }
            window.addWindowListener(l)
            onDispose { window.removeWindowListener(l); if (win.awt === window) win.awt = null }
        }
        // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
        com.eumeter.look.EuFamily(isSystemInDarkTheme()) { com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) { WinContent(win) } }
    }
}

/**
 * THE KEYBOARD (every one of these also has a visible door: a button, a
 * chip or a ⋮ entry). Two passes, as Compose hands keys down and back up:
 *  - [first] sees a key before anything on screen: the Ctrl shortcuts,
 *    which must work while the caret is in the text;
 *  - [unclaimed] sees what nothing focused wanted: Esc, the arrows, Page
 *    Up / Down, Home / End — so a text field keeps its own caret keys.
 * An open PDF takes its own set (PdfCtl): pages, sizes, Go to page, find.
 * What a key does to the open file is asked of the shared viewers by name
 * (FileCommands): the key does exactly what the button on screen does.
 */
private object Keys {
    fun first(win: Win, e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        if (e.key == Key.F11) { if (!win.modal) win.toggleFull(); return true }
        if (!e.isCtrlPressed || e.isAltPressed) return false
        // (while one of this window's own asks is up, the keys belong to it)
        if (win.modal) return false
        val c = win.commands
        val src = win.source
        // AN OPEN PDF has its own Ctrl keys (each one a button on its bar or an entry of its ⋮)
        val pdf = win.pdf?.takeIf { it.ready }
        if (pdf != null) when (e.key) {
            Key.G -> { pdf.goAsk = true; return true }
            Key.C -> if (e.isShiftPressed) { pdf.copyPageText(); return true }
            Key.Equals, Key.Plus, Key.NumPadAdd -> { pdf.zoomIn(); return true }
            Key.Minus, Key.NumPadSubtract -> { pdf.zoomOut(); return true }
            Key.Zero, Key.NumPad0 -> { pdf.fitWidth(); return true }
            Key.One, Key.NumPad1 -> { pdf.actual(); return true }
            Key.Two, Key.NumPad2 -> { pdf.fitPage(); return true }
            else -> {}
        }
        return when (e.key) {
            Key.O -> { win.pickAndOpen(); true }
            Key.W -> { Session.requestClose(win); true }
            Key.Q -> { Session.quit(); true }
            Key.S -> {
                if (e.isShiftPressed) { if (!c.run(FileCommands.SAVE_COPY) && src != null) win.saveCopyOfFile() }
                // (Ctrl+S with nothing changed is a habit, not a mistake: nothing happens, as the ghosted Save shows)
                else c.run(FileCommands.SAVE)
                true
            }
            Key.F -> {
                if (!c.run(FileCommands.FIND)) win.chips.say(if (src == null) "No recent files to search yet." else "There is nothing to search in this kind of file.")
                true
            }
            Key.H -> {
                // Replace lives in the editor: from the reading view the key goes through "Edit text" first
                if (!c.run(FileCommands.REPLACE)) {
                    if (c.run(FileCommands.EDIT)) Session.ui.launch { kotlinx.coroutines.delay(80); c.run(FileCommands.REPLACE) }
                    else win.chips.say(if (src == null) "Open a text file to find and replace in it." else "Find and replace works in text files euview can edit; this isn't one (or it is too large).")
                }
                true
            }
            // (false when no editor is up: a search field keeps its own undo)
            Key.Z -> c.run(if (e.isShiftPressed) FileCommands.REDO else FileCommands.UNDO)
            Key.Y -> c.run(FileCommands.REDO)
            Key.Equals, Key.Plus, Key.NumPadAdd -> { zoom(win, KEY_STEP); true }
            Key.Minus, Key.NumPadSubtract -> { zoom(win, 1 / KEY_STEP); true }
            Key.Zero, Key.NumPad0 -> { if (win.isPicture) win.picture.fit() else if (src != null) Session.changeTextScale(1f); true }
            Key.One, Key.NumPad1 -> if (win.isPicture) { win.picture.actual(); true } else false
            else -> false
        }
    }

    /** Ctrl + / −: a picture is looked at closer; anything else has its text made larger (kept for next time). */
    private fun zoom(win: Win, factor: Float) {
        if (win.isPicture) win.picture.zoomBy(factor)
        else if (win.source != null) Session.changeTextScale(Session.textScale * if (factor > 1f) Win.TEXT_STEP else 1 / Win.TEXT_STEP)
    }

    fun unclaimed(win: Win, e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || win.modal || e.isCtrlPressed || e.isAltPressed) return false
        val c = win.commands
        if (e.key == Key.Escape) {
            // ESC IS BACK, ONE STEP: whatever is open on top first (a find bar; the editor, which asks before dropping
            // changes), then full screen, then from the file to this window's start screen.
            return when {
                win.backs.back() -> true
                win.full -> { win.full = false; true }
                win.source != null -> { win.toStart(); true }
                else -> false
            }
        }
        if (win.isPicture) {
            // a picture has no caret: the plain keys are free for it
            when (e.key) {
                Key.DirectionLeft, Key.PageUp -> { win.step(false); return true }
                Key.DirectionRight, Key.PageDown, Key.Spacebar -> { win.step(true); return true }
                Key.F -> { win.toggleFull(); return true }
                Key.DirectionUp -> { win.picture.pan(0f, PAN_STEP); return true }
                Key.DirectionDown -> { win.picture.pan(0f, -PAN_STEP); return true }
                Key.MoveHome, Key.MoveEnd -> {
                    val list = win.album ?: return false
                    (if (e.key == Key.MoveHome) list.firstOrNull() else list.lastOrNull())?.let { if (it != win.source?.file) win.show(it, walking = true) }
                    return true
                }
            }
            return false
        }
        // A PDF has no caret either (its find field takes its own keys first: these are what it left)
        win.pdf?.takeIf { it.ready }?.let { pdf ->
            when (e.key) {
                Key.DirectionRight -> pdf.next()
                Key.DirectionLeft -> pdf.previous()
                Key.PageDown -> pdf.screen(forward = true)
                Key.PageUp -> pdf.screen(forward = false)
                Key.Spacebar -> pdf.screen(forward = !e.isShiftPressed)
                Key.DirectionDown -> pdf.line(down = true)
                Key.DirectionUp -> pdf.line(down = false)
                Key.MoveHome -> pdf.first()
                Key.MoveEnd -> pdf.last()
                else -> return false
            }
            return true
        }
        return when (e.key) {
            Key.DirectionUp -> c.run(FileCommands.LINE_UP)
            Key.DirectionDown -> c.run(FileCommands.LINE_DOWN)
            Key.PageUp -> c.run(FileCommands.PAGE_UP)
            // (not Space: it is a letter to the find bar)
            Key.PageDown -> c.run(FileCommands.PAGE_DOWN)
            Key.MoveHome -> c.run(FileCommands.TO_START)
            Key.MoveEnd -> c.run(FileCommands.TO_END)
            else -> false
        }
    }

    private const val PAN_STEP = 80f
}
