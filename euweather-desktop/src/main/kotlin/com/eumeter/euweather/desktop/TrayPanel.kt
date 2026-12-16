package com.eumeter.euweather.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.eumeter.desk.PopPlace
import com.eumeter.desk.X11
import com.eumeter.look.EuLabel
import com.eumeter.euweather.LocalDark
import com.eumeter.euweather.LocalHost
import com.eumeter.euweather.Store
import com.eumeter.euweather.clockText
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.graphColors
import com.eumeter.euweather.hourTickText
import com.eumeter.euweather.IconBtn
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.rainAheadText
import javax.swing.Timer

/** How wide the tray's panel is, and how many hours its graph shows. */
private val PANEL_W = 440.dp
private const val PANEL_HOURS = 24

/**
 * TODAY'S GRAPH FROM THE TRAY (Jim, 2026-11-27: the basics live in the
 * tray, the window is for deep dives). A small window under the bar, at the
 * icon when the icon was activated (the screen point the desktop gave) or at
 * the top right from the menu's "Today's graph" — ON THE SCREEN THE ICON IS
 * ON, and it can be DRAGGED anywhere by the grip along its top (Jim,
 * 2026-12-04, two screens: "it popped out on opposite screen display to
 * where tray icon was and cant even move it closer"). Where it was dragged
 * to is where it opens from then on ([PanelMemory]); "Back under the tray
 * icon" in ⋮ undoes that. Which screen, and how much of it a window may use,
 * is eu-desk's PopPlace (it says what was wrong before). GRAPH FIRST: the home
 * place's now and the rain or snow of the next hours, then the next day as
 * the app's own graph (the page's Meteogram, nothing else on it). "Details"
 * unfolds the rest in the app's words ([TrayWords]): the sentence, today, the
 * next hours three apart, where the figures come from and when. "Open
 * euweather" for everything else; ⋮ for Open, Settings, Quit. It goes when
 * clicked away from (it loses the focus), with Escape, "Close", or a click on
 * the icon while it is open.
 *
 * SEEN ONCE, AS IT IS (Jim, 2026-12-03: "quite buggy often especially if
 * clicking around fast: distortions and jumps in places and sizes"). Seen in
 * a private GNOME Shell, before: every open made a new window, which the
 * window manager zoomed and faded in while Compose packed it — for a few
 * frames 32766 px wide (pack() measured the content with no width limit; once,
 * after fast clicks, it stayed that wide) or the screen's height; a click on
 * the icon while open did nothing. Now:
 *  - ONE window, made at the first open and kept while it is used (let go
 *    after [IDLE_MS] closed); shown and hidden, never made again per click.
 *  - Its height is the content's, measured by Compose at the panel's width
 *    ([onHeight]); never pack(), so never another width. The window itself
 *    is as high as the screen allows and cut to that height by a shape
 *    ([reveal]), so Details never resizes it (a resized window was drawn
 *    stretched for a frame) and clicks below it reach what is under it.
 *  - It is placed and sized before it is shown (when just made, see-through
 *    by eu-desk X11.veil until its content is laid out and drawn), and it is
 *    a utility window ([utilityOnX]), which the shell shows at once (no
 *    zoom, no fade).
 *  - A click on the icon toggles it; clicks closer than [STEADY_MS] to the
 *    last change are one click (a double click, a burst, or the click that
 *    took the focus away and closed it).
 *  - "Details" grows it downwards from where it stands (its top never moves).
 *  - The ⋮ menu, which hangs below the panel, is shown once it has come in
 *    ([onMenu]).
 *
 * It only draws what is kept: the tray's refresh fetched it (TrayRun).
 * Everything here runs on the AWT thread.
 */
class TrayPanel(
    private val store: Store, private val host: DeskHost,
    private val onOpen: () -> Unit, private val onSettings: () -> Unit, private val onQuit: () -> Unit,
    private val memory: PanelMemory = PanelMemory.None(),
) {
    /** The look, followed live (the application's composition sets it). */
    var dark by mutableStateOf(true)

    private var window: ComposeWindow? = null
    private var details by mutableStateOf(false)
    /** Which day the graph shows: 0 = from now, 1 = tomorrow, … (the arrows beside it). Back to now at every open. */
    private var day by mutableStateOf(0)
    private val menuOpen = mutableStateOf(false)
    // when it was last opened or closed (System.nanoTime), for [STEADY_MS]
    private var lastChange = 0L
    // the content's height (the window's units), as Compose last measured it; folded: the height to open at
    private var contentH = 0
    private var foldedH = 0
    private var heightAt = 0L
    // how much of the window is seen ([reveal]); cut by a shape (true) or by the window's own height (false)
    private var seenH = 0
    // the ⋮ menu's place while it is open (the window's units, its shadow included): seen beside the content
    private var menuAt: java.awt.Rectangle? = null
    private var shaped = false
    // shown and see-through until it stands where it is wanted ([settle])
    private var want: java.awt.Rectangle? = null
    private var xid: Long? = null
    private var veiled = false
    private var shownAt = 0L
    private var hadFocus = false
    // how high it may be where it stands now (its screen's usable part under its top): Details never grows it past this
    private var room = 0
    // being dragged ([startMove]) until it has stood still a moment ([moveEnd]): not closed for the focus it loses meanwhile
    private var moving = false
    // dragged somewhere (the ⋮ menu then offers the way back under the icon)
    private var moved by mutableStateOf(memory.corner != null)

    val isOpen: Boolean get() = window?.isVisible == true

    /** The icon was clicked: open at [at] (the screen point; null = the top right), or close when open. */
    fun toggle(at: Pair<Int, Int>?) {
        if (System.nanoTime() - lastChange < STEADY_MS * 1_000_000L) return
        if (isOpen) close() else open(at)
    }

    /** Opened from a menu ("Today's graph"): shown, never closed by it. */
    fun show(at: Pair<Int, Int>?) {
        val w = window
        if (w != null && w.isVisible) { w.toFront(); return }
        open(at)
    }

    fun close() {
        val w = window ?: return
        if (!w.isVisible) return
        settle.stop()
        moving = false; moveEnd.stop()
        w.isVisible = false
        menuOpen.value = false
        menuIn.stop(); menuNext = null; menuAt = null
        details = false; day = 0
        lastChange = System.nanoTime()
        idle.restart()
    }

    /** The program ends (or the tray goes): the window with it. */
    fun dispose() {
        settle.stop(); idle.stop(); menuIn.stop(); moveEnd.stop()
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(escape)
        window?.dispose()
        window = null
    }

    private fun open(at: Pair<Int, Int>?) {
        idle.stop()
        val first = window == null
        val w = window ?: make().also { window = it }
        menuOpen.value = false
        details = false; day = 0
        hadFocus = false
        // (AWT's units are the panel's dp already: both are the scaled ones)
        // where the icon was clicked is kept: opened from the icon's menu (no point), it is that screen's
        if (at != null) memory.icon = java.awt.Point(at.first, at.second)
        val spot = spotFor(at?.let { java.awt.Point(it.first, it.second) })
        // as high as its screen allows under it, and cut to its content by a shape ([reveal]): growing or shrinking it
        // (Details) never resizes the window, whose resizes the desktop draws stretched for a frame
        room = spot.maxHeight.coerceAtLeast(GUESS_H)
        val r = java.awt.Rectangle(spot.x, spot.y, PANEL_W.value.toInt(), room)
        moving = false; moveEnd.stop()
        want = r
        // placed and sized while hidden; made (its X window exists, not yet mapped) and see-through before it is shown
        w.bounds = r
        if (!w.isDisplayable) w.addNotify()
        shaped = runCatching { w.graphicsConfiguration.device.isWindowTranslucencySupported(java.awt.GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT) }.getOrDefault(false)
        reveal(w, if (foldedH > 0) foldedH else GUESS_H)
        xid = runCatching { X11.windowId(w) }.getOrNull()
        // a utility window: GNOME shows it at once (it zooms and fades in ordinary windows in)
        xid?.let(::utilityOnX)
        // see-through only when just made, while its content is not yet measured nor drawn; shown again it already
        // stands as it will (a see-through window is not given frames by the desktop, and Compose's drawing waits on
        // them). Asked on the X thread, waited for a moment at most.
        veiled = if (!first) false else xid?.let { id -> runCatching { xCalls.submit<Boolean> { X11.veil(id, true) }.get(150, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false) } ?: false
        shows++
        w.isVisible = true
        w.toFront()
        // the window manager is asked for the focus for this very window (not the program's other one)
        xid?.let { id -> xCalls.execute { runCatching { X11.activate(id) } } }
        shownAt = System.nanoTime()
        lastChange = shownAt
        settle.restart()
    }

    /** [h]: the height the window may take where it stands ([room]). */
    private fun fit(h: Int): Int = if (room <= 0) h else h.coerceAtMost(room)

    /**
     * Where it opens: where the person dragged it to while that is still on a screen, else from the tray — the
     * screen of [icon] (the click), of the last click, or the main one (eu-desk PopPlace). With no screen to ask,
     * the corner of an ordinary one.
     */
    private fun spotFor(icon: java.awt.Point?, screens: List<PopPlace.Screen> = PopPlace.screens()): PopPlace.Spot {
        val width = PANEL_W.value.toInt()
        val need = if (foldedH > 0) foldedH else GUESS_H
        return memory.corner?.let { PopPlace.kept(it, width, HEAD, need, screens) }
            ?: PopPlace.at(icon, memory.icon, screens, width)
            ?: PopPlace.Screen(java.awt.Rectangle(0, 0, 1280, 800), java.awt.Rectangle(0, 0, 1280, 800), true).let { PopPlace.Spot(1280 - width - 8, 8, 784, it) }
    }

    /**
     * THE GRIP WAS PULLED: the window manager moves the window with the pointer, as it moves every family window
     * that draws its own bar (eu-desk X11.moveResize, eu-look's EuWindowBar) — across screens too. False where it
     * cannot be asked: the grip then moves the window itself ([moveBy]).
     */
    private fun startMove(): Boolean {
        val w = window ?: return false
        // it stands where the person puts it from here on: nothing puts it back
        stopSettling()
        moving = true
        moveFrom = w.location
        moveEnd.initialDelay = MOVE_WAIT_MS; moveEnd.restart()
        return runCatching { X11.moveResize(w, X11.MOVE) }.getOrDefault(false)
    }
    private var moveFrom = java.awt.Point(0, 0)

    /** Moved by hand ([dx], [dy] from where the pull began): where the window manager could not be asked. */
    private fun moveBy(dx: Int, dy: Int) {
        val w = window ?: return
        w.setLocation(moveFrom.x + dx, moveFrom.y + dy)
        moveEnd.initialDelay = MOVE_STILL_MS; moveEnd.restart()
    }

    // it has stood still a moment after a pull: that is its place from now on, kept for the next open; the focus a
    // window manager's move may have cost it is asked for again (clicking away still closes it)
    private val moveEnd = Timer(MOVE_STILL_MS) {
        val w = window
        val was = moving
        moving = false
        if (!was || w == null || !w.isVisible) return@Timer
        val at = w.location
        if (at != moveFrom) {
            memory.corner = at; moved = true
            want = java.awt.Rectangle(at.x, at.y, w.width, w.height)
            // how high it may be there (another screen may be lower)
            PopPlace.kept(at, w.width, HEAD, 0, PopPlace.screens())?.let { room = it.maxHeight.coerceAtLeast(seenH) }
        }
        if (!w.isFocused) { w.toFront(); xid?.let { id -> xCalls.execute { runCatching { X11.activate(id) } } } }
    }.apply { isRepeats = false }

    /** ⋮ › "Back under the tray icon": where it was dragged to is forgotten, and it stands under the icon again. */
    private fun backToTray() {
        memory.corner = null; moved = false
        val w = window ?: return
        val spot = spotFor(null)
        room = spot.maxHeight.coerceAtLeast(GUESS_H)
        want = java.awt.Rectangle(spot.x, spot.y, w.width, w.height)
        w.setLocation(spot.x, spot.y)
    }

    /** Compose measured the content [h] high (the window's units): the window takes it, its top where it stands. */
    private fun onHeight(h: Int) {
        if (h <= 0) return
        contentH = h
        if (!details) foldedH = h
        heightAt = System.nanoTime()
        window?.let { reveal(it, h) }
    }

    /** [h] of the window seen: its shape cut there (its top where it stands), or, where shapes cannot be, its height. */
    private fun reveal(w: ComposeWindow, h: Int) {
        if (h <= 0) return
        if (shaped && h <= w.height) {
            val m = menuAt
            val cut = java.awt.Rectangle(0, 0, w.width, h)
            val ok = runCatching {
                w.shape = if (m == null || cut.contains(m)) cut else java.awt.geom.Area(cut).apply { add(java.awt.geom.Area(m.intersection(java.awt.Rectangle(0, 0, w.width, w.height)))) }
            }.isSuccess
            if (ok) { seenH = h; return }
            shaped = false
        }
        runCatching { w.shape = null }
        val target = fit(h)
        if (w.height != target) {
            w.setSize(w.width, target)
            want = want?.let { java.awt.Rectangle(it.x, it.y, it.width, target) }
        }
        seenH = target
    }

    // looked at every frame after showing: uncovered once it stands where it is wanted, at its content's height, unchanged
    // for two frames (at most [SETTLE_MOST] after it was shown)
    private val settle = Timer(16) {
        val w = window
        if (w == null || !w.isShowing) { stopSettling(); return@Timer }
        val r = want
        val now = System.nanoTime()
        // (AWT's word: asking the X server from here was seen to hold this thread for a second while the window
        // manager was busy with the window just shown, and every click waited behind it)
        val where = w.bounds
        if (r != null && where.location != r.location) w.setLocation(r.x, r.y)
        val ready = r != null && where.location == r.location && contentH > 0 && seenH == (if (shaped) contentH else fit(contentH)) &&
            now - heightAt > 32_000_000L && now - shownAt > 32_000_000L
        if (ready || now - shownAt > SETTLE_MOST * 1_000_000L) stopSettling()
    }.apply { isRepeats = true }

    private fun stopSettling() {
        settle.stop()
        if (veiled) {
            veiled = false
            val id = xid ?: return
            val gen = shows
            // off this thread (see [settle]); not if it was hidden and shown again meanwhile (that showing uncovers itself)
            xCalls.execute { if (gen == shows) runCatching { X11.veil(id, false) } }
        }
    }
    // counts the showings, so an uncovering left over from one is never done to the next
    @Volatile private var shows = 0
    private val xCalls = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "euweather-panel-x").apply { isDaemon = true } }

    /**
     * AWT reads a window's Type for its X window when the window is made, then its own default (NORMAL) is set over
     * it (seen: `_NET_WM_WINDOW_TYPE_NORMAL` on this utility frame), and it is written to the X window at every show.
     * So the peer is told again, once it exists (the program runs with sun.awt.X11 opened, see build.gradle.kts).
     * Where that cannot be done it stays an ordinary window, as before.
     */
    private fun utilityOnX(id: Long) {
        runCatching {
            val peer = Class.forName("sun.awt.X11.XToolkit").getDeclaredMethod("windowToXWindow", Long::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(null, id) ?: return
            val kind = Class.forName("sun.awt.X11.XWindowPeer")
            if (kind.isInstance(peer)) kind.getDeclaredField("windowType").apply { isAccessible = true }.set(peer, java.awt.Window.Type.UTILITY)
        }
    }

    /**
     * The ⋮ menu stands at [r] (null: gone). The window shows only the panel ([reveal]), so the menu's place is
     * shown too while it is open, once it has come in: shown at once, its fade-in would be drawn on the dark of
     * the window rather than over what is beneath.
     */
    private fun onMenu(r: java.awt.Rectangle?) {
        menuNext = r
        if (r == null) {
            menuIn.stop()
            if (menuAt != null) { menuAt = null; window?.let { reveal(it, contentH) } }
        } else if (menuAt != null) { menuAt = r; window?.let { reveal(it, contentH) } }
        else if (!menuIn.isRunning) menuIn.restart()
    }
    private var menuNext: java.awt.Rectangle? = null
    private val menuIn = Timer(MENU_IN_MS) { menuNext?.let { menuAt = it; window?.let { w -> reveal(w, contentH) } } }.apply { isRepeats = false }

    private val escape = java.awt.KeyEventDispatcher { e ->
        val w = window
        val mine = w != null && w.isVisible && (e.component === w || javax.swing.SwingUtilities.getWindowAncestor(e.component) === w)
        if (mine && e.id == java.awt.event.KeyEvent.KEY_PRESSED && e.keyCode == java.awt.event.KeyEvent.VK_ESCAPE && !menuOpen.value) { close(); true }
        else false
    }

    // closed a while: the window goes (made again at the next open)
    private val idle = Timer(IDLE_MS) { if (window?.isVisible == false) dispose() }.apply { isRepeats = false }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun make(): ComposeWindow = ComposeWindow().apply {
        // (AWT does not carry this to the X window of a frame: see [utilityOnX])
        type = java.awt.Window.Type.UTILITY
        isUndecorated = true
        isResizable = false
        isAlwaysOnTop = true
        title = "euweather"
        runCatching { TrayPanel::class.java.getResource("/euweather-icon.png")?.let { iconImage = javax.imageio.ImageIO.read(it) } }
        defaultCloseOperation = javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE
        addWindowListener(object : java.awt.event.WindowAdapter() {
            override fun windowClosing(e: java.awt.event.WindowEvent?) = close()
        })
        com.eumeter.desk.WindowGround.lay(this)
        // Escape closes it from the first key, wherever AWT put its keyboard focus (a window shown again may hold it on
        // the frame, not in the content); while the ⋮ menu is open, Escape is the menu's
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(escape)
        val self = this
        // clicked away from: once it has had the focus, losing it closes it (not while its own ⋮ menu has it)
        addWindowFocusListener(object : java.awt.event.WindowFocusListener {
            override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                hadFocus = true
            }
            override fun windowLostFocus(e: java.awt.event.WindowEvent?) {
                val to = e?.oppositeWindow
                // (being dragged: the window manager holds the pointer, and may take the focus with it, for as long)
                if (hadFocus && !moving && !menuOpen.value && (to == null || to.owner != self)) close()
            }
        })
        // dragged by the window manager: each step restarts the wait for it to stand still ([moveEnd])
        addComponentListener(object : java.awt.event.ComponentAdapter() {
            override fun componentMoved(e: java.awt.event.ComponentEvent?) {
                if (moving) { moveEnd.initialDelay = MOVE_STILL_MS; moveEnd.restart() }
            }
        })
        setContent(onKeyEvent = { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { close(); true } else false }) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDark provides dark, LocalHost provides host) {
                com.eumeter.look.EuFamily(dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        // laid out at the panel's width and as high as it needs, whatever the window's height now: that
                        // height is the window's ([onHeight])
                        Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { s ->
                            onHeight(kotlin.math.ceil(s.height / density.density).toInt())
                        }) {
                            PanelBody(store, host, details, { details = !details }, day, { day = it }, menuOpen, onOpen, onSettings, onQuit, ::close,
                                grip = Modifier.pulls(::startMove, ::moveBy), onBack = if (moved) ::backToTray else null) { r ->
                                onMenu(r?.let { java.awt.Rectangle(
                                    (it.left / density.density).toInt() - MENU_SHADOW, (it.top / density.density).toInt() - MENU_SHADOW,
                                    kotlin.math.ceil(it.width / density.density).toInt() + 2 * MENU_SHADOW, kotlin.math.ceil(it.height / density.density).toInt() + 2 * MENU_SHADOW,
                                ) })
                            }
                            // dismissed: its place is cut away at once (its fade would be drawn over the panel's dark ground)
                            val menuShown = menuOpen.value
                            androidx.compose.runtime.SideEffect { if (!menuShown) onMenu(null) }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        /** Clicks closer than this to the last open or close are taken as the same click. */
        const val STEADY_MS = 350L
        /** The longest it stays see-through after showing, waiting to stand as it will. */
        const val SETTLE_MOST = 600L
        /** Closed this long, the window is let go (its memory with it). */
        const val IDLE_MS = 5 * 60_000
        /** The height to open at before the content was ever measured (it stays see-through until it is). */
        const val GUESS_H = 480
        /** The ⋮ menu's coming in (Material's 120 ms, and a frame). */
        const val MENU_IN_MS = 140
        /** Room around the ⋮ menu for its shadow. */
        const val MENU_SHADOW = 8
        /** How much of its top must be on a screen for a place it was dragged to to count (the grip and the first lines). */
        const val HEAD = 64
        /** Pulled by the grip and not moved for this long: the pull is over. */
        const val MOVE_STILL_MS = 350
        /** The same, before the window manager has moved it at all (a press that became no pull). */
        const val MOVE_WAIT_MS = 1500
    }
}

/**
 * What the panel keeps between runs: [corner], where the person dragged it to (null: never, or taken back), and
 * [icon], where the tray icon was last clicked (the icon's menu gives no point; the panel opens on that screen
 * then). AWT's units.
 */
interface PanelMemory {
    var corner: java.awt.Point?
    var icon: java.awt.Point?

    /** Kept for this run only. */
    class None : PanelMemory { override var corner: java.awt.Point? = null; override var icon: java.awt.Point? = null }

    /** In euweather's settings file, beside the tray's switch (so a backup holds it too). */
    class InPrefs(private val prefs: com.eumeter.euweather.StorePrefs) : PanelMemory {
        override var corner: java.awt.Point?
            get() = read(CORNER)
            set(v) = write(CORNER, v)
        override var icon: java.awt.Point?
            get() = read(ICON)
            set(v) = write(ICON, v)

        private fun read(key: String): java.awt.Point? = prefs.getString(key, null)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 2 }?.let { java.awt.Point(it[0], it[1]) }
        private fun write(key: String, p: java.awt.Point?) { if (p != read(key)) prefs.edit().putString(key, p?.let { "${it.x},${it.y}" }).apply() }

        private companion object { const val CORNER = "tray_panel_at"; const val ICON = "tray_icon_at" }
    }
}

/**
 * A pull on this moves the window: [start] once the pointer has gone a few pixels with the button down (true: the
 * window manager has taken the move, and the pointer with it), else [by] with how far it has gone since.
 */
private fun Modifier.pulls(start: () -> Boolean, by: (dx: Int, dy: Int) -> Unit): Modifier =
    pointerHoverIcon(PointerIcon(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR))).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                val p = e.changes.firstOrNull() ?: continue
                if (e.type != PointerEventType.Press || !e.buttons.isPrimaryPressed) continue
                val from = runCatching { java.awt.MouseInfo.getPointerInfo().location }.getOrNull()
                var byHand = false
                while (true) {
                    val m = awaitPointerEvent()
                    if (m.type == PointerEventType.Release || !m.buttons.isPrimaryPressed) break
                    if (!byHand) {
                        if (((m.changes.firstOrNull()?.position ?: p.position) - p.position).getDistance() <= PULL_PX) continue
                        if (start()) break
                        byHand = true
                    }
                    val now = runCatching { java.awt.MouseInfo.getPointerInfo().location }.getOrNull()
                    if (from != null && now != null) by(now.x - from.x, now.y - from.y)
                }
            }
        }
    }

/** A press that has gone this far is a pull (the window's units). */
private const val PULL_PX = 4f


/** The panel's left edge: centred under the icon's [x], kept on the screen; no [x] = the top right. (One screen's arithmetic; which screen, and its usable part, is eu-desk's PopPlace.) */
internal fun panelX(x: Int?, areaX: Int, areaW: Int, panelW: Int, margin: Int = 8): Int {
    val right = areaX + areaW - panelW - margin
    if (x == null) return right
    return (x - panelW / 2).coerceIn(areaX + margin, maxOf(areaX + margin, right))
}

/** The hours the panel's graph shows for [day] (0 = from an hour before now, [PANEL_HOURS] on; k = the k-th day after today, midnight to midnight): first hour and how many. */
internal fun panelSpan(f: com.eumeter.euweather.core.Forecast, nowIndex: Int, day: Int): Pair<Int, Int> {
    val t = f.hourly.time
    if (day <= 0 || nowIndex !in t.indices) { val start = maxOf(0, nowIndex - 1); return start to minOf(PANEL_HOURS + 1, t.size - start) }
    val date = t[nowIndex].toLocalDate().plusDays(day.toLong())
    val start = f.indexOfDay(date)
    if (start < 0) return 0 to 0
    var count = 0
    while (start + count < t.size && t[start + count].toLocalDate() == date) count++
    if (start + count < t.size) count++          // through to the next midnight, so the day's line reaches its end
    return start to count
}

/** The furthest day the arrows reach: the last one the forecast has at least half of. */
internal fun panelLastDay(f: com.eumeter.euweather.core.Forecast, nowIndex: Int): Int {
    var d = 0
    while (d < 16 && panelSpan(f, nowIndex, d + 1).second >= 12) d++
    return d
}

/** What the shown day is called: "Next 24 hours", "Tomorrow", then the weekday and date ("Wed 9 Dec"). */
internal fun panelDayName(f: com.eumeter.euweather.core.Forecast, nowIndex: Int, day: Int, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    if (day <= 0 || nowIndex !in f.hourly.time.indices) return "Next $PANEL_HOURS hours"
    if (day == 1) return "Tomorrow"
    val date = f.hourly.time[nowIndex].toLocalDate().plusDays(day.toLong())
    return date.format(java.time.format.DateTimeFormatter.ofPattern("EEE yyyy/MM/dd", locale))
}

@Composable
private fun PanelBody(
    store: Store, host: DeskHost, details: Boolean, onDetails: () -> Unit, day: Int, onDay: (Int) -> Unit, menuOpen: androidx.compose.runtime.MutableState<Boolean>,
    onOpen: () -> Unit, onSettings: () -> Unit, onQuit: () -> Unit, onClose: () -> Unit,
    /** The grip along the top: a pull on it moves the panel. */
    grip: Modifier = Modifier,
    /** The panel was dragged somewhere: ⋮ offers the way back under the tray icon. Null: it stands there. */
    onBack: (() -> Unit)? = null,
    onMenuAt: (androidx.compose.ui.geometry.Rect?) -> Unit,
) {
    val place = store.home
    val src = store.source
    // read at once (one small file): the window takes its height from what it shows, so it must be there to measure
    val kept = remember(place?.key, src, TrayRun.version) { place?.let { p -> store.cached(p, src) } }
    val now = System.currentTimeMillis()
    val h24 = host.is24Hour
    val view = TrayWords.view(place, kept, store.units, src, h24, now, TrayRun.problem)
    val scheme = MaterialTheme.colorScheme
    val colors = graphColors()
    val f: com.eumeter.euweather.core.Forecast? = kept
    val nowF = f?.indexAt(now) ?: Float.NaN
    val rain = if (f != null && !nowF.isNaN()) rainAheadText(f, nowF.toInt(), store.units) else ""
    Column {
    // THE GRIP: the whole strip along the top is pulled to move the panel (its short bar says so, as a sheet's does).
    // Apart from the words under it, which a drag selects (everything shown can be copied).
    Box(grip.fillMaxWidth().height(16.dp).semantics { contentDescription = "Drag to move" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(scheme.onSurfaceVariant.copy(alpha = 0.45f)))
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        SelectionContainer {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(view.label.ifEmpty { "euweather" }, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Light)
                    // the place and now (the temperature is the big figure above: not said twice), then the rain or snow ahead
                    view.lines.firstOrNull()?.let { line ->
                        Text(if (view.label.isNotEmpty()) line.replace(" · " + view.label, "") else line, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                    if (rain.isNotBlank()) Text(rain, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                }
                view.sky?.let { (sky, night) -> SkyGlyph(sky, colors.warmA, colors.warmB, colors.rain, Modifier.size(56.dp), night = night) }
            }
        }
        if (f != null && !nowF.isNaN()) {
            // DAY BY DAY (Jim, 2026-12-07: "an arrow on the right for next day and then on left to go back, so can
            // click thru days easily"): the graph starts as it always did, from now; → is tomorrow, midnight to
            // midnight, then the day after, as far as the forecast goes; ← comes back. Each arrow keeps its place
            // (the first day has none on the left, the last none on the right), so clicking on walks the days.
            val last = panelLastDay(f, nowF.toInt())
            val shown = day.coerceIn(0, last)
            val (start, count) = panelSpan(f, nowF.toInt(), shown)
            var cursor by remember(shown) { mutableStateOf<Int?>(null) }
            Spacer(Modifier.size(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (shown > 0) IconBtn(Glyph.LEFT, if (shown == 1) "Back to now" else "The day before", onClick = { onDay(shown - 1) }, size = 40.dp) else Spacer(Modifier.size(40.dp))
                SelectionContainer(Modifier.weight(1f)) {
                    Text(panelDayName(f, nowF.toInt(), shown), style = MaterialTheme.typography.titleSmall, color = scheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (shown < last) IconBtn(Glyph.RIGHT, if (shown == 0) "Tomorrow" else "The next day", onClick = { onDay(shown + 1) }, size = 40.dp) else Spacer(Modifier.size(40.dp))
            }
            if (count >= 2) Meteogram(
                f, start, count, nowF, cursor, onCursor = { cursor = it }, lines = emptySet(), units = store.units,
                hourTick = { hourTickText(it, h24) },
                dayLabel = { it.toLocalDate().dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) },
                colors = colors, clock = { clockText(it.hour, it.minute, h24) },
            )
        }
        // DETAILS: the rest of what the menu says — the sentence, today, the next hours, where the figures come from and when
        val rest = view.lines.drop(1).filterNot { it == rain }
        if (rest.any { it != null }) {
            TextButton(onClick = onDetails, modifier = Modifier.padding(top = 4.dp)) {
                EuLabel(if (details) "Fewer details" else "Details")
                com.eumeter.euweather.core.GlyphIcon(if (details) Glyph.UP else Glyph.DOWN, scheme.primary, Modifier.padding(start = 4.dp).size(18.dp))
            }
            if (details) SelectionContainer {
                Column {
                    for (line in rest) {
                        if (line == null) Spacer(Modifier.size(6.dp))
                        else Text(line, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Box {
                IconBtn(Glyph.MORE, "More", onClick = { menuOpen.value = true })
                // where the menu stands is seen too (the panel's window is cut to what it shows)
                DropdownMenu(expanded = menuOpen.value, onDismissRequest = { menuOpen.value = false },
                    // (where it stands whole: while it comes in it is drawn smaller, from a corner)
                    modifier = Modifier.onGloballyPositioned { c ->
                        val b = c.boundsInWindow(); val w = c.size.width; val h = c.size.height
                        onMenuAt(androidx.compose.ui.geometry.Rect(minOf(b.left, b.right - w), minOf(b.top, b.bottom - h), maxOf(b.right, b.left + w), maxOf(b.bottom, b.top + h)))
                    }) {
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Open euweather") }, onClick = { menuOpen.value = false; onOpen() })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Settings") }, onClick = { menuOpen.value = false; onSettings() })
                    if (onBack != null) com.eumeter.look.EuMenuItem(text = { EuLabel("Back under the tray icon") }, onClick = { menuOpen.value = false; onBack() })
                    com.eumeter.look.EuMenuItem(text = { EuLabel("Quit euweather") }, onClick = { menuOpen.value = false; onQuit() })
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) { EuLabel("Close") }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onOpen) { EuLabel("Open euweather") }
        }
    }
    }
}
