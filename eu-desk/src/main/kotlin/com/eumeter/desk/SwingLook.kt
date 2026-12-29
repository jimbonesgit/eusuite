package com.eumeter.desk

import java.util.concurrent.atomic.AtomicBoolean

/**
 * SWING'S LOOK IS SET ONCE THE FIRST WINDOW IS DRAWN, NOT BEFORE IT IS MADE (Jim, 2026-12-28: the family's desktop apps
 * "are really really slow to load and start"; docs/DESKTOP_START.md).
 *
 * Compose sets the computer's own look for Swing before its first window: GTK is loaded, its styles are read and Java's
 * font tables are built, on the main thread, with nothing on the screen yet. Sampled, it was the longest single stretch
 * of every app's start. Nothing a Compose window draws uses it: only Swing's own parts do, which in the family are the
 * file dialogs (JFileChooser). So the packages start with `-Dskiko.rendering.laf.global=false` (the root build file),
 * which leaves out that one step and nothing else (the screen's scale is still sensed), and the same look is set here,
 * on a thread of its own, when the first window's first frame is drawn ([WindowMemory]). The dialogs look as they did.
 *
 * Where the option is not given (a run from the source, a package from before), Compose has set the look already and
 * nothing is done here.
 */
object SwingLook {
    internal const val OPTION = "skiko.rendering.laf.global"
    private val begun = AtomicBoolean(false)

    /** Is the look still to be set by us: only where the start left it out. */
    internal fun ours(option: String? = System.getProperty(OPTION)): Boolean = option == "false"

    /** The first window's first frame is drawn. Once; later calls do nothing. */
    fun afterFirstFrame(set: () -> Unit = ::set) {
        if (!ours() || !begun.compareAndSet(false, true)) return
        Thread({ runCatching(set) }, "eu-swing-look").apply { isDaemon = true }.start()
    }

    /** What Compose's own start does (skiko `setSystemLookAndFeel`), word for word. */
    private fun set() {
        javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName())
    }
}
