package com.eumeter.eumessages.wabackup

import kotlin.math.abs

/**
 * "ALREADY HERE?" for a message read from a WhatsApp backup (MSG-3): the same conversation (the caller's), the same
 * side, the same words, within a minute and a half — the rule history imports already follow (Store.importMessages),
 * since a notification's clock and the backup's may differ by moments. Rows held here are matched by their words as
 * written and, for a row an earlier backup wrote, also without its reply line ("↩ “…”") and its file line
 * ("[picture: …]") where words follow it ([WaRead.words]); the backup's message is matched by [WaRead.matchWords].
 */
class BackupMerge {
    private val have = HashMap<String, MutableList<LongArray>>()       // side + words → (time, row)

    fun held(row: Long, text: String, time: Long, out: Boolean) {
        for (w in forms(text)) have.getOrPut(side(out) + w) { ArrayList() } += longArrayOf(time, row)
    }

    /** The row already here that is this message; null = it is new. */
    fun find(words: String, time: Long, out: Boolean): Long? =
        have[side(out) + words]?.firstOrNull { abs(it[0] - time) < WINDOW_MS }?.get(1)

    private fun side(out: Boolean) = if (out) "1" else "0"

    companion object {
        const val WINDOW_MS = 90_000L
        fun forms(text: String): Set<String> {
            val forms = linkedSetOf(text)
            var t = text
            if (t.startsWith("↩ “") && '\n' in t) { t = t.substringAfter('\n'); forms += t }
            if (t.startsWith("[") && '\n' in t && t.substringBefore('\n').endsWith("]")) forms += t.substringAfter('\n')
            return forms
        }
    }
}
