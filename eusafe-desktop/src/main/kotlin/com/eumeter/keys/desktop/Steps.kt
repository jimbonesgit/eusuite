package com.eumeter.keys.desktop

/**
 * WHAT EUSAFE DID, IN ORDER, FROM ITS START TO AN OPEN VAULT (2026-12-26, docs/EUSAFE.md §14.56): the names of a few steps
 * and when each was reached, kept in memory, and written to its error output where EUSAFE_STEPS is set (eushell's
 * `boxspeed` play). Names from this file and times, nothing else: never what is typed, how long it is, or anything of a vault.
 * The tests hold the ORDER, which a busy machine does not change: nothing that could wait stands before the unlock box.
 */
internal object Steps {
    private val said = java.util.Collections.synchronizedList(ArrayList<Pair<String, Long>>())
    private val loud = System.getenv("EUSAFE_STEPS") != null

    fun at(what: String, whenMs: Long = System.currentTimeMillis()) {
        if (said.size < 200) said += what to whenMs
        if (loud) System.err.println("step $whenMs $what")
    }
    /** Only the first time in this run. */
    fun once(what: String) { if (said.none { it.first == what }) at(what) }
    val order: List<String> get() = synchronized(said) { said.map { it.first } }
    fun clear() = said.clear()

    /** The process itself was started then, by the kernel's own word (to ten milliseconds). */
    fun started() { if (loud) runCatching { ProcessHandle.current().info().startInstant().ifPresent { at("process started", it.toEpochMilli()) } } }
}
