package com.eumeter.eureferences

/**
 * WHAT CAME MEANWHILE (docs/EUREFERENCES.md "What is open holds what it began from"; the sixth walk, 2, 3, 4, 8, 11). A form, a
 * note, an act that is taken back: each began from something, and by the time it is kept another device, Zotero or a file
 * may have changed the same work. So three things are compared, field by field: what it BEGAN from, what is MINE now, and
 * what STANDS. A field not touched here is left as it stands; one that only was touched here is mine; one that both changed
 * is nobody's to decide but the person's, and is handed back ([clash]) with nothing written over.
 */
object Meanwhile {
    class Fields(val csl: Map<String, Any?>, /** Fields both sides changed, and not to the same: they stand as they are. */ val clash: List<String>)
    private val NOT = setOf("id", "custom")
    private fun line(v: Any?) = if (v == null || v == "") "" else Same.line(v)

    fun fields(began: Map<String, Any?>, mine: Map<String, Any?>, stands: Map<String, Any?>): Fields {
        val out = LinkedHashMap(stands); val clash = ArrayList<String>()
        for (k in began.keys + mine.keys) { if (k in NOT) continue
            val b = line(began[k]); val m = line(mine[k]); val s = line(stands[k]); if (m == b || m == s) continue
            if (s != b) clash += k else if (m.isEmpty()) out.remove(k) else out[k] = mine[k] }
        return Fields(out, clash)
    }

    /** The same for what is arranged about a work: what was put on is put on, what was taken off is taken off, and the rest stands. Second: how many notes both changed. */
    fun about(began: About, mine: About, stands: About): Pair<About, Int> {
        var clash = 0
        fun <T, K> some(b: List<T>, m: List<T>, s: List<T>, key: (T) -> K): List<T> { val bk = b.map(key).toSet(); val mk = m.map(key).toSet(); val sk = s.map(key).toSet()
            return s.filter { key(it).let { k -> k !in bk || k in mk } } + m.filter { key(it).let { k -> k !in bk && k !in sk } } }
        val notes = some(began.notes, mine.notes, stands.notes) { it.id }.map { n -> val b = began.notes.firstOrNull { it.id == n.id }; val m = mine.notes.firstOrNull { it.id == n.id }
            if (b == null || m == null || b == m || n == m) n else if (n == b) m else { clash++; n } }
        // (a note taken off here that was written on since stays)
        val kept = stands.notes.filter { n -> val b = began.notes.firstOrNull { it.id == n.id }; b != null && b != n && mine.notes.none { it.id == n.id } }; clash += kept.size
        return About(some(began.folders, mine.folders, stands.folders) { it }, some(began.tags, mine.tags, stands.tags) { it.name }, notes + kept, some(began.files, mine.files, stands.files) { it.path }, some(began.related, mine.related, stands.related) { it }) to clash
    }
}
