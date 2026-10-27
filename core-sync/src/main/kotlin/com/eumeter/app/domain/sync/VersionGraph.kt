package com.eumeter.app.domain.sync

/**
 * Fork detection for standing-note version chains (SYNC_ENGINE_SPEC.md §4a
 * follow-up, approved 2026-08-24): every version row records the uid(s) of
 * the version(s) it was based on, making history a little DAG. Two children
 * of one parent = two devices edited concurrently — the older branch's tip
 * is "buried": present in history, absent from the current text, and the
 * user must be TOLD. A save made while a fork is visible lists both tips as
 * parents (a merge node), which resolves the fork structurally — no flags,
 * no extra state, just ancestry.
 *
 * Rows from before this feature carry no parents; they are treated as chain
 * roots and NEVER flagged — history that predates the mechanism cannot
 * produce false alarms.
 *
 * Pure Kotlin — same portability constraint as [MergeCore].
 */
object VersionGraph {

    /**
     * Newest version wins; ties break on the sync stamp, then on uid.
     *
     * [stamp] is the version's wall-clock capture time, so two saves in the
     * same millisecond tie — and with no tie-break at all the winner was
     * whichever happened to come first in the list, i.e. arbitrary and
     * potentially DIFFERENT on each device. Two devices disagreeing about
     * which version is current is the one thing this analysis exists to
     * prevent.
     *
     * [syncStamp] settles it meaningfully: SyncStamp.now() is strictly
     * monotonic per writer and converges across devices through observe(),
     * so the version actually saved second wins. uid is the last resort, so
     * the answer is at least identical everywhere.
     */
    private val NEWEST_FIRST: Comparator<V> =
        compareBy<V> { it.stamp }.thenBy { it.syncStamp }.thenBy { it.uid }

    /** One live version row, as the analysis needs it. */
    data class V(
        val uid: String,
        val parents: List<String>,
        /** The version's capture time — what "newest" means to a reader. */
        val stamp: Long,
        val writerId: String,
        /** The row's `updatedAt` (SyncStamp). Breaks capture-time ties. */
        val syncStamp: Long = 0L,
    )

    data class Analysis(
        /** The version whose text is shown as current (newest stamp). */
        val currentUid: String?,
        /** Tips of branches the current text does NOT descend from —
         *  each one is content the user has not seen, newest first. */
        val buriedTipUids: List<String>,
    )

    private const val SEPARATOR = ","

    fun parentsOf(csv: String?): List<String> =
        csv?.split(SEPARATOR)?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    fun parentsCsv(parents: Collection<String>): String? =
        parents.filter { it.isNotBlank() }.distinct()
            .takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR)

    /**
     * The nearest version BOTH [a] and [b] descend from — the base a
     * three-way merge needs to tell "you added this line" apart from "they
     * deleted it". Walks each side's ancestry and takes the common one with
     * the highest stamp (nearest, not just any).
     *
     * Null when the two share no ancestry at all (legacy rows that predate
     * parent tracking): with no base there is nothing to reason from, so
     * the caller must fall back to showing both.
     */
    fun commonAncestor(versions: List<V>, a: String, b: String): String? {
        val byUid = versions.associateBy { it.uid }
        fun ancestry(start: String): Set<String> {
            val seen = mutableSetOf<String>()
            val queue = ArrayDeque(listOf(start))
            var hops = 0
            while (queue.isNotEmpty() && hops++ < 100_000) {
                val uid = queue.removeFirst()
                if (!seen.add(uid)) continue
                byUid[uid]?.parents?.forEach { queue.addLast(it) }
            }
            return seen
        }
        val shared = ancestry(a) intersect ancestry(b)
        return shared.mapNotNull { byUid[it] }
            .maxWithOrNull(NEWEST_FIRST)?.uid
    }

    /** What a three-way merge may use as its base — see [mergeBase]. */
    sealed class MergeBase {
        /** A version both sides descend from. */
        data class Version(val uid: String) : MergeBase()
        /** Two genuine chain roots: the empty document is the base. */
        object Empty : MergeBase()
        /** History is INCOMPLETE or the texts are too big to be two fresh
         *  starts — no automatic merge; a person reviews. */
        object Unsafe : MergeBase()
    }

    /**
     * Lines a note may have before "no shared ancestor" stops meaning "two
     * fresh starts". Two devices each writing the first lines of a new
     * note is the real case; two 2,000-line copies of one note are not.
     */
    const val FRESH_START_MAX_LINES = 50

    /**
     * THE BASE AN AUTOMATIC MERGE MAY USE, or that it may not merge at all.
     *
     * "No shared ancestor = the empty document" was right for its case —
     * two chain roots, both devices wrote a note's first lines — and
     * catastrophic for another: a version whose PARENT this device never
     * received. The desktop rolled its journal between two of the phone's
     * pulls, three versions vanished from the shared folder, and the next
     * one arrived with a parent nobody here knew. Ancestry walks hit that
     * hole, found no common version, called the empty document the base,
     * and the merge kept every line of both 64 K copies: a 128 K note with
     * everything twice, on both devices, and the line the desktop had
     * deleted back again (Working memory, 2026-10-11 21:46).
     *
     * So: a parent that is MISSING ([known] = every version uid this device
     * holds for the note, any period) means the history is incomplete,
     * not that the sides are unrelated — [MergeBase.Unsafe]. And with no
     * missing parents, the empty base still only stands for texts small
     * enough to be fresh starts ([FRESH_START_MAX_LINES]); two long texts
     * with no shared history are a review, never an automatic union.
     */
    fun mergeBase(
        versions: List<V>,
        known: Set<String>,
        a: String,
        b: String,
        aText: String,
        bText: String,
    ): MergeBase {
        commonAncestor(versions, a, b)?.let { return MergeBase.Version(it) }
        if (hasMissingAncestor(versions, known, a) || hasMissingAncestor(versions, known, b)) {
            return MergeBase.Unsafe
        }
        if (lineCount(aText) > FRESH_START_MAX_LINES && lineCount(bText) > FRESH_START_MAX_LINES) {
            return MergeBase.Unsafe
        }
        return MergeBase.Empty
    }

    /** True when any parent reachable from [start] names a version this
     *  device does not hold at all — a hole in the history. */
    fun hasMissingAncestor(versions: List<V>, known: Set<String>, start: String): Boolean {
        val byUid = versions.associateBy { it.uid }
        val seen = mutableSetOf<String>()
        val queue = ArrayDeque(listOf(start))
        var hops = 0
        while (queue.isNotEmpty() && hops++ < 100_000) {
            val uid = queue.removeFirst()
            if (!seen.add(uid)) continue
            if (uid !in known && uid !in byUid) return true
            byUid[uid]?.parents?.forEach { queue.addLast(it) }
        }
        return false
    }

    private fun lineCount(text: String): Int =
        if (text.isEmpty()) 0 else text.count { it == '\n' } + 1

    /**
     * PERIOD SCOPING — the fix for "these were separate days, there was no
     * conflict".
     *
     * A fixed-period standing note is RESET at each boundary: the previous
     * period's text is closed off and the next period starts from blank.
     * Two versions on opposite sides of a reset are therefore not two
     * takes on one document at all — they are different documents that
     * happen to share a metric. Merging them is never right, and merging
     * them produced exactly the reported chaos: days-old text from two
     * finished periods jumbled into today's note.
     *
     * The version rows themselves cannot express this, because a reset row
     * carries no uid and no parents — it is invisible to the DAG. So the
     * boundaries are passed in separately, and only versions inside the
     * SAME period are allowed to be compared.
     *
     * [boundaries] are the reset timestamps. A version belongs to the
     * period ending at the first boundary after its stamp; versions with no
     * boundary after them are in the live period.
     *
     * Returns only those versions sharing the newest version's period —
     * the ones a fork/merge may legitimately consider. Everything older is
     * finished history and is left alone, which is what should have
     * happened in the first place.
     */
    fun inCurrentPeriod(versions: List<V>, boundaries: List<Long>): List<V> {
        if (versions.isEmpty()) return versions
        if (boundaries.isEmpty()) return versions
        val sorted = boundaries.sorted()
        // Which period a stamp falls in: the count of boundaries at or
        // before it. Equal stamps count as AFTER the boundary (the reset
        // opens the new period), matching how the reset row is written.
        fun periodOf(stamp: Long): Int = sorted.count { it <= stamp }
        val current = versions.maxWithOrNull(NEWEST_FIRST) ?: return versions
        val currentPeriod = periodOf(current.stamp)
        return versions.filter { periodOf(it.stamp) == currentPeriod }
    }

    fun analyze(versions: List<V>): Analysis {
        if (versions.isEmpty()) return Analysis(null, emptyList())
        val byUid = versions.associateBy { it.uid }
        val current = versions.maxWithOrNull(NEWEST_FIRST)!!

        // Everything the current version descends from (multi-parent BFS).
        val ancestors = mutableSetOf(current.uid)
        val queue = ArrayDeque(current.parents)
        var hops = 0
        while (queue.isNotEmpty() && hops++ < 100_000) {
            val uid = queue.removeFirst()
            if (!ancestors.add(uid)) continue
            byUid[uid]?.parents?.forEach { queue.addLast(it) }
        }

        val referencedAsParent = versions.flatMap { it.parents }.toSet()
        val buried = versions
            .filter { v ->
                v.parents.isNotEmpty() &&        // legacy roots never flag
                    v.uid !in ancestors &&        // not part of current's history
                    v.uid !in referencedAsParent  // a tip, not an inner node
            }
            .sortedByDescending { it.stamp }
            .map { it.uid }
        return Analysis(current.uid, buried)
    }
}
