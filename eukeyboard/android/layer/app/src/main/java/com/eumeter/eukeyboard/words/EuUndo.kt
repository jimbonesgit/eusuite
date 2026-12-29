// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.res.Resources
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * TAKING BACK A PRESS THAT KEEPS OR FORGETS (Jim, 2026-12-25: "the new word add to dictionary needs an undo for
 * misclicks on it"). One way for all of them: whoever keeps, forgets or brings something in at one touch says here
 * what was done and how it is taken back, and the place it was pressed in shows that one line with Undo:
 *  - on the strip above the keys ([EuStrip]), until the next key, or [STRIP_MS] at most;
 *  - on a settings page ([UndoBar], at its foot), until the next such press or until the page is left.
 * Only the newest press can be taken back, once. [Act.undo] puts back exactly what stood before the press: the words'
 * and the mistakes' files know how ([WordStore.back], [MistakeStore.back]).
 */
object EuUndo {
    enum class Place { STRIP, PAGE }

    /** What was done, in words ([said]), and how it is taken back; [undo] null: only said (what an Undo did). */
    class Act(val said: (Resources) -> String, val undo: (() -> Unit)?) {
        internal val at = SystemClock.elapsedRealtime()
        /** What the place itself does once it is taken back (the strip: the caret goes back into the word). */
        @Volatile internal var after: (() -> Unit)? = null
    }

    const val STRIP_MS = 8_000L

    @Volatile private var strip: Act? = null
    /** Read by the page's bar, which draws itself again when it changes. */
    var page: Act? by mutableStateOf(null)
        private set

    fun did(place: Place, act: Act) { if (place == Place.STRIP) strip = act else page = act }

    /** What the strip says now, or null: nothing was done there, it was taken back, or its time is up. */
    @JvmStatic fun onStrip(): Act? = strip?.takeIf { SystemClock.elapsedRealtime() - it.at < STRIP_MS }

    /** A key was pressed or a swipe begun: typing goes on, and the strip's line goes (Jim, 2026-12-28). What was done stands. */
    @JvmStatic fun typingWentOn() { if (strip != null) { strip = null; EuStrip.drop() } }

    /** Undo was pressed. Only the act that is still shown is taken back, and only once. */
    fun press(act: Act) {
        when { strip === act -> strip = null; page === act -> page = null; else -> return }
        act.undo?.invoke()
        act.after?.invoke()
    }

    /** The page is left: what was done on it stands. */
    fun leavePage() { page = null }
}
