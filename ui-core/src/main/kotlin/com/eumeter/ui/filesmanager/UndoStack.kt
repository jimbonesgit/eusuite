package com.eumeter.ui.filesmanager

import androidx.compose.runtime.mutableStateListOf

/**
 * UNDO AND REDO (GNOME's Files: Ctrl+Z, Ctrl+Shift+Z). What was done, newest
 * last, and what was undone, ready to be done again. Compose state, so the
 * chips follow it.
 *
 * A step's [Undo.redo] does it again. Most redos are plain (an arrangement
 * stored again): the step goes back on the undo list as it was. A file
 * operation's redo runs the operation again, and the operation registers its
 * own fresh step when it has finished ([Undo.reRegisters]) — a copy made
 * again may land under another name, so the old step's undo would be wrong.
 *
 * Doing something new forgets what was undone; a step done again by a redo
 * does not ([did]'s fromRedo). Undoing a step that can't be redone forgets
 * the redos too: they came after it and may depend on it.
 */
class UndoStack(private val limit: Int = 30) {
    val undos = mutableStateListOf<Undo>()
    val redos = mutableStateListOf<Undo>()

    fun did(u: Undo, fromRedo: Boolean = false) {
        undos += u
        while (undos.size > limit) undos.removeAt(0)
        if (!fromRedo) redos.clear()
    }

    /** Takes the newest step back; null when there is nothing to undo. */
    fun undo(): Undo? {
        val u = undos.removeLastOrNull() ?: return null
        u.run()
        if (u.redo != null) { redos += u; while (redos.size > limit) redos.removeAt(0) } else redos.clear()
        return u
    }

    /** Does the newest undone step again; null when there is nothing to redo. */
    fun redo(): Undo? {
        val r = redos.removeLastOrNull() ?: return null
        r.redo?.invoke()
        if (!r.reRegisters) { undos += r; while (undos.size > limit) undos.removeAt(0) }
        return r
    }

    val canUndo: Boolean get() = undos.isNotEmpty()
    val canRedo: Boolean get() = redos.isNotEmpty()
}
