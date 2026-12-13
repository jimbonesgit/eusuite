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
 * The comparison is exposed as [hunks] as well as [merge], so the picker a
 * person sees when a hunk does need them ([TextPieces.threeWay]) is built
 * from EXACTLY the same reading of the three texts as the automatic merge:
 * what one side added, what one side removed, what both agree on, and the
 * few lines that were changed two ways. Two code paths reading the same
 * documents differently is how "only on this device" got printed over a
 * deletion (2026-09-21).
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

    /** Which of the two concurrent versions did something. */
    enum class Who { MINE, THEIRS }

    /**
     * One region of the three-way comparison, in document order. Every line
     * of both versions lands in exactly one hunk, so a reader can be shown
     * the whole document with each region labelled by what happened to it.
     */
    sealed class Hunk {
        /** Lines both versions have — untouched, or changed the same way. */
        data class Same(val lines: List<String>) : Hunk()

        /** Lines [by] added (including the new text of a line it rewrote). */
        data class Added(val by: Who, val lines: List<String>) : Hunk()

        /** Base lines [by] removed (or rewrote away) while the other side
         *  left them alone. The other version still holds these lines. */
        data class Removed(val by: Who, val lines: List<String>) : Hunk()

        /** The same base lines changed two different ways. Either side's
         *  list is empty when that side deleted the lines outright. */
        data class Conflict(
            val base: List<String>,
            val mine: List<String>,
            val theirs: List<String>,
        ) : Hunk()
    }

    /**
     * Merges [mine] and [theirs] against their common ancestor [base].
     * Line-based, like git: whole lines are the unit of change.
     */
    fun merge(base: String, mine: String, theirs: String): Result {
        val out = mutableListOf<String>()
        var conflicts = 0
        for (h in hunks(base, mine, theirs)) {
            when (h) {
                is Hunk.Same -> out += h.lines
                is Hunk.Added -> out += h.lines
                is Hunk.Removed -> Unit
                is Hunk.Conflict -> {
                    conflicts++
                    out += MINE_START
                    out += h.mine
                    out += SEPARATOR
                    out += h.theirs
                    out += THEIRS_END
                }
            }
        }
        return Result(out.joinToString("\n"), conflicts)
    }

    /**
     * The three texts read side by side, as labelled regions. [merge] is
     * this with the removals dropped and the conflicts marked; a picker is
     * this with a tick box on every region that is not [Hunk.Same].
     */
    fun hunks(base: String, mine: String, theirs: String): List<Hunk> {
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

        val out = mutableListOf<Hunk>()
        // Adjacent regions of the same kind read as one block — a deleted
        // paragraph is one decision, not one per line.
        fun add(h: Hunk) {
            val last = out.lastOrNull()
            val joined: Hunk? = when {
                h is Hunk.Same && last is Hunk.Same -> Hunk.Same(last.lines + h.lines)
                h is Hunk.Added && last is Hunk.Added && last.by == h.by ->
                    Hunk.Added(h.by, last.lines + h.lines)
                h is Hunk.Removed && last is Hunk.Removed && last.by == h.by ->
                    Hunk.Removed(h.by, last.lines + h.lines)
                h is Hunk.Conflict && last is Hunk.Conflict ->
                    Hunk.Conflict(last.base + h.base, last.mine + h.mine, last.theirs + h.theirs)
                else -> null
            }
            if (joined != null) { out[out.lastIndex] = joined; return }
            // A rewritten paragraph arrives as removed, added, removed,
            // added… one line at a time. Fold each further removal into the
            // block's removal and each addition into its addition, so the
            // reader sees "these lines went, these came" — two blocks, not
            // a zip of twenty.
            val before = out.getOrNull(out.size - 2)
            if (h is Hunk.Removed && last is Hunk.Added && last.by == h.by &&
                before is Hunk.Removed && before.by == h.by
            ) {
                out[out.size - 2] = Hunk.Removed(h.by, before.lines + h.lines)
                return
            }
            out += h
        }

        // Insertions that belong BEFORE base line i, from either side.
        fun emitInsertions(at: Int) {
            val mineAdds = mineOps.insertionsAt[at].orEmpty()
            val theirAdds = theirOps.insertionsAt[at].orEmpty()
            when {
                mineAdds.isEmpty() && theirAdds.isEmpty() -> Unit
                mineAdds.isEmpty() -> add(Hunk.Added(Who.THEIRS, theirAdds))
                theirAdds.isEmpty() -> add(Hunk.Added(Who.MINE, mineAdds))
                // Both added at the same point. Identical additions are one
                // edit made twice — keep a single copy rather than doubling
                // it, which is what a naive union would do.
                mineAdds == theirAdds -> add(Hunk.Same(mineAdds))
                else -> {
                    // Different additions at the same spot: keep BOTH rather
                    // than calling it a conflict. Nothing is lost and nothing
                    // contradicts — this is the "we each wrote a new line"
                    // case, which should never stop the user.
                    add(Hunk.Added(Who.MINE, mineAdds))
                    add(Hunk.Added(Who.THEIRS, theirAdds))
                }
            }
        }

        var i = 0 // index into base
        while (i < b.size) {
            emitInsertions(i)
            val mineChange = mineOps.changeAt[i]
            val theirChange = theirOps.changeAt[i]
            val line = b[i]
            when {
                // Untouched by both.
                mineChange == null && theirChange == null -> add(Hunk.Same(listOf(line)))
                // Only one side touched it — that side wins outright. A
                // rewrite reads as "removed the old line, added the new".
                theirChange == null -> {
                    add(Hunk.Removed(Who.MINE, listOf(line)))
                    mineChange!!.replacement?.let { add(Hunk.Added(Who.MINE, listOf(it))) }
                }
                mineChange == null -> {
                    add(Hunk.Removed(Who.THEIRS, listOf(line)))
                    theirChange.replacement?.let { add(Hunk.Added(Who.THEIRS, listOf(it))) }
                }
                // Both touched it the same way — agreement, not conflict.
                // (Both deleting it leaves nothing to show or decide.)
                mineChange.replacement == theirChange.replacement ->
                    mineChange.replacement?.let { add(Hunk.Same(listOf(it))) }
                // Both touched it differently: the user must decide.
                else -> add(
                    Hunk.Conflict(
                        base = listOf(line),
                        mine = listOfNotNull(mineChange.replacement),
                        theirs = listOfNotNull(theirChange.replacement),
                    ),
                )
            }
            i++
        }
        emitInsertions(b.size) // trailing additions
        return out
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
            //
            // A BLANK base line is never "rewritten", only removed. The
            // trailing newline of a note is a blank last line; when one
            // device deleted the end of the note (newline included) and the
            // other typed new lines after it, positional pairing read the
            // second device's first new line as a REWRITE of that blank —
            // and a rewrite against a deletion is a conflict. The person
            // was then asked to arbitrate over a line nobody wrote, while
            // the deletion and the addition, which never touched each
            // other, waited on the answer. Blank lines carry no words to
            // rewrite, so the new text is what it is: an insertion.
            val removed = (bi until mb).toList()
            val added = (si until ms).map { side[it] }
            val rewritable = removed.filter { base[it].isNotBlank() }
            removed.filter { base[it].isBlank() }.forEach { changes[it] = Change(null) }
            rewritable.forEachIndexed { k, baseIdx ->
                changes[baseIdx] = Change(added.getOrNull(k))
            }
            if (added.size > rewritable.size) {
                // Genuinely new lines, anchored to this base position.
                insertions.getOrPut(mb) { mutableListOf() }
                    .addAll(added.drop(rewritable.size))
            }
            bi = mb + 1
            si = ms + 1
        }
        return Ops(insertions, changes)
    }

    /** The most cells the comparison table may hold (4 bytes each: 32 MB). */
    internal const val HEAVY_CELLS = 8_000_000L

    /**
     * Longest common subsequence as (baseIndex, sideIndex) match pairs.
     *
     * THE TABLE IS ONLY AS BIG AS WHAT DIFFERS (2026-12-13). It used to be
     * lines × lines of the whole note: two versions of a 10 000-line note
     * asked for 400 MB and the merge died out of memory, on every sync,
     * with the note never merged (the phone's ingest and the desktop's load
     * both run this). The lines both versions start with are matched
     * directly, exactly as the walk below always matched them, so every
     * note that merged before merges the same way. Only when what is left
     * is still too heavy are the lines both END with matched directly too,
     * and if even the middle is too heavy it is read as changed whole: the
     * person is shown both and picks, which is slower for them and loses
     * nothing.
     */
    internal fun lcsPairs(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        var head = 0
        while (head < a.size && head < b.size && a[head] == b[head]) head++
        val out = mutableListOf<Pair<Int, Int>>()
        for (k in 0 until head) out += k to k
        var aEnd = a.size
        var bEnd = b.size
        val tail = mutableListOf<Pair<Int, Int>>()
        if ((aEnd - head).toLong() * (bEnd - head) > HEAVY_CELLS) {
            while (aEnd > head && bEnd > head && a[aEnd - 1] == b[bEnd - 1]) { aEnd--; bEnd--; tail += aEnd to bEnd }
            tail.reverse()
        }
        if ((aEnd - head).toLong() * (bEnd - head) <= HEAVY_CELLS) {
            for ((x, y) in lcsTable(a.subList(head, aEnd), b.subList(head, bEnd))) out += (x + head) to (y + head)
        }
        out += tail
        return out
    }

    private fun lcsTable(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        // Classic DP table over the part that differs.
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
