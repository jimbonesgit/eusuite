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
    private val taken = HashSet<Long>()

    fun held(row: Long, text: String, time: Long, out: Boolean) {
        for (w in forms(text)) have.getOrPut(side(out) + w) { ArrayList() } += longArrayOf(time, row)
    }

    /**
     * The row already here that is this message; null = it is new. ONE ROW ANSWERS FOR ONE MESSAGE: the nearest in
     * time not yet taken by another message of this import. (Any row within the window used to answer for every
     * message, so of "ok", "ok" a minute apart — two messages in the file, one or none held — only one was kept.)
     * Rows this import writes are not [held]: a file never lists one message twice.
     */
    fun find(words: String, time: Long, out: Boolean): Long? {
        val row = have[side(out) + words]?.filter { abs(it[0] - time) < WINDOW_MS && it[1] !in taken }?.minByOrNull { abs(it[0] - time) }?.get(1) ?: return null
        taken += row
        return row
    }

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

/**
 * The same rule for a history file (an exported chat, the phone's own texts; Store.importMessages): the words as
 * written, the same side, within [BackupMerge.WINDOW_MS], one row answering for one message. Importing the same
 * file again adds nothing: every message finds its own row.
 */
class HeldOnce {
    private val have = HashMap<String, MutableList<LongArray>>()
    private val taken = HashSet<Long>()
    fun held(row: Long, text: String, time: Long, out: Boolean) { have.getOrPut((if (out) "1" else "0") + text) { ArrayList() } += longArrayOf(time, row) }
    fun find(text: String, time: Long, out: Boolean): Long? {
        val row = have[(if (out) "1" else "0") + text]?.filter { abs(it[0] - time) < BackupMerge.WINDOW_MS && it[1] !in taken }?.minByOrNull { abs(it[0] - time) }?.get(1) ?: return null
        taken += row
        return row
    }
}

