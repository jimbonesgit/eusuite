package com.eumeter.keys.desktop

/**
 * A WAIT THAT NEVER CAME TRUE SAYS WHERE EVERYTHING STOOD (2026-12-23). The tests here wait for the model with a limit;
 * when one ran out, all that was left was "never: open again", and whether the work was still running, was waiting on
 * something or had ended without doing it could only be guessed. [stuck] gives the wait's own words back, and writes
 * every thread of the test's process, with what it was doing, beside the test's output in the report.
 */
internal fun stuck(words: String): String {
    val all = Thread.getAllStackTraces().entries.sortedBy { it.key.name }
        // (the JVM's own housekeeping says nothing about a test)
        .filter { (t, at) -> at.isNotEmpty() && t.name !in setOf("Reference Handler", "Finalizer", "Signal Dispatcher", "Common-Cleaner") }
        .joinToString("\n") { (t, at) -> "\"${t.name}\" ${t.state}${if (t === Thread.currentThread()) " (the waiting test)" else ""}\n" + at.take(40).joinToString("\n") { "    at $it" } }
    System.err.println("---- $words: every thread as it stood ----\n$all\n---- end of threads ----")
    return "$words (every thread as it stood is in this test's error output)"
}
