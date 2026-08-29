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
 * Pure Kotlin, same portability constraint as [TextMerge], and built on the
 * same LCS walk so this and an automatic merge always agree about what
 * "the same line" means.
 */
object TextPieces {

    enum class Side { BOTH, MINE, THEIRS }

    data class Piece(
        val side: Side,
        val lines: List<String>,
        /** Keeping everything is the only default that cannot lose text. */
        val chosen: Boolean = true,
    ) {
        val text: String get() = lines.joinToString("\n")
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

    /** The document the current choices describe. */
    fun apply(pieces: List<Piece>): String =
        pieces.filter { it.chosen }.flatMap { it.lines }.joinToString("\n")

    /** One side's lines plus everything both agreed. */
    fun keepOnly(pieces: List<Piece>, side: Side): List<Piece> =
        pieces.map { it.copy(chosen = it.side == Side.BOTH || it.side == side) }

    fun keepEverything(pieces: List<Piece>): List<Piece> =
        pieces.map { it.copy(chosen = true) }

    /** How many actual decisions there are — agreed runs are not decisions. */
    fun decisionCount(pieces: List<Piece>): Int = pieces.count { it.side != Side.BOTH }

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
