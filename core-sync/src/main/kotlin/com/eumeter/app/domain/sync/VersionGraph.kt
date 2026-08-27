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

    /** One live version row, as the analysis needs it. */
    data class V(
        val uid: String,
        val parents: List<String>,
        val stamp: Long,
        val writerId: String,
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
            .maxByOrNull { it.stamp }?.uid
    }

    fun analyze(versions: List<V>): Analysis {
        if (versions.isEmpty()) return Analysis(null, emptyList())
        val byUid = versions.associateBy { it.uid }
        val current = versions.maxByOrNull { it.stamp }!!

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
