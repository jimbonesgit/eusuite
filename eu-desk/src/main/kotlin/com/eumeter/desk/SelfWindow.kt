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
