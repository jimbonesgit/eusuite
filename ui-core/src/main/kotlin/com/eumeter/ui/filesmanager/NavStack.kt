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
     * A CRUMB (2026-11-21): back to [s] when it is in this history — the screens above it
     * go, as that many Backs would, so walking down a tree and tapping a crumb never piles
     * up history — otherwise a step to it. Back then answers by the history as always.
     */
    fun upTo(s: T) {
        val i = stack.lastIndexOf(s)
        if (i < 0) { go(s); return }
        if (i == stack.lastIndex) return
        // nearest first, as that many Backs would leave them (it was reversed: Forward skipped to the deepest)
        ahead = stack.subList(i + 1, stack.size).toList() + ahead
        stack = stack.take(i + 1)
    }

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

/**
 * WHAT THE SCREEN ON TOP HAS TO PUT AWAY, told to the app's ONE back handler
 * (2026-11-21). Back used to be six handlers — the app's, the drawer's, and one
 * in each screen — whose priority was the order they happened to compose in.
 * Now a screen only says what it holds ([ScreenBack]); [FilesManager] owns
 * the single handler and runs the chain ([backStep]) over it. One per pane.
 */
internal class BackLayer {
    /** The local step the screen on top would take (overlay, selection, search), or null. */
    var step by mutableStateOf<BackStep?>(null)
    /** Does it. Set with [step]. */
    var act: () -> Unit = {}
    /** Who set it: a screen leaving clears only what it set itself. */
    internal var owner: Any? = null
}

internal val LocalBackLayer = androidx.compose.runtime.staticCompositionLocalOf<BackLayer?> { null }

/**
 * A screen's part of Back: while [active] and [step] is one of its own ([isLocal]),
 * Back runs [onBack]; otherwise the app's chain goes on to the history.
 */
@androidx.compose.runtime.Composable
internal fun ScreenBack(step: BackStep?, active: Boolean = true, onBack: () -> Unit) {
    val layer = LocalBackLayer.current ?: return
    val me = androidx.compose.runtime.remember { Any() }
    val act by androidx.compose.runtime.rememberUpdatedState(onBack)
    val mine = step?.takeIf { active && it.isLocal }
    androidx.compose.runtime.SideEffect {
        if (mine != null) { layer.step = mine; layer.act = { act() }; layer.owner = me }
        else if (layer.owner === me) { layer.step = null; layer.owner = null }
    }
    androidx.compose.runtime.DisposableEffect(layer) { onDispose { if (layer.owner === me) { layer.step = null; layer.owner = null } } }
}

/** One crumb of a place's path: eufiles' top, the folded part above a jump's landing, or a place. */
internal sealed interface Crumb<out T> {
    data object Top : Crumb<Nothing>
    data object More : Crumb<Nothing>
    data class At<T>(val name: String, val place: T) : Crumb<T>
}

/**
 * THE PATH, FROM WHERE YOU LANDED (Jim, 2026-11-21: "i go from hamburger menu to
 * like pictures, but then the 'up' button i cant even get back to home/top without
 * going through multiple sublevels i never previously went through"). [full] is the
 * whole path, root first; [anchor] where a jump landed (the drawer's Pictures). The
 * crumbs start with eufiles' top, then — when the anchor is below the root and the
 * whole path isn't asked for ([expanded]) — one "…" for what lies above the anchor,
 * then the anchor down to here.
 */
internal fun <T> anchoredCrumbs(full: List<Pair<String, T>>, anchor: T?, expanded: Boolean): List<Crumb<T>> {
    val at = if (anchor == null || expanded) -1 else full.indexOfFirst { it.second == anchor }
    val shown = if (at > 0) full.drop(at) else full
    return listOf<Crumb<T>>(Crumb.Top) + (if (at > 0) listOf(Crumb.More) else emptyList()) + shown.map { Crumb.At(it.first, it.second) }
}
