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

    fun raise() {
        EventQueue.invokeLater {
            runCatching {
                Frame.getFrames().filter { it.isDisplayable && it.isVisible }.forEach { f ->
                    if (f.extendedState and Frame.ICONIFIED != 0) f.extendedState = f.extendedState and Frame.ICONIFIED.inv()
                    f.toFront()
                    f.requestFocus()
                }
            }
            Thread({ X11.raise { ws -> ws.lastOrNull { it.pid == pid } } }, "eu-raise").apply { isDaemon = true }.start()
        }
    }

    /** `-Deu.secondCopy=true`: a development run alongside the installed app, which then doesn't step aside. */
    val secondCopyAllowed: Boolean get() = System.getProperty("eu.secondCopy") == "true"
}
