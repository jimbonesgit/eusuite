package com.eumeter.eusync

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A SMALL PLAIN LOG OF EVERY RUN, kept on the phone (Jim, 2026-12-21: a change made on the computer was not on the
 * phone an hour and several quick syncs later, and nothing on the phone could say which of its runs had looked in the
 * folder, which had been held back, and why).
 *
 * The history folds quiet runs and names what moved; it cannot show a run that never started. This does: one line
 * per run and one per ask that did not become a run, each saying its kind (timed, eumeter's ask, a press, a
 * catch-up, the books' own), what it looked at, what it decided and why it stepped aside. File names and counts
 * only, never a line of the record. `files/eusync-runs.log`, the newest half kept past [MAX_BYTES]; shown, copied and
 * shared from the history (MainActivity).
 */
object RunLog {
    private const val NAME = "eusync-runs.log"
    private const val MAX_BYTES = 256_000L
    private val lock = Any()

    fun file(context: Context): File = File(context.applicationContext.filesDir, NAME)

    fun note(context: Context, line: String) {
        runCatching {
            synchronized(lock) {
                val f = file(context)
                if (f.length() > MAX_BYTES) {
                    val text = f.readText()
                    f.writeText(text.substring(text.indexOf('\n', text.length / 2).coerceAtLeast(0) + 1))
                }
                val at = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT).format(Date())
                f.appendText("$at  ${line.replace('\n', ' ')}\n")
            }
        }
    }

    /** The newest [lines] lines, newest last. */
    fun text(context: Context, lines: Int = 400): String = runCatching {
        synchronized(lock) { file(context).readLines().takeLast(lines).joinToString("\n") }
    }.getOrDefault("")
}
