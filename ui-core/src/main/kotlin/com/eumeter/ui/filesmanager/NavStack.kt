package com.eumeter.ui.filesmanager

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * BACK, ONE RULE (Jim, 2026-11-17: "back button sometimes doesn't take to
 * the prior screen").
 *
 *   Back undoes the last navigation step. In order: it closes what lies over
 *   the screen (a sheet, a typed path), then leaves selection, then leaves
 *   search, then goes to the PREVIOUS SCREEN IN THE VISIT HISTORY — and only
 *   at the first screen does it leave the app.
 *
 *   With more than one tab open, Back at a tab's first screen CLOSES THAT
 *   TAB and returns to the one before it; only the last tab left leaves the
 *   app (Jim, 2026-11-17: this is wanted). Pinned in NavStackTest.
 *
 *   The arrow in a folder's bar goes UP, to the parent folder (from a top
 *   folder, to Home). Everywhere else the bar's arrow is Back.
 *
 * Every move between screens is a step on this stack — opening a folder,
 * going up, a crumb, Home — so Back always has exactly one answer: the
 * screen that was showing before. Nothing replaces the top of the stack
 * behind the person's back (that was the bug: a tracked folder's
 * sub-folders, the crumbs and the copy/move chooser all swapped the top
 * screen, so Back skipped everything visited in between).
 */
internal open class NavStack<T>(start: List<T>) {
    init { require(start.isNotEmpty()) { "a stack starts somewhere" } }

    var stack by mutableStateOf(start); private set
    /** What Back left behind, nearest first (Forward, on the desktop). */
    var ahead by mutableStateOf(emptyList<T>()); private set

    val top: T get() = stack.last()
    val canBack: Boolean get() = stack.size > 1

    /** A step to [s]. Going where you already are is not a step. */
    fun go(s: T) {
        if (stack.last() == s) return
        forget(s)
        stack = (stack + s).takeLast(MAX)
        ahead = emptyList()
    }

    /** Back: the screen that was showing before this one. False at the first screen. */
    fun back(): Boolean {
        if (stack.size < 2) return false
        ahead = listOf(stack.last()) + ahead
        stack = stack.dropLast(1)
        return true
    }

    fun forward() { ahead.firstOrNull()?.let { stack = stack + it; ahead = ahead.drop(1) } }

    /**
     * The bar's arrow in a folder: to [parent]. When the parent is the
     * screen you came from, that is the same as Back (so walking down and
     * up a tree doesn't pile up history); otherwise it is a step like any
     * other, and Back returns to the folder you went up from.
     */
    fun up(parent: T) { if (stack.size > 1 && stack[stack.size - 2] == parent) back() else go(parent) }

    /**
     * Finished with the screens on top that [done] matches (a chooser, with
     * every folder walked inside it): they leave the history altogether —
     * neither Back nor Forward returns to a finished chooser.
     */
    fun finish(done: (T) -> Boolean) {
        val keep = stack.dropLastWhile(done)
        if (keep.size == stack.size) return
        stack = keep.ifEmpty { stack.take(1) }
        ahead = emptyList()
    }

    /** Called when [s] is entered afresh (not returned to): a place for subclasses to drop what they remembered of it. */
    protected open fun forget(s: T) {}

    private companion object { const val MAX = 200 }
}

/** What Back does next, by the rule above. */
internal enum class BackStep { CLOSE_OVERLAY, LEAVE_SELECTION, LEAVE_SEARCH, PREVIOUS_SCREEN, CLOSE_TAB, LEAVE_APP }

/**
 * The rule as one function. [overlay]: something lies over the screen (a
 * typed-path field, an open panel); [selecting]: things are selected;
 * [searching]: the search is open; [canPop]: there is an earlier screen in
 * this tab's history; [extraTab]: this tab is not the only one.
 */
internal fun backStep(overlay: Boolean = false, selecting: Boolean = false, searching: Boolean = false, canPop: Boolean = false, extraTab: Boolean = false): BackStep = when {
    overlay -> BackStep.CLOSE_OVERLAY
    selecting -> BackStep.LEAVE_SELECTION
    searching -> BackStep.LEAVE_SEARCH
    canPop -> BackStep.PREVIOUS_SCREEN
    extraTab -> BackStep.CLOSE_TAB
    else -> BackStep.LEAVE_APP
}

/** Back steps a screen settles itself, before the app's history is touched. */
internal val BackStep.isLocal: Boolean get() = this == BackStep.CLOSE_OVERLAY || this == BackStep.LEAVE_SELECTION || this == BackStep.LEAVE_SEARCH
