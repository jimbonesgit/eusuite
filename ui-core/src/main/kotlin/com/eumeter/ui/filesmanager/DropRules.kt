package com.eumeter.ui.filesmanager

/**
 * WHAT A DROP DOES (GNOME's Files): things dragged onto a folder — a tile, a
 * row, a crumb, a tab, a place in the side list, or the folder's own empty
 * space. Pure, so the rules are tested without a screen.
 *
 * - From eufiles itself: moved when the folder is on the same drive, copied
 *   to another drive; Ctrl copies, Shift moves, whatever the drive.
 * - From another app: copied (that app still has them); Shift moves.
 * - Never into itself or a folder inside it; a move into the folder they are
 *   already in does nothing (it says so).
 */
object DropRules {
    /** Ctrl and Shift as they were when the drop happened. */
    class Keys(val ctrl: Boolean = false, val shift: Boolean = false)

    /** The answer: move, or copy; [refused] says why nothing happens (then [move] means nothing). */
    data class Act(val move: Boolean, val refused: String? = null)

    fun decide(items: List<Item>, into: Loc, fromEufiles: Boolean, keys: Keys, sameDrive: Boolean): Act {
        if (items.isEmpty()) return Act(false, "Nothing to drop")
        if (items.any { it.isDir && inside(into, it.loc) }) return Act(false, "Not into itself")
        val move = when {
            keys.ctrl -> false
            keys.shift -> true
            fromEufiles -> sameDrive
            else -> false
        }
        if (move && items.all { parentOf(it.loc) == into }) return Act(true, "Already here")
        return Act(move)
    }

    /** [loc] is [dir] itself or somewhere inside it. */
    fun inside(loc: Loc, dir: Loc): Boolean =
        loc.root == dir.root && (loc.path == dir.path || loc.path.startsWith(dir.path.trimEnd('/') + "/"))

    /** The words while a drag is over a folder: "Move here" / "Copy here". */
    fun words(a: Act): String = a.refused ?: if (a.move) "Move here" else "Copy here"
}
