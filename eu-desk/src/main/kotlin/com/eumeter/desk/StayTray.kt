package com.eumeter.desk

import java.awt.image.BufferedImage

/**
 * A PROGRAM THAT GOES ON WITH ITS WINDOW CLOSED DOES SO IN THE TRAY, AND
 * NOWHERE ELSE (docs/FAMILY_UI.md §22).
 *
 * Jim, 2026-12-23, after eumessages had run three days with no window and no
 * icon: "never have any apps silently stay open when users try to close. i
 * abhor apps that do that. let users close apps they know what they want."
 *
 * The rule, held here for every program that stays (eumessages, eusafe):
 *  - closing the window QUITS, unless the person chose the tray AND the icon
 *    is in the tray at that moment ([closeHides]);
 *  - the icon is the program's own mark, bitone like every family tray icon
 *    ([TrayMark]); its menu is the desktop's own and always ends with
 *    "Open <app>" and "Quit <app>";
 *  - a program out of sight whose icon is not there (the tray went, there
 *    never was one, the switch was turned off) gets its window back: after
 *    [goneMs] with the screen unlocked ([TrayGone]; GNOME takes its tray away
 *    at every screen lock, [ScreenLock]). A start at login ([firstMs]) is
 *    given longer, the once: the desktop's tray may come after the program.
 *
 * A PROGRAM WITH A STATE TO SHOW (eusafe: locked or unlocked, 2026-12-23)
 * hands over the picture for it with [picture]: its mark with one small sign,
 * made by the program, shown from then on in place of the plain mark; [tooltip]
 * says the same in words. One state, one source: the program derives the
 * picture, the menu's first line and the tooltip from the same value.
 *
 * euweather and eusync were built before this and keep their own code for
 * the same rule (euweather-desktop Main.kt, eusync-desktop DeskTray.kt).
 */
class StayTray(
    private val app: String,
    /** The program's mark (its window icon's picture). */
    private val mark: () -> BufferedImage?,
    private val onOpen: () -> Unit,
    private val onQuit: () -> Unit,
    /** Out of sight now: no window of its own on screen, its page in nobody else's window. */
    private val hidden: () -> Boolean,
    private val note: (String) -> Unit = {},
    /** Told each time [state] changes (null: the icon is switched off). Not on the window's thread. */
    private val onState: (FamilyTray.State?) -> Unit = {},
    private val locked: () -> Boolean = ScreenLock::locked,
    /** A bus address; null = the session bus (tests give a private one). */
    private val address: String? = null,
    private val goneMs: Long = 5_000,
    /**
     * What brings the window back when the icon has gone ([TrayGone]); [onOpen] unless the program says otherwise.
     * (eusafe locks first: its window is then on the screen by nobody's choice.)
     */
    private val onBack: () -> Unit = onOpen,
    /**
     * Open and Quit pressed by a program that is not the desktop's tray ([FamilyTray.pressedByTray]); null: as the
     * person's own press. (eusafe: an Open from outside locks first, a Quit from outside is said at the next start.)
     */
    private val onOpenOutside: (() -> Unit)? = null,
    private val onQuitOutside: (() -> Unit)? = null,
    /** How long the first wait may be (a start at login); [goneMs] after that. */
    firstMs: Long = goneMs,
    private val lookMs: Long = 1_000,
    /** The icon clicked, at its place on the screen ([FamilyTray]'s CLICKS); null: a click opens the menu. */
    private val onClick: ((x: Int, y: Int) -> Unit)? = null,
    /** The same, asked for by a program that is not the desktop's tray; null: as the person's own click. */
    private val onClickOutside: (() -> Unit)? = null,
) : AutoCloseable {
    /** Where the icon is; null while it is switched off. */
    @Volatile var state: FamilyTray.State? = null; private set
    /** The icon is in the tray right now. */
    val up: Boolean get() = state == FamilyTray.State.UP
    /** Closing the window now leaves the program in the tray; false: closing quits. */
    val closeHides: Boolean get() = up

    @Volatile private var tray: FamilyTray? = null
    @Volatile private var lines: List<FamilyTray.Item> = emptyList()
    @Volatile private var shown: List<Pixmap>? = null
    @Volatile private var tip: String = app
    @Volatile private var closed = false
    private val gone = TrayGone(firstMs, goneMs, lookMs)

    init {
        Thread({
            var n = 0
            while (!closed) {
                runCatching { Thread.sleep(lookMs) }
                if (closed) break
                // a watcher that forgot the icon is given it again (cheap; every half minute)
                if (++n % 30 == 0) runCatching { tray?.look() }
                if (gone.step(runCatching(hidden).getOrDefault(false), up, locked)) {
                    note("tray: $app out of sight with no icon in the tray, its window comes back")
                    runCatching(onBack)
                }
            }
        }, "eu-stay-$app").apply { isDaemon = true }.start()
    }

    /** Switches the icon on or off. Returns at once; [state] follows. */
    @Synchronized fun set(on: Boolean) {
        if (closed) return
        if (!on) { tray?.close(); tray = null; tell(null); return }
        if (tray != null) return
        tell(FamilyTray.State.STARTING)
        val t = FamilyTray(app, app, onActivate = onClick, onActivateOutside = onClickOutside, note = note, onState = { s -> if (tray != null) tell(s) }, address = address)
        tray = t
        (shown ?: runCatching { mark() }.getOrNull()?.let { TrayMark.pixmaps(it) })?.let(t::setIcon) ?: note("tray: $app's mark is missing from the program")
        t.setTooltip(tip)
        menu(t)
        t.start()
    }

    /** Lines of the menu above Open and Quit (a status line, an act of the program's own). */
    fun lines(l: List<FamilyTray.Item>) { lines = l; tray?.let(::menu) }

    /** The icon from now on: the mark with the program's state on it ([TrayMark.pixmaps] sizes). Told to the desktop every time. */
    @Synchronized fun picture(p: List<Pixmap>) { shown = p; tray?.setIcon(p) }

    /** What the icon says when pointed at. Never anything of what the program holds. */
    @Synchronized fun tooltip(text: String) { tip = text; tray?.setTooltip(text) }

    private fun menu(t: FamilyTray) {
        val items = ArrayList<FamilyTray.Item>(lines)
        if (items.isNotEmpty()) items += FamilyTray.Item.Separator
        items += FamilyTray.Item.Action("Open $app", outside = onOpenOutside) { onOpen() }
        items += FamilyTray.Item.Action("Quit $app", outside = onQuitOutside) { onQuit() }
        t.setMenu(items)
    }

    private fun tell(s: FamilyTray.State?) { if (state != s) { state = s; runCatching { onState(s) } } }

    override fun close() { closed = true; synchronized(this) { tray?.close(); tray = null } }
}

/**
 * WHEN THE WINDOW MUST COME BACK: the program is out of sight and its icon
 * is not in the tray, for long enough with the screen unlocked. Plain
 * counting, looked at every [stepMs].
 */
class TrayGone(private val firstMs: Long, private val goneMs: Long, private val stepMs: Long) {
    private var unlockedFor = 0L
    private var first = true

    /** True once each time the wait has run out: bring the window back. */
    fun step(hidden: Boolean, up: Boolean, locked: () -> Boolean): Boolean {
        // seen in the tray once, the start's longer patience is over
        if (up) first = false
        if (!hidden || up) { unlockedFor = 0; return false }
        unlockedFor = if (runCatching(locked).getOrDefault(false)) 0 else unlockedFor + stepMs
        if (unlockedFor < (if (first) firstMs else goneMs)) return false
        unlockedFor = 0; first = false
        return true
    }
}
