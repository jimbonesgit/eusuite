package com.eumeter.desk

import java.awt.EventQueue
import java.awt.Frame

/**
 * BRINGING THIS APP'S OWN WINDOW FORWARD, from any thread (a `show` arriving
 * on the family socket, a second launch). AWT's toFront alone is often
 * refused by the window manager, so the window is also asked for by pid,
 * the way a pager does it ([X11.activate]).
 *
 * Apps whose window can be closed to a tray (eusync, eusafe, eumessages)
 * first make it visible again themselves, then call this.
 */
object SelfWindow {
    private val pid: Long = ProcessHandle.current().pid()

    /** What this program does first when it is asked for by name: a page standing in another app comes into view or home (eu-look OnePageTabs). UI thread. */
    @Volatile var wanted: (() -> Unit)? = null

    /** Asked for by the person (a second start, its tile, a link; [FamilySocket] says so for every program): something of it shows, wherever its page was. */
    fun asked() { wanted?.let { w -> EventQueue.invokeLater { runCatching(w) } } }

    /** Is a window of this program's on the screen, or in the dock? */
    fun showing(): Boolean = runCatching { Frame.getFrames().any { it.isDisplayable && it.isVisible } }.getOrDefault(false)

    /**
     * [w] to the front WITH THE KEYBOARD WHERE IT WAS IN IT: the part of the window that last had it. Asked of the window
     * itself (`requestFocus()` on the frame, as every program did until 2026-12-26), the frame takes every key and gives
     * none to the page: the window comes forward and is deaf until something in it is clicked (seen in eusafe 2026-12-23,
     * in eureferences three days later, then in nine of the fourteen). The one way for every window of ours. UI thread.
     * [ask]: the desktop is asked for the window too, as a pager asks. Without that the window came to the front, the desktop
     * said it had the keyboard, and Java never heard so: deaf all the same (eusync and eumessages, which came forward by
     * their own code). Not for a page laid over another app's window, which its host brings up.
     */
    fun front(w: java.awt.Window, ask: Boolean = true) {
        val had = w.mostRecentFocusOwner
        w.toFront()
        (had?.takeIf { it !== w } ?: w.focusTraversalPolicy?.getDefaultComponent(w) ?: w).requestFocus()
        if (ask) X11.windowId(w)?.let { id -> Thread({ X11.activate(id) }, "eu-front").apply { isDaemon = true }.start() }
    }

    fun raise() {
        EventQueue.invokeLater {
            runCatching {
                Frame.getFrames().filter { it.isDisplayable && it.isVisible }.forEach { f ->
                    if (f.extendedState and Frame.ICONIFIED != 0) f.extendedState = f.extendedState and Frame.ICONIFIED.inv()
                    front(f, ask = false)   // (asked for below, the topmost of them once)
                }
            }
            Thread({ X11.raise { ws -> ws.lastOrNull { it.pid == pid } } }, "eu-raise").apply { isDaemon = true }.start()
        }
    }

    /** `-Deu.secondCopy=true`: a development run alongside the installed app, which then doesn't step aside. */
    val secondCopyAllowed: Boolean get() = System.getProperty("eu.secondCopy") == "true"
}
