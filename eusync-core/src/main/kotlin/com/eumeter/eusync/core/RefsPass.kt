package com.eumeter.eusync.core

import com.eumeter.common.CarryLent
import com.eumeter.common.EuApps

/**
 * EUREFERENCES' PDFs, ONE AT A TIME (docs/EUREFERENCES.md "What eusync must do"; Jim, 2026-12-21: "phone app doesnt
 * need to store whole pdf library, keep it available to download not downloaded everything all at once").
 *
 * The computer lends its PDFs in pieces (eu-common [CarryLent], as eubooks lends books) and they are kept in
 * `<record>/eusuite/eureferences/files/`. Unlike a book, **a device takes a piece only if it wants it**: only the
 * pieces of a file named in the device's want list are brought, and nothing else under `files/`. What a device
 * deletes there is neither brought again (it is no longer wanted) nor taken away from the storage. Everything else
 * in eureferences' carry folder goes both ways as any app's does.
 *
 * THE LIBRARY ITSELF (docs/EUREFERENCES.md "The same library on every device", 2026-12-22) is among that "everything
 * else": each device's eureferences writes what it changed as lines into files of its own, `log/<device>.<n>.jsonl`,
 * that no other device writes, so there is never a version to choose between here, and reads the other devices'. The
 * merge is eureferences'. eusync only carries the files, and says in its history how many works the lines it brought
 * are about ([Outcome.works]).
 *
 * It is a pass of its own, like [BooksPass]: left out of the family's hourly pass ([leftOutOfSuite]), with a limit
 * on its time, and it gives way to the record before every piece. A device without eureferences takes nothing.
 */
object RefsPass {
    private val APP = EuApps.EUREFERENCES.carryName
    val DIR = "${MirrorSync.SUITE_DIR}/$APP"
    /** Where the pieces are, in the carry folder and under [DIR]. */
    const val FILES = "files"
    /** On a computer: the want list beside `.lent` in the carry folder. Never carried (a dot-file). */
    const val WANT_FILE = ".want"

    fun leftOutOfSuite(path: String): Boolean = path.startsWith("$DIR/")
    fun stateKey(recordKey: String): String = SuitePass.stateKey(recordKey) + "/" + APP

    /** The want list as the app tells it: lines `files/<hash>⇥<size>`. The file's path to its size. */
    fun parseWant(text: String?): Map<String, Long> = text.orEmpty().lineSequence().mapNotNull { l ->
        val p = l.split('\t')
        val size = p.getOrNull(1)?.trim()?.toLongOrNull()
        if (p[0].startsWith("$FILES/") && size != null && size > 0) p[0] to size else null
    }.toMap()

    class Outcome(
        val books: BooksPass.Outcome,
        /** Wanted files whose last piece came in this pass: path to size. */
        val whole: Map<String, Long>,
        /** How many works the lines of the library brought in this pass are about; 0 with [libraryIn]: folders, tags or notes alone. */
        val works: Int = 0,
        /** Lines of the library came from another device, or went from this one. */
        val libraryIn: Boolean = false, val libraryOut: Boolean = false,
    ) {
        val more get() = books.more
        val failed get() = books.failed
        val result get() = books.pass.result
    }

    private class Enough : Exception("the rest follows")

    /** Is a wanted file's piece still missing here? No network. */
    fun lacking(here: Set<String>, want: Map<String, Long>): Boolean =
        want.any { (path, size) -> (0 until CarryLent.pieces(size)).any { CarryLent.name(path, it) !in here } }

    /** Is something of eureferences' here that has not been sent yet (a computer that lends)? No network. (StatTrust: a size and time that cannot be believed yet is settled by reading the file.) */
    fun waiting(tree: LocalTree, state: Map<String, FileState>, now: Long = System.currentTimeMillis()): Boolean =
        tree.statAll().orEmpty().any { (p, stat) -> !StatTrust.unchanged(state["$DIR/$p"], stat, now, p) { tree.md5(p) } }

    /**
     * One pass. [tree]: eureferences' carry folder here, or null where it is not here or not letting eusync carry.
     * [want]: the files this device asked for ([parseWant]); empty: no piece is brought.
     */
    fun run(
        tree: LocalTree?, want: Map<String, Long>, elsewhere: LocalTree, endpoint: Endpoint, state: MutableMap<String, FileState>,
        budgetMs: Long = BooksPass.BUDGET_MS, now: () -> Long = System::currentTimeMillis,
        onProgress: (String) -> Unit = {}, onCheckpoint: (Map<String, FileState>) -> Unit = {}, giveWay: () -> Boolean = { false },
    ): Outcome {
        if (tree == null) return Outcome(BooksPass.Outcome(SuitePass.Outcome(null, 0), false), emptyMap())
        val stats = tree.statAll()
        val before = stats?.keys ?: tree.files()
        // how long each file of lines was when it last went: what goes now is what stands after that
        val sent = state.filterKeys { it.startsWith("$DIR/$LOG/") }.mapValues { it.value.localStat.substringBefore(':').toIntOrNull() ?: 0 }
        val until = now() + budgetMs
        val limited = object : Endpoint by endpoint {
            override fun download(ref: String): ByteArray { enough(); return endpoint.download(ref) }
            override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { enough(); return endpoint.uploadNew(dirRef, name, bytes) }
            override fun uploadUpdate(ref: String, bytes: ByteArray): String? { enough(); return endpoint.uploadUpdate(ref, bytes) }
            private fun enough() { if (now() > until || giveWay()) throw Enough() }
        }
        // ONLY WHAT IS WANTED, OR IS THIS DEVICE'S OWN: under files/ a path that is not here and is not a piece of a
        // wanted file does not exist for this pass. Not brought, not deleted, no agreement touched.
        val leaveOut = { path: String ->
            val rel = path.removePrefix("$DIR/")
            path.startsWith("$DIR/$FILES/") && rel !in before && CarryLent.piece(rel)?.first.let { it == null || it !in want }
        }
        val o = SuitePass(SuiteTree(mapOf(APP to tree), elsewhere), limited, onProgress, onCheckpoint, scope = DIR, leaveOut = leaveOut,
            turn = { if (CarryLent.piece(it) != null) 1 else 0 }).run(state)
        val books = if (o.error is Enough) BooksPass.Outcome(SuitePass.Outcome(null, o.adopted), true) else BooksPass.Outcome(o, false)
        val came = o.result?.pulledPaths.orEmpty().mapNotNull { CarryLent.piece(it.removePrefix("$DIR/"))?.first }.toSet()
        val after = if (came.isEmpty()) emptySet() else tree.statAll()?.keys ?: tree.files()
        val whole = want.filter { (path, size) -> path in came && (0 until CarryLent.pieces(size)).all { CarryLent.name(path, it) in after } }
        // the library's lines: files only ever grow, so what is new is what stands after the length a file had before.
        // A device's own row (its name, how far it has read the others) is said at every round and is no news.
        fun fresh(path: String, had: Int): String {
            val bytes = runCatching { tree.read(path.removePrefix("$DIR/")) }.getOrNull() ?: return ""
            return String(bytes, if (had in 1..bytes.size) had else 0, if (had in 1..bytes.size) bytes.size - had else bytes.size, Charsets.UTF_8)
        }
        val works = HashSet<String>(); var libraryCame = false; var went = false
        for (p in o.result?.pulledPaths.orEmpty()) if (p.startsWith("$DIR/$LOG/")) {
            val t = fresh(p, stats?.get(p.removePrefix("$DIR/"))?.substringBefore(':')?.toIntOrNull() ?: 0)
            WORK.findAll(t).forEach { works += it.groupValues[1] }; if (NEWS.containsMatchIn(t)) libraryCame = true
        }
        for (p in o.result?.pushedPaths.orEmpty()) if (p.startsWith("$DIR/$LOG/") && NEWS.containsMatchIn(fresh(p, sent[p] ?: 0))) went = true
        return Outcome(books, whole, works.size, libraryCame, went)
    }
    /** Where the library's lines are, in the carry folder and under [DIR]. */
    const val LOG = "log"
    private val WORK = Regex("\"uid\":\"w/((?:[^\"\\\\]|\\\\.)*)\"")
    private val NEWS = Regex("\"uid\":\"(?!dev/)")

    private fun library(o: Outcome): String? = when {
        o.works > 0 -> "${o.works} work${if (o.works == 1) "" else "s"} changed for eureferences"
        o.libraryIn -> "eureferences: changes to your folders, tags or notes brought"
        o.libraryOut -> "eureferences: what you changed in your library sent"
        else -> null
    }

    /** One line for the history; null when there is nothing to say. Never a line per piece. */
    fun note(o: Outcome): String? = when {
        o.failed -> "eureferences: stopped, ${o.books.pass.error?.message ?: "it could not go on"}; the next run carries on"
        o.whole.isNotEmpty() -> "${o.whole.size} PDF${if (o.whole.size == 1) "" else "s"} brought for eureferences (${mb(o.whole.values.sum())})" + (library(o)?.let { "; $it" } ?: "")
        o.libraryIn || o.libraryOut -> library(o)
        o.more -> "eureferences: part of your PDFs carried; the next run carries on"
        // files of the library's lines that held no news (a device's own row) are not PDFs and are not spoken of
        o.result?.pushedPaths.orEmpty().any { !it.startsWith("$DIR/$LOG/") } -> "eureferences: your PDFs kept with your record, to be fetched one at a time"
        o.result?.pulledPaths.orEmpty().any { !it.startsWith("$DIR/$LOG/") } -> "eureferences: part of a PDF brought; the next run carries on"
        else -> null
    }

    private fun mb(bytes: Long): String = if (bytes < 100_000) "${(bytes + 512) / 1024} KB" else "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_048_576.0)
}
