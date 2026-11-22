package com.eumeter.eumessages

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * DELETE, WITH A WAY BACK (docs/USABILITY_2026-11-21.md U94). A deleted
 * conversation goes from the list at once and the family's chip says so
 * with Undo; what eumessages kept of it is only removed when the chip's
 * time is up. Undo before that and nothing was ever touched (its pictures
 * and its face included, which a delete-then-restore could not bring back).
 *
 * If the app is closed inside those seconds the conversation is still
 * there at the next start: the safe way round for something that cannot be
 * got back.
 */
object Deleting {
    private val _hidden = MutableStateFlow<Set<Long>>(emptySet())
    /** Conversations deleted and still within their Undo: every list leaves them out. */
    val hidden: StateFlow<Set<Long>> = _hidden
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Call on the main thread (a button's click). */
    fun delete(store: Store, chips: com.eumeter.look.EuChips, convs: List<Conv>) {
        if (convs.isEmpty()) return
        val ids = convs.mapTo(HashSet()) { it.id }
        var undone = false
        _hidden.value = _hidden.value + ids
        chips.offer(words(convs.map { it.title })) { undone = true; _hidden.value = _hidden.value - ids }
        main.postDelayed({
            if (!undone) Thread {
                runCatching { ids.forEach(store::deleteConv) }
                _hidden.value = _hidden.value - ids
            }.start()
        }, HeldReads.HOLD_MS + 400)      // the chip's own life (EuChipHost in MainActivity), and a moment
    }

    /** The chip's words: the one conversation by name, several by their number. */
    fun words(titles: List<String>): String = if (titles.size == 1) "Deleted “${titles[0]}”" else "Deleted ${titles.size} conversations"
}
