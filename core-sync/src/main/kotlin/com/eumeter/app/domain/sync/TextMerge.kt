package com.eumeter.app.domain.sync

/**
 * THREE-WAY LINE MERGE for standing notes (Jim: "github has been doing
 * line management for code management across many collaborators excellently
 * for ages") — the same shape as a git merge, on prose.
 *
 * Given the common ancestor and two concurrent versions, most real edits
 * combine themselves:
 *  - lines only ONE side added → kept, in place;
 *  - lines only ONE side deleted → deleted;
 *  - lines only ONE side changed → that change wins;
 *  - the SAME line changed differently on both sides (or changed on one and
 *    deleted on the other) → a genuine conflict, which nothing can decide
 *    for the user; those hunks are marked and the user picks.
 *
 * The conflicting cases are rare in practice, which is the whole point: the
 * user is asked only when their judgement is actually required, instead of
 * being handed two documents and told to reconcile them by hand.
 *
 * Pure Kotlin, no dependencies — same portability constraint as [MergeCore],
 * so phone and desktop merge identically.
 */
object TextMerge {

    /** Conflict markers, deliberately git's own — instantly recognisable,
     *  and safe in prose because a real line is vanishingly unlikely to
     *  start with seven identical angle brackets. */
    const val MINE_START = "<<<<<<< yours"
    const val SEPARATOR = "======="
    const val THEIRS_END = ">>>>>>> theirs"

    data class Result(
        val merged: String,
        /** How many hunks needed a human. Zero = fully automatic. */
        val conflicts: Int,
    ) {
        val clean: Boolean get() = conflicts == 0
    }

    /**
     * Merges [mine] and [theirs] against their common ancestor [base].
     * Line-based, like git: whole lines are the unit of change.
     */
    fun merge(base: String, mine: String, theirs: String): Result {
        // An EMPTY document has NO lines — but "".lines() is [""], one
        // empty line. That single phantom line is a real bug, not a
        // technicality: when a period resets, the note starts blank, so
        // both sides "changed line 0" simply by writing anything at all.
        // Two people each ADDING their first line then collided over a
        // line neither of them wrote, and the merge reported a conflict
        // where there was nothing to disagree about.
        //
        // Treating blank as zero lines makes every such edit a pure
        // insertion, which is what it actually is.
        fun linesOf(s: String): List<String> =
            if (s.isEmpty()) emptyList() else s.lines()

        val b = linesOf(base)
        val m = linesOf(mine)
        val t = linesOf(theirs)

        val mineOps = diff(b, m)
        val theirOps = diff(b, t)

        val out = mutableListOf<String>()
        var conflicts = 0
        var i = 0 // index into base

        // Insertions that belong BEFORE base line i, from either side.
        fun emitInsertions(at: Int) {
            val mineAdds = mineOps.insertionsAt[at].orEmpty()
            val theirAdds = theirOps.insertionsAt[at].orEmpty()
            when {
                mineAdds.isEmpty() -> out += theirAdds
                theirAdds.isEmpty() -> out += mineAdds
                // Both added at the same point. Identical additions are one
                // edit made twice — keep a single copy rather than doubling
                // it, which is what a naive union would do.
                mineAdds == theirAdds -> out += mineAdds
                else -> {
                    // Different additions at the same spot: keep BOTH rather
                    // than calling it a conflict. Nothing is lost and nothing
                    // contradicts — this is the "we each wrote a new line"
                    // case, which should never stop the user.
                    out += mineAdds
                    out += theirAdds
                }
            }
        }

        while (i < b.size) {
            emitInsertions(i)
            val mineChange = mineOps.changeAt[i]
            val theirChange = theirOps.changeAt[i]
            val line = b[i]
            when {
                // Untouched by both.
                mineChange == null && theirChange == null -> out += line
                // Only one side touched it — that side wins outright.
                theirChange == null -> mineChange!!.replacement?.let { out += it }
                mineChange == null -> theirChange.replacement?.let { out += it }
                // Both touched it the same way — agreement, not conflict.
                mineChange.replacement == theirChange.replacement ->
                    mineChange.replacement?.let { out += it }
                // Both touched it differently: the user must decide.
                else -> {
                    conflicts++
                    out += MINE_START
                    mineChange.replacement?.let { out += it }
                    out += SEPARATOR
                    theirChange.replacement?.let { out += it }
                    out += THEIRS_END
                }
            }
            i++
        }
        emitInsertions(b.size) // trailing additions
        return Result(out.joinToString("\n"), conflicts)
    }

    /** A base line was either deleted (`replacement == null`) or rewritten. */
    private data class Change(val replacement: String?)

    private class Ops(
        /** base index → lines inserted immediately before it. */
        val insertionsAt: Map<Int, List<String>>,
        /** base index → what happened to that line, when it was touched. */
        val changeAt: Map<Int, Change>,
    )

    /**
     * Diffs base against one side, expressed relative to BASE positions so
     * two independent diffs can be replayed together. Built on a longest
     * common subsequence, the same foundation git uses.
     */
    private fun diff(base: List<String>, side: List<String>): Ops {
        val lcs = lcsPairs(base, side)
        val insertions = mutableMapOf<Int, MutableList<String>>()
        val changes = mutableMapOf<Int, Change>()
        var bi = 0
        var si = 0
        for ((mb, ms) in lcs + (base.size to side.size)) {
            // Lines between the last match and this one: base-side ones were
            // removed, side-ones were added. Pair them up positionally so a
            // rewritten line reads as a change, not delete+add.
            val removed = (bi until mb).toList()
            val added = (si until ms).map { side[it] }
            removed.forEachIndexed { k, baseIdx ->
                changes[baseIdx] = Change(added.getOrNull(k))
            }
            if (added.size > removed.size) {
                // Genuinely new lines, anchored to this base position.
                insertions.getOrPut(mb) { mutableListOf() }
                    .addAll(added.drop(removed.size))
            }
            bi = mb + 1
            si = ms + 1
        }
        return Ops(insertions, changes)
    }

    /** Longest common subsequence as (baseIndex, sideIndex) match pairs. */
    private fun lcsPairs(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        // Classic DP table. Standing notes are documents, not repositories —
        // sizes here are lines of prose, so the quadratic table is fine.
        val n = a.size
        val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val out = mutableListOf<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { out += i to j; i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }
}
