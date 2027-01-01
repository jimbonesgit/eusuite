package com.fsck.k9.mail

/**
 * eumail (layer file; docs/EUMAIL.md §30): how long this thread waits for a mail server that says nothing. Upstream waits 30
 * seconds for each of a server's addresses in turn and 60 for every word of it, which a phone on a moving network
 * pays again and again; a person who searches or has tapped a mail does not wait that long.
 */
object EumailPatience {
    private val ms = ThreadLocal<Int>()

    fun <T> of(wait: Int, work: () -> T): T {
        val had = ms.get()
        ms.set(wait)
        try { return work() } finally { if (had == null) ms.remove() else ms.set(had) }
    }

    /** The silence allowed on a line: this thread's, or [usual]. */
    @JvmStatic fun silence(usual: Int): Int = ms.get() ?: usual

    private val cuts = ThreadLocal<MutableCollection<() -> Unit>>()

    /** The lines [work] uses on this thread are in [these] while it uses them, to be cut by who no longer wants the answer. */
    fun <T> cutBy(these: MutableCollection<() -> Unit>, work: () -> T): T {
        cuts.set(these)
        try { return work() } finally { cuts.remove() }
    }

    fun <T> line(cut: () -> Unit, work: () -> T): T {
        val these = cuts.get() ?: return work()
        these += cut
        try { return work() } finally { these -= cut }
    }

    /** To reach one address of a server that has [more] to try after it, of [all]: a dead one is left quickly. */
    @JvmStatic fun reach(more: Int, all: Int): Int = if (more > 0) maxOf(1_000, 8_000 / all) else 10_000
}
