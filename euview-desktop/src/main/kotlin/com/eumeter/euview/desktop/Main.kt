package com.eumeter.euview.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.layout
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
import com.eumeter.look.desk.tabDragOut
import com.eumeter.look.desk.tabDropTarget
import com.eumeter.ui.files.FileCommands
import kotlinx.coroutines.launch

/**
 * euview on the desktop: `euview <file>…` opens each file in a tab of its one window; with
 * no file, the start screen (recents, "Open a file…", drop). The viewers and
 * the editor are the phone's (ui-core/files, shared).
 *
 * euview's family socket (eu-desk): `show`, and `open {files, edit}` — a
 * second launch hands its files to the running euview and leaves, so
 * "Open with euview" from a file manager never starts a second program, and
 * each file comes up as a new tab of the window already open (FAM-9).
 */
private val door = FamilySocket("euview", offers = listOf(OpenArgs.OP_OPEN, com.eumeter.desk.TabWire.OP) + com.eumeter.desk.DeskSwitches.OPS) { op, req ->
    // eumeter's "What is recorded": "Remember the files I open" (DeskSwitchOffers)
    com.eumeter.desk.DeskSwitches.answer(op, req, DeskSwitchOffers.offers())?.let { return@FamilySocket it }
    when (op) {
        "show" -> { onUi { Session.open(OpenAsk(emptyList(), emptyList(), false)); SelfWindow.raise() }; FamilySocket.ok() }
        // this app's tabs shown in another family app's strip (docs/SHARED_TABS.md)
        // its own tabs lent (Lending), other apps' tabs taken in (Guests): docs/SHARED_TABS.md §14
        com.eumeter.desk.TabWire.OP -> if (Lending.ready) Guests.host.answer(req, lender = Lending.lender, again = { link, _ -> Lending.again(link) }) else FamilySocket.err("starting")
        OpenArgs.OP_OPEN -> {
            val ask = OpenArgs.handed(req)
            // asked for by another family app, as a tab there: opened without this window coming forward
            if (req.has("into")) return@FamilySocket if (Lending.ready) Lending.openFor(ask) else FamilySocket.err("starting")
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
    // this program's theme: dark unless the person chose light or the computer's (eu-look EuTheme, eu-desk ThemePref)
    com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("euview")) { com.eumeter.desk.ThemePref.set("euview", it) }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()
    // THE LAST MOMENT THAT IS SURE TO RUN (logout, a kill from the install script): what is typed and unsaved is
    // parked now. It is parked a beat after every key anyway; this covers the beat.
    Runtime.getRuntime().addShutdownHook(Thread({ runCatching { Session.drafts.flush() } }, "euview-park"))
    run(ask, com.eumeter.look.desk.HostTabs.WAIT in args)
}

private fun run(ask: OpenAsk, waits: Boolean) = application {
    val asked = remember { booleanArrayOf(false) }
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
        Lending.load()
        if (!waits) Session.open(ask)
    }
    // the last tab closed is the program closed (nothing of euview lingers in a tray)
    LaunchedEffect(Session.windows.size) { if (Session.windows.isEmpty()) { if (waits && !asked[0]) kotlinx.coroutines.delay(20_000); com.eumeter.desk.EndSure.leaving(); exitApplication() } else asked[0] = true }
    // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit);
    // a window with unsaved changes asks first, and euview stays until that is answered
    androidx.compose.runtime.remember { com.eumeter.desk.FamilyQuit.way = { javax.swing.SwingUtilities.invokeLater { Session.quit() } }; 0 }
    val win = Session.front()
    if (win != null) EuviewWindow(win)
    // a tab lent to another family app: its page in a window of its own, laid over that app's
    for (w in Session.windows.toList()) if (w.away) key(w.id) { LentPage(w) }
}

/**
 * THE ONE WINDOW, its tabs on the family's strip (eu-look FamilyTabs), always
 * there with its + (Jim, 2026-11-26: a strip that appears only with a second
 * tab hides where new tabs come from). Every tab stays composed, so a file's unsaved typing, its
 * page and its Back live on while another tab is up; only the tab on screen
 * is placed (drawn, clicked, sized to the window).
 */
/** Other family apps' tabs in euview's strip, laid over its page while chosen (docs/SHARED_TABS.md §14); kept ones in euview's settings. */
internal object Guests {
    val extras = com.eumeter.look.StripExtras()
    private val kept = java.io.File(com.eumeter.desk.XdgPaths.config, "euview/guests.json")
    val host: com.eumeter.look.desk.HostTabs by lazy {
        com.eumeter.look.desk.HostTabs("euview", extras, runCatching { kept.readText() }.getOrNull(), keep = { t -> runCatching { com.eumeter.common.SafeFile.writeText(kept, t) } }).also { h ->
            extras.guestDrag = { id -> with(com.eumeter.look.desk.TabDragHelp) { tabDragOutFor(h, extras, id) } }
            Runtime.getRuntime().addShutdownHook(Thread({ runCatching { h.closing() } }, "euview-guests"))
        }
    }
}

@Composable
private fun EuviewWindow(win: Win) {
    // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
    val state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("euview", 1000, 780, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp)) }
    // full screen and back to how the window was (floating or maximised)
    val before = remember { arrayOf(WindowPlacement.Floating) }
    LaunchedEffect(win.full) {
        if (win.full) { if (state.placement != WindowPlacement.Fullscreen) before[0] = state.placement; state.placement = WindowPlacement.Fullscreen }
        else if (state.placement == WindowPlacement.Fullscreen) state.placement = before[0]
    }
    val name = win.source?.name
    // a tab came back because euview was quit while it was lent: its window, minimised (TabLender.OnQuit)
    LaunchedEffect(Session.startMinimised) { if (Session.startMinimised) { Session.startMinimised = false; state.isMinimized = true } }
    Window(
        // closing the window closes every tab; each with unsaved changes asks for itself
        onCloseRequest = { Session.quit() },
        // (a dot before the name while there are unsaved changes, as editors on this desktop do)
        title = (if (win.unsaved) "• " else "") + (if (name != null) "$name · euview" else "euview"),
        icon = painterResource("euview-icon.png"),
        state = state,
        onPreviewKeyEvent = { e -> Keys.first(win, e) },
        onKeyEvent = { e -> Keys.unclaimed(win, e) },
    ) {
        // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
        DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "euview"); onDispose { m.close() } }
        // every tab's window is this one
        androidx.compose.runtime.SideEffect { Session.window = window; Session.windows.forEach { if (!it.away) it.awt = window } }
        DisposableEffect(window) {
            // THE WINDOW STOPS BEING THE ONE IN USE (another app, another window): the phone's onStop. Unsaved
            // typing is parked now, whatever happens to this program while the person is elsewhere.
            val l = object : java.awt.event.WindowAdapter() {
                override fun windowDeactivated(e: java.awt.event.WindowEvent?) { runCatching { Session.drafts.flush() } }
            }
            window.addWindowListener(l)
            onDispose { window.removeWindowListener(l); if (Session.window === window) Session.window = null }
        }
        com.eumeter.look.desk.HostTabsPlacing(Guests.host, window)
        // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
        com.eumeter.look.EuFamily(com.eumeter.look.euDark()) { com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) {
            // a tab of euview's own dropped back on its window comes home
            // (another app's tab dropped here is taken in as a guest)
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().tabDropTarget { if (it.owner == "euview") Lending.dropped(it) else Guests.host.take(it.text()) }) { Tabs(win) }
        } }
    }
}

/** The strip (always, from one tab) over the tabs, each kept composed; only [shown] is placed. (Internal: TabsKeptTest drives it.) */
@Composable
internal fun Tabs(shown: Win) {
    val tabs = Session.windows
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    // a tab switch takes the caret out of the tab left, so its keys can't reach a tab nobody sees
    LaunchedEffect(shown.id) { runCatching { focus.clearFocus() } }
    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().euMouseBack { !shown.modal && Keys.back(shown) }.background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
        val extras = remember { Guests.extras.also { extras ->
            extras.ownDrag = { i -> tabs.getOrNull(i)?.let { t -> androidx.compose.ui.Modifier.tabDragOut(t.id, { Lending.drag(t) }, me = "euview") { extras.dragsEnded++ } } ?: androidx.compose.ui.Modifier }
            extras.ownMenu = { i -> tabs.getOrNull(i)?.let { Lending.menu(it) }.orEmpty() }
            // Ctrl+Shift+T: a closed tab's file again, at its old place (Session.reopen)
            extras.ownReopen = { e -> (e.what as? String)?.let { Session.reopen(e.at, it) } == true }
        } }
        // (full screen is the page alone, as a lone tab's always was)
        if (!shown.full) androidx.compose.runtime.CompositionLocalProvider(com.eumeter.look.LocalStripExtras provides extras) { com.eumeter.look.FamilyTabs(
            tabs = tabs.map { t -> com.eumeter.look.TabItem("win${t.id}", (if (t.unsaved) "• " else "") + (t.source?.name ?: "euview") + (t.lentTo?.let { " · in $it" } ?: "")) },
            selected = tabs.indexOf(shown),
            // pressing a tab that is in another app brings it home
            onSelect = { i -> extras.shown = null; tabs.getOrNull(i)?.let { if (it.lentTo != null) Lending.bringHome(it) else Session.current = it } },
            onClose = { i -> tabs.getOrNull(i)?.let { Session.requestClose(it) } },
            onNew = { Session.newTab() },
            onMove = { from, to -> Session.move(from, to) },
        ) }
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).fillMaxWidth()) {
            for (t in tabs.toList()) if (!t.away) key(t.id) {
                val on = t === shown
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().layout { m, c ->
                    val p = m.measure(c)
                    layout(p.width, p.height) { if (on) p.place(0, 0) }
                }) { t.page() }
            }
        }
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
internal object Keys {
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
            // tabs (FAM-9): a new one on the start screen, the next / previous
            Key.T -> { Session.newTab(); true }
            Key.Tab -> { Session.cycle(if (e.isShiftPressed) -1 else 1); true }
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
        if (win.isPicture) win.picture.zoomToward(factor)
        else if (win.source != null) Session.changeTextScale(Session.textScale * if (factor > 1f) Win.TEXT_STEP else 1 / Win.TEXT_STEP)
    }

    fun back(win: Win): Boolean {
        // ESC IS BACK, ONE STEP: whatever is open on top first (a find bar; the editor, which asks before dropping
        // changes), then full screen, then from the file to this window's start screen.
        return when {
            win.backs.back() -> true
            win.full -> { win.full = false; true }
            win.source != null -> { win.toStart(); true }
            else -> false
        }
    }

    fun unclaimed(win: Win, e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || win.modal || e.isCtrlPressed) return false
        if (com.eumeter.look.euIsBackKey(e)) return back(win)
        if (e.isAltPressed) return false
        val c = win.commands
        if (win.isPicture) {
            // a picture has no caret: the plain keys are free for it
            when (e.key) {
                Key.DirectionLeft, Key.PageUp -> { win.step(false); return true }
                Key.DirectionRight, Key.PageDown, Key.Spacebar -> { win.step(true); return true }
                Key.F -> { win.toggleFull(); return true }
                // a moving picture: P holds it and lets it run (the bar's Pause / Play)
                Key.P -> { if (win.picture.animated) { win.picture.togglePlaying(); return true } }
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
        // sound and video: the keys every player has
        win.play?.let { p ->
            when (e.key) {
                Key.Spacebar, Key.K -> p.toggle()
                Key.DirectionLeft -> p.skip(-com.eumeter.ui.files.PlayerLogic.SKIP_MS)
                Key.DirectionRight -> p.skip(com.eumeter.ui.files.PlayerLogic.SKIP_MS)
                Key.DirectionUp -> p.loud(p.volume + 5)
                Key.DirectionDown -> p.loud(p.volume - 5)
                Key.PageUp -> win.step(false)
                Key.PageDown -> win.step(true)
                Key.MoveHome -> p.to(0)
                Key.F -> win.toggleFull()
                else -> return false
            }
            return true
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
