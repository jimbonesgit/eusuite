package com.eumeter.eusync.core

import com.eumeter.common.CarryLent
import com.eumeter.common.EuApps
import com.eumeter.common.FreshStart

/**
 * EUBOOKS' BOOKS, PLACES AND HIGHLIGHTS (Jim, 2026-12-20: "of course want my books across devices!").
 *
 * The family's pass ([SuitePass]) narrowed to `eusuite/eubooks/`, with agreements of its own, because books are unlike the
 * rest of what it carries: a few lines that should be across within minutes (where one is in a book, a highlight just
 * made) beside files of many megabytes (the books, in pieces: eu-common CarryLent). So:
 *
 *  - the lines go first, the pieces last;
 *  - a run gives the pieces a limited time ([BUDGET_MS]) and then stops where it is, quietly: every piece carried is
 *    agreed, the next run goes on from there, and the record is never kept waiting for a library;
 *  - it runs whenever something of eubooks' waits here, when it was asked for by hand, and otherwise every
 *    [EVERY_MS] to see what other devices sent ([due]).
 *
 * eusync opens none of it. WHERE EUBOOKS WAS STARTED AGAIN (eu-common FreshStart) the file that says so goes first, so no
 * device meets old lines before it; and the pieces of books from before are emptied once and then left alone. A device
 * whose eubooks is older sends its own again, and each emptying the other's anew would carry a library back and forth.
 */
object BooksPass {
    private val APP = EuApps.EUBOOKS.carryName
    val DIR = "${MirrorSync.SUITE_DIR}/$APP"
    const val EVERY_MS = 14 * 60_000L
    const val BUDGET_MS = 3 * 60_000L
    /**
     * What a run that was NOT asked to carry books gives them (the timed pass, eumeter's asks, a Quick sync): the lines
     * (places, highlights: they go first) and whatever pieces fit. Until 2026-12-21 every such run gave a waiting
     * library the whole [BUDGET_MS]: three minutes holding the one sync lock, on every fifteen-minute pass and every
     * press, for as long as a library took to cross. The record's next pass was skipped as "a run is going", a press
     * queued behind it, and a phone's allowance of background time (Android gives an app about ten minutes of jobs in
     * two hours when it is not charging) went to books, after which Android held every pass back. The library has a
     * lane of its own on the phone (EusyncWorker.booksSoon) and the computer's quiet minutes.
     */
    const val BUDGET_ALONGSIDE_MS = 10_000L
    const val BUDGET_FULL_MS = 20 * 60_000L

    /** What the family's pass leaves to this one. */
    fun leftOutOfSuite(path: String): Boolean = path.startsWith("$DIR/")
    fun stateKey(recordKey: String): String = SuitePass.stateKey(recordKey) + "/" + APP

    class Outcome(val pass: SuitePass.Outcome, /** More is to be carried; the next run goes on. */ val more: Boolean) {
        val failed get() = pass.failed
        val moved get() = pass.moved || sent > 0 || brought > 0
        val sent get() = pass.result?.pushed ?: 0
        val brought get() = (pass.result?.pulled ?: 0) + pass.adopted
    }

    private class Enough : Exception("the rest follows")

    /** One pass. [eubooks]: its carry folder here, or null where eubooks is not here or not letting eusync carry. */
    fun run(
        eubooks: LocalTree?, elsewhere: LocalTree, endpoint: Endpoint, state: MutableMap<String, FileState>, budgetMs: Long = BUDGET_MS,
        now: () -> Long = System::currentTimeMillis, onProgress: (String) -> Unit = {}, onCheckpoint: (Map<String, FileState>) -> Unit = {},
        /** Someone is waiting for the record (a press, eumeter's ask, the timed pass): asked before every piece, and
         *  true ends this pass where it is, as the time limit does. A library never keeps the record waiting. */
        giveWay: () -> Boolean = { false },
    ): Outcome {
        // a device without eubooks does not fill up with a library nobody reads there
        if (eubooks == null) return Outcome(SuitePass.Outcome(null, 0), false)
        val until = now() + budgetMs
        val limited = object : Endpoint by endpoint {
            override fun download(ref: String): ByteArray { enough(); return endpoint.download(ref) }
            override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { enough(); return endpoint.uploadNew(dirRef, name, bytes) }
            override fun uploadUpdate(ref: String, bytes: ByteArray): String? { enough(); return endpoint.uploadUpdate(ref, bytes) }
            private fun enough() { if (now() > until || giveWay()) throw Enough() }
        }
        val here = runCatching { eubooks.statAll()?.keys }.getOrNull().orEmpty(); val start = FreshStart.newest(here)
        val leaveOut = { path: String -> val rel = path.removePrefix("$DIR/")
            FreshStart.oldPiece(rel, "files", start) && (rel !in here || state[path]?.localMd5 == EMPTY) }
        val o = SuitePass(SuiteTree(mapOf(APP to eubooks), elsewhere), limited, onProgress, onCheckpoint, scope = DIR, leaveOut = leaveOut,
            turn = ::turn).run(state)
        return if (o.error is Enough) Outcome(SuitePass.Outcome(null, o.adopted), true) else Outcome(o, false)
    }

    private val EMPTY = Digest.md5(ByteArray(0))
    /** What says that the app was started again, then lines, then pieces of files. */
    internal fun turn(path: String): Int = if (path.split('/').getOrNull(2) == FreshStart.DIR) -1 else if (CarryLent.piece(path) != null) 1 else 0

    /** Is something of eubooks' here that eusync has not sent yet? From this device alone, no network. */
    fun waiting(eubooks: LocalTree, state: Map<String, FileState>, now: Long = System.currentTimeMillis()): Boolean =
        eubooks.statAll().orEmpty().any { (p, stat) -> !StatTrust.unchanged(state["$DIR/$p"], stat, now, p) { eubooks.md5(p) } }

    fun due(asked: Boolean, waiting: Boolean, last: Long, now: Long): Boolean =
        waiting || now - last >= (if (asked) 60_000L else EVERY_MS) || last > now

    /** One line for the history; null when there is nothing to say. */
    fun note(o: Outcome): String? = when {
        o.failed -> "eubooks: stopped, ${o.pass.error?.message?.take(200) ?: "it could not go on"}; the next run carries on"
        o.more -> "eubooks: part of your books carried; the next run carries on"
        o.moved -> "eubooks: " + listOfNotNull("sent".takeIf { o.sent > 0 }, "brought here".takeIf { o.brought > 0 }).joinToString(", ").ifEmpty { "settled" }
        else -> null
    }
}
