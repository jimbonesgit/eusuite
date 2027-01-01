package com.eumeter.look.desk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eumeter.desk.PopPlace
import com.eumeter.desk.X11
import com.eumeter.look.EuShapes
import javax.swing.Timer

/**
 * THE SMALL PANEL AT A TRAY ICON, one for the family (euweather's graph, eusafe's unlock and finding; euweather's own
 * until 2026-12-29). A small window under the bar, at the icon when the icon was activated (the screen point the desktop
 * gave) or at the top right from the icon's menu, ON THE SCREEN THE ICON IS ON, and it can be DRAGGED anywhere by the
 * grip along its top (Jim, 2026-12-04, two screens: "it popped out on opposite screen display to where tray icon was and
 * cant even move it closer"). Where it was dragged to is where it opens from then on ([PanelMemory]) until [backToTray].
 * Which screen, and how much of it a window may use, is eu-desk's PopPlace. It goes when clicked away from (it loses the
 * focus), with Escape, or by a click on the icon while it is open.
 *
 * SEEN ONCE, AS IT IS (euweather's; Jim, 2026-12-03: "quite buggy often especially if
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
 *    ([reveal]), so more or less in it never resizes it (a resized window was drawn
 *    stretched for a frame) and clicks below it reach what is under it.
 *  - It is placed and sized before it is shown (when just made, see-through
 *    by eu-desk X11.veil until its content is laid out and drawn), and it is
 *    a utility window ([utilityOnX]), which the shell shows at once (no
 *    zoom, no fade).
 *  - A click on the icon toggles it; clicks closer than [STEADY_MS] to the
 *    last change are one click (a double click, a burst, or the click that
 *    took the focus away and closed it).
 *  - More in it grows it downwards from where it stands (its top never moves).
 *  - The ⋮ menu, which hangs below the panel, is shown once it has come in
 *    ([onMenu]).
 *
 * Everything here runs on the AWT thread.
 */
class TrayPop(
    /** The program, lowercase. */
    private val name: String,
    private val icon: java.awt.Image?,
    /** How wide it is (AWT's units, which are dp). */
    private val width: Int,
    private val memory: PanelMemory = PanelMemory.None(),
    /** The window's title, followed while it stands. */
    private val title: () -> String = { name },
    /** Something in it waits for the person: clicking away does not close it. */
    private val stays: () -> Boolean = { false },
    /** Escape closes it. */
    private val escapes: () -> Boolean = { true },
    /** Escape goes back inside the content first; false: nothing to go back from, and it closes. */
    private val back: () -> Boolean = { false },
    /** The content stands at the height it opens with (euweather: Details folded). */
    private val atRest: () -> Boolean = { true },
    /** Every key, before the content. */
    private val onKey: (KeyEvent) -> Boolean = { false },
    /** The window manager's own close was used on it (Alt+F4): said before it closes. */
    private val onRefused: () -> Unit = {},
    /** It has closed, whatever closed it. */
    private val onHidden: () -> Unit = {},
    private val onMade: (ComposeWindow) -> Unit = {},
    /** The look and what the content needs provided, around everything. */
    private val frame: @Composable (@Composable () -> Unit) -> Unit,
    private val content: @Composable TrayPop.() -> Unit,
) {
    /** The window, while there is one (made at the first open, let go when closed for a while). */
    var window: ComposeWindow? = null; private set
    /** It is on the screen. ONE word for it, read by the program's compositions too. */
    var isOpen by mutableStateOf(false); private set
    /** How many times it was opened (each opening starts its page afresh, where the page keys on it). */
    var opened by mutableStateOf(0); private set
    /** A menu of the content's own is open (euweather's ⋮): Escape and the focus are the menu's. */
    val menuOpen = mutableStateOf(false)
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
    var moved by mutableStateOf(memory.corner != null); private set
    /** Where another window asked for it from, while it stands there; null: at the tray, or where it was dragged to. */
    var away by mutableStateOf<PopPlace.Edge?>(null); private set

    /** The icon was clicked: open at [at] (the screen point; null = the top right), or close when open. */
    fun toggle(at: Pair<Int, Int>?) {
        if (System.nanoTime() - lastChange < STEADY_MS * 1_000_000L) return
        if (isOpen) close() else open(at)
    }

    /**
     * Opened from a menu, or by the program itself: shown, never closed by it. [edge]: asked for from another window, it
     * drops down there ([away]), this once: the tray's place and where the person dragged it to are left as they are.
     */
    fun show(at: Pair<Int, Int>?, edge: PopPlace.Edge? = null) {
        val w = window
        if (w != null && w.isVisible) {
            w.title = title()
            if (edge != null) { stopSettling(); away = edge; val s = spotFor(null); room = s.maxHeight.coerceAtLeast(GUESS_H); want = java.awt.Rectangle(s.x, s.y, w.width, w.height); w.setLocation(s.x, s.y) }
            w.toFront(); return
        }
        open(at, edge)
    }

    fun close() {
        val w = window ?: return
        if (!w.isVisible) return
        isOpen = false
        settle.stop()
        moving = false; moveEnd.stop()
        w.isVisible = false
        menuOpen.value = false
        menuIn.stop(); menuNext = null; menuAt = null
        lastChange = System.nanoTime()
        idle.restart()
        onHidden()
    }

    /** The program ends (or the tray goes): the window with it. */
    fun dispose() {
        settle.stop(); idle.stop(); menuIn.stop(); moveEnd.stop()
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(escape)
        window?.dispose()
        window = null; isOpen = false
    }

    private fun open(at: Pair<Int, Int>?, edge: PopPlace.Edge? = null) {
        idle.stop()
        away = edge
        val first = window == null
        val w = window ?: make().also { window = it }
        menuOpen.value = false
        hadFocus = false
        isOpen = true; opened++
        // (AWT's units are the panel's dp already: both are the scaled ones)
        // where the icon was clicked is kept: opened from the icon's menu (no point), it is that screen's
        if (at != null) memory.icon = java.awt.Point(at.first, at.second)
        val spot = spotFor(at?.let { java.awt.Point(it.first, it.second) })
        // as high as its screen allows under it, and cut to its content by a shape ([reveal]): growing or shrinking it
        // (Details) never resizes the window, whose resizes the desktop draws stretched for a frame
        room = spot.maxHeight.coerceAtLeast(GUESS_H)
        val r = java.awt.Rectangle(spot.x, spot.y, width, room)
        moving = false; moveEnd.stop()
        want = r
        // placed and sized while hidden; made (its X window exists, not yet mapped) and see-through before it is shown
        w.bounds = r
        w.title = title()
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
        val need = if (foldedH > 0) foldedH else GUESS_H
        away?.let { e -> PopPlace.under(e, width, maxOf(need, GUESS_H), screens)?.let { return it } }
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
            // (dragged off another window's place, it is not the tray's place that changed)
            if (away == null) { memory.corner = at; moved = true }
            want = java.awt.Rectangle(at.x, at.y, w.width, w.height)
            // how high it may be there (another screen may be lower)
            PopPlace.kept(at, w.width, HEAD, 0, PopPlace.screens())?.let { room = it.maxHeight.coerceAtLeast(seenH) }
        }
        if (!w.isFocused) { w.toFront(); xid?.let { id -> xCalls.execute { runCatching { X11.activate(id) } } } }
    }.apply { isRepeats = false }

    /** [BACK]: where it was dragged to is forgotten, and it stands under the icon again. */
    fun backToTray() {
        memory.corner = null; moved = false; away = null
        val w = window ?: return
        val spot = spotFor(null)
        room = spot.maxHeight.coerceAtLeast(GUESS_H)
        want = java.awt.Rectangle(spot.x, spot.y, w.width, w.height)
        w.setLocation(spot.x, spot.y)
    }

    /** Compose measured the content [h] high (the window's units): the window takes it, its top where it stands. */
    private fun onHeight(h: Int) {
        // (closed, a program may empty it: that is no height to open at)
        if (h <= 0 || !isOpen) return
        contentH = h
        if (atRest()) foldedH = h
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
    private val xCalls = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "$name-panel-x").apply { isDaemon = true } }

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
        if (mine && e.id == java.awt.event.KeyEvent.KEY_PRESSED && e.keyCode == java.awt.event.KeyEvent.VK_ESCAPE && !menuOpen.value && escapes()) { if (!back()) close(); true }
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
        title = this@TrayPop.title()
        icon?.let { iconImage = it }
        defaultCloseOperation = javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE
        addWindowListener(object : java.awt.event.WindowAdapter() {
            override fun windowClosing(e: java.awt.event.WindowEvent?) { onRefused(); close() }
        })
        com.eumeter.desk.WindowGround.lay(this)
        // Escape closes it from the first key, wherever AWT put its keyboard focus (a window shown again may hold it on
        // the frame, not in the content); while a menu of its own is open, Escape is the menu's
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(escape)
        val self = this
        // clicked away from: once it has had the focus, losing it closes it (not while its own menu has it)
        addWindowFocusListener(object : java.awt.event.WindowFocusListener {
            override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                hadFocus = true
            }
            override fun windowLostFocus(e: java.awt.event.WindowEvent?) {
                val to = e?.oppositeWindow
                // (being dragged: the window manager holds the pointer, and may take the focus with it, for as long)
                if (hadFocus && !moving && !menuOpen.value && !stays() && (to == null || to.owner != self)) close()
            }
        })
        // dragged by the window manager: each step restarts the wait for it to stand still ([moveEnd])
        addComponentListener(object : java.awt.event.ComponentAdapter() {
            override fun componentMoved(e: java.awt.event.ComponentEvent?) {
                if (moving) { moveEnd.initialDelay = MOVE_STILL_MS; moveEnd.restart() }
            }
        })
        onMade(this)
        setContent(onPreviewKeyEvent = onKey, onKeyEvent = { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && escapes()) { if (!back()) close(); true } else false }) {
            val density = LocalDensity.current
            // (what it holds can change while it stands: its title with it)
            val named = this@TrayPop.title()
            androidx.compose.runtime.SideEffect { if (self.title != named) self.title = named }
            frame {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // laid out at the panel's width and as high as it needs, whatever the window's height now: that
                    // height is the window's ([onHeight])
                    Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { s ->
                        onHeight(kotlin.math.ceil(s.height / density.density).toInt())
                    }) {
                        Column(Modifier.fillMaxWidth()) {
                            // THE GRIP: the whole strip along the top is pulled to move the panel (its short bar says so,
                            // as a sheet's does). Apart from the words under it, which a drag selects.
                            Box(Modifier.pulls(::startMove, ::moveBy).fillMaxWidth().height(16.dp).semantics { contentDescription = "Drag to move" }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(width = 36.dp, height = 4.dp).clip(EuShapes.Pill).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)))
                            }
                            content()
                        }
                        // dismissed: the menu's place is cut away at once (its fade would be drawn over the panel's dark ground)
                        val menuShown = menuOpen.value
                        androidx.compose.runtime.SideEffect { if (!menuShown) onMenu(null) }
                    }
                }
            }
        }
    }

    /** Where a menu of the content's own stands ([r], in the window's pixels; [density] of them to one unit): seen beside the panel. */
    fun menuStands(r: androidx.compose.ui.geometry.Rect, density: Float) = onMenu(java.awt.Rectangle(
        (r.left / density).toInt() - MENU_SHADOW, (r.top / density).toInt() - MENU_SHADOW,
        kotlin.math.ceil(r.width / density).toInt() + 2 * MENU_SHADOW, kotlin.math.ceil(r.height / density).toInt() + 2 * MENU_SHADOW))

    companion object {
        /** The words for [backToTray], in every program's panel, offered while it is [moved]. */
        const val BACK = "Back under the tray icon"
        /** Clicks closer than this to the last open or close are taken as the same click. */
        private const val STEADY_MS = 350L
        /** The longest it stays see-through after showing, waiting to stand as it will. */
        private const val SETTLE_MOST = 600L
        /** Closed this long, the window is let go (its memory with it). */
        private const val IDLE_MS = 5 * 60_000
        /** The height to open at before the content was ever measured (it stays see-through until it is). */
        private const val GUESS_H = 480
        /** The ⋮ menu's coming in (Material's 120 ms, and a frame). */
        private const val MENU_IN_MS = 140
        /** Room around the ⋮ menu for its shadow. */
        private const val MENU_SHADOW = 8
        /** How much of its top must be on a screen for a place it was dragged to to count (the grip and the first lines). */
        private const val HEAD = 64
        /** Pulled by the grip and not moved for this long: the pull is over. */
        private const val MOVE_STILL_MS = 350
        /** The same, before the window manager has moved it at all (a press that became no pull). */
        private const val MOVE_WAIT_MS = 1500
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

    /** In a small file of its own. */
    class InFile(private val file: java.io.File) : PanelMemory {
        override var corner: java.awt.Point?
            get() = read("corner")
            set(v) = write("corner", v)
        override var icon: java.awt.Point?
            get() = read("icon")
            set(v) = write("icon", v)

        private fun all() = java.util.Properties().apply { runCatching { file.takeIf { it.isFile }?.reader()?.use(::load) } }
        private fun read(key: String): java.awt.Point? = point(all().getProperty(key))
        private fun write(key: String, p: java.awt.Point?) {
            if (p == read(key)) return
            val kept = all().apply { if (p == null) remove(key) else setProperty(key, "${p.x},${p.y}") }
            runCatching { com.eumeter.common.SafeFile.writeText(file, kept.entries.joinToString("") { "${it.key}=${it.value}\n" }, ownerOnly = true) }
        }
    }

    companion object {
        /** "12,34" as a point; null: no place. */
        fun point(s: String?): java.awt.Point? = s?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 2 }?.let { java.awt.Point(it[0], it[1]) }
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
