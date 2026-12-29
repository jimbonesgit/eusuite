// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.strip

/**
 * Undo and Redo keep the strip as it is (Jim, 2026-12-27: "undo/redo presses should keep taskbar open until
 * something else used").
 *
 * HeliBoard closes the open toolbar as soon as there are words to suggest, and an undo changes the text, so the
 * words came back and the toolbar went after the first press: the second undo had to open it again. From a press
 * of Undo or Redo the strip is HELD: neither opened nor closed by the keyboard itself, so several presses are
 * several presses in one place (a pinned Undo beside the words stays where it is as well). The hold ends with
 * the next thing the person does: any other key (a letter, another toolbar key), text, a swipe, a word picked,
 * the arrow that opens and closes the toolbar, another field, the keyboard going away, or the caret moved by a
 * finger in the text (a move that comes later than an undo's own answer can, [OWN_MS]).
 *
 * Only the rule lives here, with no Android in it (EuToolbarHoldTest). Who tells it what: edits_strip.py.
 * Everything is called on the keyboard's one thread.
 */
object EuToolbarHold {
    /** A caret move this long after the press is the person's, not the undo's own. */
    const val OWN_MS = 1200L

    private var held = false
    private var at = 0L

    /** A key was pressed, on the keys or on the strip: [code] is HeliBoard's, [undo] and [redo] its two codes. */
    @JvmStatic fun key(code: Int, undo: Int, redo: Int, now: Long) {
        held = code == undo || code == redo
        at = now
    }

    /** Something else was used. */
    @JvmStatic fun other() { held = false }

    /** The caret or the selection moved in the field. */
    @JvmStatic fun moved(now: Long) { if (held && (now - at > OWN_MS || now < at)) held = false }

    /** May the keyboard itself open or close the toolbar now? Not while held. */
    @JvmStatic fun holds(): Boolean = held
}
