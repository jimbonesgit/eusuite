package com.eumeter.app.domain.sync

/**
 * WHY A ROW WAS NOT TAKEN, and what that means for the journal's read marks
 * (Jim, 2026-12-13: "sensible reasoning"). Two kinds, told apart by what
 * the reason depends on:
 *
 *  - the ROW: it cannot be read (a field missing, a kind this version does
 *    not know, a value of the wrong type, a clash the database refuses).
 *    Reading it again gives the same answer, so it is PERMANENT: said, and
 *    the marks move on. One bad row must never hold a journal for good.
 *  - the MOMENT: something it belongs to is not here yet ("unresolved"), the
 *    database was busy or full, the disk failed, the work was cancelled.
 *    Reading it again can succeed, so it is PASSING: the marks stay where
 *    they were and the next run reads those lines again.
 *
 * Before, only "unresolved" held the marks: a row lost to a full disk was
 * never read from the journal again (only a snapshot brought it), while an
 * unresolved one held the marks with no end. Holding is now bounded
 * ([HOLD_LIMIT] runs running): after that the marks move on, the row is left
 * to the snapshot (the writer's data.json holds every row its journal ever
 * did), and the run says so.
 *
 * Pure Kotlin: the database's exceptions are known here by name only.
 */
object IngestSkips {

    /** Appended to a skip's words when its reason is a passing one. */
    const val PASSING_MARK = " (will be tried again)"

    /** Runs in a row the marks may be held for passing reasons before they move on regardless. */
    const val HOLD_LIMIT = 8

    private val PASSING_NAMES = listOf(
        "SQLiteFull", "SQLiteDiskIO", "SQLiteDatabaseLocked", "SQLiteTableLocked", "SQLiteCantOpen",
        "SQLiteOutOfMemory", "SQLiteDatabaseCorrupt", "SQLiteReadOnlyDatabase", "SQLiteAbort", "SQLiteAccessPerm",
        "CancellationException", "InterruptedException", "TimeoutException",
    )

    /** True when the failure depends on the moment, not on the row. */
    fun passing(t: Throwable): Boolean {
        if (t.message?.contains("unresolved") == true) return true
        if (t is java.io.IOException || t is OutOfMemoryError || t is InterruptedException) return true
        var c: Class<*>? = t.javaClass
        while (c != null) {
            val n = c.simpleName
            if (PASSING_NAMES.any { n.startsWith(it) }) return true
            c = c.superclass
        }
        return false
    }

    /** The words kept for a skipped row: [what] it was, why, and whether it will be tried again. */
    fun say(what: String, t: Throwable): String =
        "$what: ${t.message}" + if (passing(t) && t.message?.contains("unresolved") != true) PASSING_MARK else ""

    /** True when a skip's words ([say]) name a passing reason. */
    fun isPassing(words: String): Boolean = "unresolved" in words || words.endsWith(PASSING_MARK)

    /** What to do with the read marks after a run. */
    data class Marks(
        /** Save the marks reached (true) or leave them where they were, to read those lines again (false). */
        val advance: Boolean,
        /** Runs the marks have now been held in a row; kept for the next run. */
        val heldRuns: Int,
        /** True when the marks move on although rows were held back: said in the sync history. */
        val gaveUp: Boolean,
    )

    /**
     * [skipped]: the run's skips ([say]); [heldRuns]: how many runs in a row
     * the marks were already held. A run with nothing passing moves the marks
     * and forgets the count.
     */
    fun marks(skipped: List<String>, heldRuns: Int): Marks {
        if (skipped.none(::isPassing)) return Marks(advance = true, heldRuns = 0, gaveUp = false)
        return if (heldRuns + 1 >= HOLD_LIMIT) Marks(advance = true, heldRuns = 0, gaveUp = true)
        else Marks(advance = false, heldRuns = heldRuns + 1, gaveUp = false)
    }
}
