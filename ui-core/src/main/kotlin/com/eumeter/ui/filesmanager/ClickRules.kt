package com.eumeter.ui.filesmanager

/**
 * WHAT A MOUSE CLICK ON A FILE OR FOLDER DOES (Jim, 2026-11-24: one click
 * or two, a switch each for files and for folders; a double click always
 * opens at once, and never opens twice). One per window. Pure: the time is
 * handed in.
 */
internal class ClickRules(private val window: Long = WINDOW) {
    enum class Act {
        OPEN,
        /** Chosen, as a first click is where opening takes two: it alone is selected. */
        CHOOSE,
        /** Ticked or unticked, while several are being picked. */
        TOGGLE,
        /** Part of a double click whose first half already did it. */
        NOTHING,
    }

    private var lastKey: String? = null
    private var lastAt = Long.MIN_VALUE / 2
    private var openedKey: String? = null
    private var openedDir = false
    private var openedAt = Long.MIN_VALUE / 2

    /**
     * A click on [key]. [needsTwo]: this kind opens with a double click. [picking]: several are being picked, so one
     * click ticks. After a FOLDER opened, the second half of the double click lands on whatever the new folder shows
     * there: it does nothing, whatever it is on.
     */
    fun click(key: String, isDir: Boolean, needsTwo: Boolean, picking: Boolean, now: Long): Act {
        if (now - openedAt <= window && (openedDir || openedKey == key)) return Act.NOTHING
        val second = lastKey == key && now - lastAt <= window
        lastKey = key; lastAt = now
        val act = when {
            second -> Act.OPEN
            picking -> Act.TOGGLE
            needsTwo -> Act.CHOOSE
            else -> Act.OPEN
        }
        if (act == Act.OPEN) { openedKey = key; openedDir = isDir; openedAt = now; lastKey = null }
        return act
    }

    companion object {
        /** The desktop's usual double click (GNOME's 400 ms). */
        const val WINDOW = 400L
    }
}
