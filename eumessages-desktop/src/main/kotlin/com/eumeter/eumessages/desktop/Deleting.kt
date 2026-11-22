package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.HeldReads
import com.eumeter.look.EuChips
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * DELETE, WITH A WAY BACK (docs/USABILITY_2026-11-21.md U94: delete had no
 * undo). A deleted conversation leaves every list at once and the family's
 * chip says "Deleted Ada | Undo" for as long as any chip stays
 * ([HeldReads.HOLD_MS], the window's chip life). Undo puts it back whole —
 * the store kept it aside ([Store.deleteConv]). When the chip's time has
 * passed the delete is final ([Store.purgeConv]); one still aside when
 * eumessages ends is final at the next start ([Store.resume]).
 */
internal object Deleting {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** After the chip has gone, before the delete is final: an Undo pressed in the chip's last instant still lands. */
    const val GRACE_MS = 1_500L

    /** What the chip says. */
    fun words(convs: List<Conv>): String = if (convs.size == 1) "Deleted ${convs[0].title}" else "Deleted ${convs.size} conversations"

    /**
     * Deletes [convs] and offers Undo on [chips] for [holdMs]. [restored] is told each conversation that came
     * back, by its id (the screen may open it again).
     */
    fun delete(store: Store, chips: EuChips, convs: List<Conv>, holdMs: Long = HeldReads.HOLD_MS, graceMs: Long = GRACE_MS, restored: (Long) -> Unit = {}) {
        if (convs.isEmpty()) return
        val ids = convs.map { it.id }
        for (id in ids) store.deleteConv(id)
        // 0 = waiting, 1 = undone, 2 = final: whichever comes first is the one that happens
        val state = AtomicInteger(0)
        chips.offer(words(convs)) {
            if (state.compareAndSet(0, 1)) scope.launch {
                val back = ids.mapNotNull { store.restoreConv(it) }
                back.forEach(restored)
                if (back.size < ids.size) chips.say("Could not bring ${if (ids.size == 1) "it" else "all of them"} back: the delete was already final.")
            } else chips.say("Too late to undo: the delete is final.")
        }
        scope.launch {
            delay(holdMs + graceMs)
            if (state.compareAndSet(0, 2)) ids.forEach(store::purgeConv)
        }
    }
}
