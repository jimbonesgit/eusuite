package com.eumeter.ui.filesmanager

/**
 * HOW LONG OPENING TAKES, measured and not guessed (Jim, 2026-12-21: "opens quite slowly in many cases"): the moments of a
 * start, each said once to whoever listens. Nobody listens unless the program was started to be timed (the computer's
 * `EUFILES_MARKS=<file>`; docs/FILES_ROADMAP.md, "How fast it opens"), and then a mark is one line in that file.
 */
object StartMarks {
    @Volatile var out: ((String) -> Unit)? = null
    private val said = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** [name], the first time only. */
    fun once(name: String) { val o = out ?: return; if (said.add(name)) o(name) }
}
