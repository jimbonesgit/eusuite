package com.eumeter.desk

/**
 * WHEN A LENT TAB WEARS THE ORB (docs/SHARED_TABS.md §16, `badge`): the owner's own signal of something new, told
 * to its host only for what came while the tab was lent.
 *
 * The app says [next] whenever its signal may have changed: [newest] is the newest thing that wants a look (the
 * newest unread message's time, the time an alarm rang), null when nothing does any more. Answer: true = raise the
 * orb, false = take it down, null = say nothing.
 *
 *  - What was there before the tab was lent is never news (nothing the person had at home raises it later).
 *  - Lent: only a thing NEWER than every one already known raises it; once said it is never said again, so the
 *    orb the host took down when the person chose the tab does not come back for the same thing.
 *  - Nothing left (all read): the orb comes down, if it was raised.
 */
class TabNews {
    private var known: Long? = null
    private var on = false

    @Synchronized
    fun next(newest: Long?, lent: Boolean): Boolean? {
        if (!lent) { if (newest != null) known = maxOf(known ?: newest, newest); on = false; return null }
        if (newest == null) return if (on) { on = false; false } else null
        val k = known
        if (k != null && newest <= k) return null
        known = newest
        on = true
        return true
    }
}
