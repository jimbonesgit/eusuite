package com.eumeter.eumessages.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.desk.FamilyTray
import com.eumeter.desk.StayTray
import com.eumeter.desk.TrayMark

/**
 * LISTENING WITH THE WINDOW CLOSED IS IN THE TRAY, OR NOT AT ALL
 * (docs/FAMILY_UI.md §22).
 *
 * Until 2026-12-23 closing the window hid it and eumessages went on with
 * nothing on screen: no icon, said once by a notification, and the only way
 * out the gear's Quit in a window that was not there. Jim found it three days
 * later, when euinstaller waited for it to be closed: "never have any apps
 * silently stay open when users try to close … let users close apps they
 * know what they want."
 *
 * Now: closing the window QUITS. Settings › Where messages come from › "Keep
 * listening in the tray" is the person's choice to go on: an icon
 * (eumessages' mark) in the tray, Open and Quit in its menu, and closing the
 * window then leaves eumessages there. Where the desktop shows no tray icon,
 * closing quits whatever the switch says, and the switch's words say why.
 * A start at login is without a window only into the tray.
 */
object StayChoice {
    /** The tray switch: "1" on, "0" off, nothing = never looked at here. */
    const val KEY = "tray"
    /** Before 2026-12-23: "Keep listening when the window is closed", on unless switched off; and that it was said. */
    const val OLD = "stay"
    const val OLD_TOLD = "told.stays"
    /** "due": what changed is still to be said, once, in the window. */
    const val CHANGED = "told.tray"

    /**
     * The person's choice. The first time it is asked after the update, it is worked out from what they had, and
     * ONLY A CHOICE OF THEIR OWN turns the tray on (Jim: "let users close apps they know what they want"): they
     * set "keep listening" on by hand (the old setting was written only when the switch was pressed; left alone it
     * was on by default, which is nobody's choice), or switched on Start with the computer. Someone who merely
     * closed the window under the old default never chose anything: for them it is off, closing quits, and the
     * window says so until they put the notice away. Anyone else starts with it off and is told nothing.
     */
    fun wanted(store: Store, startsAtLogin: Boolean): Boolean {
        store.pref(KEY).let { if (it.isNotEmpty()) return it == "1" }
        val old = store.pref(OLD)
        val chose = old == "1" || (old.isEmpty() && startsAtLogin)
        // it went on unseen for them (the old notification had been shown), by the default alone
        val happened = old.isEmpty() && store.pref(OLD_TOLD) == "1"
        store.setPrefQuiet(KEY, if (chose) "1" else "0")
        if (chose || happened) store.setPrefQuiet(CHANGED, "due")
        return chose
    }

    fun set(store: Store, on: Boolean) = store.setPref(KEY, if (on) "1" else "0")

    fun changeDue(store: Store): Boolean = store.pref(CHANGED) == "due"
    fun changeSaid(store: Store) = store.setPrefQuiet(CHANGED, "said")

    /** What changed, in the window until put away, for someone who had the old way. [wanted]: the tray was their own choice. */
    fun changedWords(wanted: Boolean, up: Boolean): String = when {
        !wanted -> "Changed: eumessages now closes when you close its window. To keep it listening with the window closed, switch on Settings, Where messages come from, Keep listening in the tray: its icon then shows in the tray, with Quit in its menu."
        up -> "Changed: eumessages no longer stays open unseen. While it listens with its window closed, its icon is in the tray, with Quit in its menu. Settings turns that off, and closing then quits."
        else -> "Changed: eumessages no longer stays open unseen. This desktop shows no tray icon, so closing the window now quits eumessages."
    }

    /** The switch's words: one state for the icon and what is said of it. */
    fun words(wanted: Boolean, state: FamilyTray.State?): String = when {
        !wanted -> "Off: closing the window quits eumessages."
        state == FamilyTray.State.UP -> "Its icon is in the tray: closing the window leaves eumessages listening there. Open and Quit are in the icon's menu."
        state == FamilyTray.State.NO_TRAY -> "No tray on this desktop: nothing here shows indicator icons (on GNOME, the AppIndicator extension draws them), so closing the window quits. The icon comes by itself as soon as there is one."
        else -> "Starting…"
    }

    /** What closing the window does. */
    fun closeHides(wanted: Boolean, state: FamilyTray.State?): Boolean = wanted && state == FamilyTray.State.UP

    /** "Start with the computer": what it starts as. */
    fun loginWords(canAutostart: Boolean, wanted: Boolean): String = when {
        !canAutostart -> "For the installed eumessages only."
        wanted -> "Starts in the tray, without a window."
        else -> "Starts with its window open."
    }
}

/** The running half: the icon, and the window brought back whenever eumessages would be out of sight without it. */
class Stay(
    private val store: Store,
    startedHidden: Boolean,
    startsAtLogin: () -> Boolean,
    /** No window of its own on screen, its page in nobody else's. */
    hidden: () -> Boolean,
    open: () -> Unit,
    quit: () -> Unit,
) {
    var wanted by mutableStateOf(StayChoice.wanted(store, runCatching(startsAtLogin).getOrDefault(false))); private set
    /** Where the icon is (null: switched off). */
    var state by mutableStateOf<FamilyTray.State?>(null); private set

    private val tray = StayTray(
        "eumessages", mark = { TrayMark.resource("/eumessages-icon.png", Stay::class.java) },
        onOpen = open, onQuit = quit, hidden = hidden,
        note = { System.err.println("eumessages $it") },
        onState = { s -> state = s },
        // at login the desktop's tray may come after eumessages
        firstMs = if (startedHidden) 60_000 else 5_000,
    )

    val up: Boolean get() = tray.up
    val closeHides: Boolean get() = StayChoice.closeHides(wanted, tray.state)

    fun start() { if (wanted) off { tray.set(true) } }

    fun use(on: Boolean) {
        wanted = on
        StayChoice.set(store, on)
        off { tray.set(on) }
    }

    // (the icon is drawn from the mark and handed to the bus off the window's thread)
    private fun off(work: () -> Unit) { Thread({ runCatching(work) }, "eumessages-tray").apply { isDaemon = true }.start() }
}
