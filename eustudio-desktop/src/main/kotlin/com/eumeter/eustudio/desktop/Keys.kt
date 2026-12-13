package com.eumeter.eustudio.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** The computer's keys as a piano: the home row is the white keys from C, the row above it the black ones. */
private val PIANO = mapOf(
    Key.A to 0, Key.W to 1, Key.S to 2, Key.E to 3, Key.D to 4, Key.F to 5, Key.T to 6, Key.G to 7,
    Key.Y to 8, Key.H to 9, Key.U to 10, Key.J to 11, Key.K to 12, Key.O to 13, Key.L to 14,
)

/** Keys that are down, and the note each one started (the octave may change while it is held). */
private val keysDown = HashMap<Key, Int>()

/**
 * THE KEYS OF THE WINDOW, wherever the pointer is, unless a text field has
 * them ([Studio.typing]). With Ctrl: undo, redo, and on the note grid choose
 * all, copy, cut, paste. Without: the piano, the transport, Delete, Escape.
 * Says whether the key was taken (one that was not goes on to whatever has
 * the keys: a selected text still copies with Ctrl+C when no note is chosen).
 */
fun studioKeys(s: Studio, e: KeyEvent): Boolean {
    if (s.project == null || s.typing) return false
    if (e.isCtrlPressed || e.isMetaPressed) {
        if (e.type != KeyEventType.KeyDown) return false
        when (e.key) {
            Key.Z -> if (e.isShiftPressed) s.redo() else s.undo()
            Key.Y -> s.redo()
            Key.A -> if (s.notesShown && s.pattern != null) s.chooseAll() else return false
            Key.C -> if (s.notesShown && s.chosen.isNotEmpty()) s.copyChosen() else return false
            Key.X -> if (s.notesShown && s.chosen.isNotEmpty()) s.cutChosen() else return false
            Key.V -> if (s.notesShown && s.clip != null && s.pattern != null) s.paste() else return false
            else -> return false
        }
        return true
    }
    PIANO[e.key]?.let { step ->
        if (e.type == KeyEventType.KeyDown) {
            // a held key repeats: only its first press is a note
            if (e.key !in keysDown) { val pitch = (s.octave + 1) * 12 + step; keysDown[e.key] = pitch; s.noteOn(pitch) }
        } else if (e.type == KeyEventType.KeyUp) keysDown.remove(e.key)?.let { s.noteOff(it) }
        return true
    }
    if (e.type != KeyEventType.KeyDown) return false
    when (e.key) {
        Key.Spacebar -> s.togglePlay()
        Key.Z -> s.octave = maxOf(0, s.octave - 1)
        Key.X -> s.octave = minOf(8, s.octave + 1)
        // the chosen notes first; with none, the block or the recording chosen on the timeline
        Key.Delete, Key.Backspace -> if (s.notesShown && s.chosen.isNotEmpty()) s.deleteChosen()
            else s.placed?.let { s.removePlacement(it) } ?: s.clipChosen?.let { s.removeClip(it) } ?: return false
        Key.Escape -> if (s.chosen.isNotEmpty()) s.clearChosen() else return false
        else -> return false
    }
    return true
}
