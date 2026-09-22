package com.eumeter.app.domain.sync

/**
 * TWO VERSIONS AS CHOOSABLE PIECES.
 *
 * When two versions of a note differ, the old answer was to paste both into
 * the document with markers around them and let the user delete what they
 * did not want. That treats the note as a scratchpad for the merge: the
 * user's actual writing gets junk in it, and the cleanup is manual, fiddly,
 * and easy to leave half-done.
 *
 * This says the same thing without touching the document. The two versions
 * are split into runs of lines — agreed text, lines only one side has —
 * and each non-agreed run is a yes/no. The result is the real text, built
 * from the pieces that were kept. Nothing is ever written into the note
 * that the user did not choose to be there.
 *
 * Two ways to split:
 *  - [threeWay], when the version both sides grew from is known. Then a run
 *    of lines only one side has is not a mystery: it is something one side
 *    ADDED or something the other side REMOVED, and the piece says which
 *    and starts ticked or unticked accordingly — a deletion made on one
 *    device is a deletion, not a suggestion the other device gets to veto
 *    by default (2026-09-21). Only lines changed two different ways are a
 *    real question, and those are marked as such.
 *  - [of], the two-way fallback for versions with no common ancestor
 *    (history from before parent tracking). With no base there is no way
 *    to tell an addition from a removal, so everything starts ticked and
 *    nothing is claimed about who did what.
 *
 * Pure Kotlin, same portability constraint as [TextMerge], and built on the
 * same reading of the texts, so this and an automatic merge always agree.
 */
object TextPieces {

    enum class Side { BOTH, MINE, THEIRS }

    /** What a piece IS, once a base is known to tell. */
    enum class Kind {
        /** In both versions. Not a decision. */
        SAME,
        /** Lines [Piece.side] added. Kept by default. */
        ADDED,
        /** Base lines the OTHER side removed; [Piece.side] still holds
         *  them. Not kept by default — the removal stands unless the
         *  reader restores the lines. */
        REMOVED,
        /** [Piece.side]'s reading of lines the other side changed
         *  differently. Both readings kept by default: nothing lost, and
         *  the reader is shown exactly which lines disagree. */
        CONFLICT,
    }

    data class Piece(
        val side: Side,
        val lines: List<String>,
        /** Keeping everything is the only default that cannot lose text. */
        val chosen: Boolean = true,
        val kind: Kind = if (side == Side.BOTH) Kind.SAME else Kind.ADDED,
        /** The reader has ruled on this piece (accepted, rejected, or
         *  settled by a whole-note answer). Agreed text needs no ruling.
         *  A review is finished when nothing is left unresolved. */
        val resolved: Boolean = side == Side.BOTH,
    ) {
        val text: String get() = lines.joinToString("\n")

        /** For a [Kind.REMOVED] piece: the side that took the lines out. */
        val removedBy: Side get() = if (side == Side.MINE) Side.THEIRS else Side.MINE
    }

    /** The two versions as an ordered list of agreed and per-side runs. */
    fun of(mine: String, theirs: String): List<Piece> {
        // Blank is NO lines. "".lines() is [""], and that phantom line is
        // what once turned "we both wrote our first line" into a clash.
        fun linesOf(s: String) = if (s.isEmpty()) emptyList() else s.lines()
        val a = linesOf(mine)
        val b = linesOf(theirs)

        val out = mutableListOf<Piece>()
        val agreed = mutableListOf<String>()
        fun flushAgreed() {
            if (agreed.isNotEmpty()) {
                out += Piece(Side.BOTH, agreed.toList())
                agreed.clear()
            }
        }

        var ai = 0
        var bi = 0
        for ((ma, mb) in lcsPairs(a, b)) {
            if (ai < ma || bi < mb) {
                flushAgreed()
                if (ai < ma) out += Piece(Side.MINE, a.subList(ai, ma).toList())
                if (bi < mb) out += Piece(Side.THEIRS, b.subList(bi, mb).toList())
            }
            agreed += a[ma]
            ai = ma + 1
            bi = mb + 1
        }
        if (ai < a.size || bi < b.size) {
            flushAgreed()
            if (ai < a.size) out += Piece(Side.MINE, a.subList(ai, a.size).toList())
            if (bi < b.size) out += Piece(Side.THEIRS, b.subList(bi, b.size).toList())
        }
        flushAgreed()
        return out
    }

    /**
     * The two versions read against the version they both grew from. The
     * default ticks reproduce [TextMerge.merge] exactly — additions in,
     * removals out, both readings of a conflict kept — so a reader who
     * changes nothing gets the automatic merge, and every tick they do
     * change is one they can see the meaning of.
     */
    fun threeWay(base: String, mine: String, theirs: String): List<Piece> =
        TextMerge.hunks(base, mine, theirs).flatMap { h ->
            when (h) {
                is TextMerge.Hunk.Same -> listOf(Piece(Side.BOTH, h.lines, true, Kind.SAME))
                is TextMerge.Hunk.Added ->
                    listOf(Piece(sideOf(h.by), h.lines, true, Kind.ADDED))
                // The side that did NOT remove them is the one still
                // holding the lines — so "only this side's version" keeps
                // them and the other side's drops them, as it should.
                is TextMerge.Hunk.Removed ->
                    listOf(Piece(sideOf(h.by).other(), h.lines, false, Kind.REMOVED))
                is TextMerge.Hunk.Conflict -> listOfNotNull(
                    h.mine.takeIf { it.isNotEmpty() }?.let { Piece(Side.MINE, it, true, Kind.CONFLICT) },
                    h.theirs.takeIf { it.isNotEmpty() }?.let { Piece(Side.THEIRS, it, true, Kind.CONFLICT) },
                )
            }
        }

    /** Pick by ancestry when there is one, by likeness when there is not. */
    fun best(base: String?, mine: String, theirs: String): List<Piece> =
        if (base != null) threeWay(base, mine, theirs) else of(mine, theirs)

    private fun sideOf(w: TextMerge.Who) = if (w == TextMerge.Who.MINE) Side.MINE else Side.THEIRS
    private fun Side.other() = if (this == Side.MINE) Side.THEIRS else Side.MINE

    /** The document the current choices describe. */
    fun apply(pieces: List<Piece>): String =
        pieces.filter { it.chosen }.flatMap { it.lines }.joinToString("\n")

    /** One side's lines plus everything both agreed — that side's document.
     *  A whole-note answer: every piece is thereby ruled on. */
    fun keepOnly(pieces: List<Piece>, side: Side): List<Piece> =
        pieces.map { it.copy(chosen = it.side == Side.BOTH || it.side == side, resolved = true) }

    fun keepEverything(pieces: List<Piece>): List<Piece> =
        pieces.map { it.copy(chosen = true, resolved = true) }

    /** What the automatic merge would have written, every piece ruled on. */
    fun keepMerged(pieces: List<Piece>): List<Piece> =
        pieces.map { it.copy(chosen = it.kind != Kind.REMOVED, resolved = true) }

    /**
     * ACCEPT THIS CHANGE — the tick on a hunk. An addition stays, a removal
     * is applied (the lines go), a rewrite stays. The piece is ruled on.
     */
    fun accept(pieces: List<Piece>, index: Int): List<Piece> =
        pieces.mapIndexed { i, p ->
            if (i != index) p else p.copy(chosen = p.kind != Kind.REMOVED, resolved = true)
        }

    /**
     * REJECT THIS CHANGE — the cross. An addition goes, a removal is undone
     * (the lines come back), a rewrite goes. The piece is ruled on.
     */
    fun reject(pieces: List<Piece>, index: Int): List<Piece> =
        pieces.mapIndexed { i, p ->
            if (i != index) p else p.copy(chosen = p.kind == Kind.REMOVED, resolved = true)
        }

    /** Reopen a ruling. */
    fun unresolve(pieces: List<Piece>, index: Int): List<Piece> =
        pieces.mapIndexed { i, p -> if (i != index) p else p.copy(resolved = false) }

    /**
     * EDIT IN PLACE before ruling: the reader can fix a line rather than
     * choose between two wrong ones. The edited text replaces the piece's
     * lines; it is kept (an edit is a choice to keep) and left for the
     * reader to accept.
     */
    fun edit(pieces: List<Piece>, index: Int, text: String): List<Piece> =
        pieces.mapIndexed { i, p ->
            if (i != index) p
            else p.copy(lines = if (text.isEmpty()) emptyList() else text.lines(), chosen = true)
        }

    /** Pieces still waiting on the reader. */
    fun unresolvedCount(pieces: List<Piece>): Int = pieces.count { !it.resolved }

    /** How many actual decisions there are — agreed runs are not decisions. */
    fun decisionCount(pieces: List<Piece>): Int = pieces.count { it.side != Side.BOTH }

    /**
     * What one version does to the other, in numbers a banner can say:
     * "adds 3 lines, removes 12". Counted from THEIRS' point of view, which
     * is the version arriving at a reader who is looking at MINE.
     */
    data class Summary(
        val theirsAdded: Int,
        val theirsRemoved: Int,
        val mineAdded: Int,
        val mineRemoved: Int,
        /** Runs of lines changed two different ways. */
        val conflicts: Int,
    ) {
        val quiet: Boolean get() =
            theirsAdded + theirsRemoved + mineAdded + mineRemoved + conflicts == 0
    }

    fun summarize(pieces: List<Piece>): Summary {
        var ta = 0; var tr = 0; var ma = 0; var mr = 0; var c = 0
        var prev: Piece? = null
        for (p in pieces) {
            when (p.kind) {
                Kind.SAME -> Unit
                Kind.ADDED -> if (p.side == Side.THEIRS) ta += p.lines.size else ma += p.lines.size
                // A REMOVED piece sits on the side that still has the lines.
                Kind.REMOVED -> if (p.removedBy == Side.THEIRS) tr += p.lines.size else mr += p.lines.size
                // One conflict = a MINE piece, a THEIRS piece, or the pair;
                // a THEIRS piece straight after a MINE one is the same clash.
                Kind.CONFLICT -> if (p.side == Side.MINE ||
                    !(prev?.kind == Kind.CONFLICT && prev.side == Side.MINE)
                ) c++
            }
            prev = p
        }
        return Summary(ta, tr, ma, mr, c)
    }

    /** "adds 3 lines and removes 12" — what THEIRS did, said plainly. */
    fun describeTheirs(s: Summary): String {
        val parts = mutableListOf<String>()
        if (s.theirsAdded > 0) parts += "adds ${lines(s.theirsAdded)}"
        if (s.theirsRemoved > 0) parts += "removes ${lines(s.theirsRemoved)}"
        if (s.conflicts > 0) parts += "rewrites ${if (s.conflicts == 1) "a passage" else "${s.conflicts} passages"} that also changed here"
        return when (parts.size) {
            0 -> "changes nothing"
            1 -> parts[0]
            else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        }
    }

    private fun lines(n: Int) = if (n == 1) "1 line" else "$n lines"

    private fun lcsPairs(a: List<String>, b: List<String>): List<Pair<Int, Int>> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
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
