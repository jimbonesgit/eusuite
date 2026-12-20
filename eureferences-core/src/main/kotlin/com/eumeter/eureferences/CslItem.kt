package com.eumeter.eureferences

/** A name as CSL-JSON keeps one, with what stands around the family name sorted out. */
internal class CslName(val family: String, val given: String, /** "van" in "van Gogh", said with the family name. */ val before: String, /** "de" in "Charles de Gaulle", said only after a given name. */ val dropping: String, val suffix: String, val comma: Boolean, /** An organisation, or a name kept whole. */ val whole: Boolean) {
    val key: String = "$family|$given|$before|$dropping|$suffix"
}

internal object CslNames {
    /** Chinese, Japanese and Korean names: family first, nothing between. */
    fun eastern(s: String): Boolean = s.any { it.code in 0x2E80..0x9FFF || it.code in 0xAC00..0xD7AF || it.code in 0xF900..0xFAFF } 

    fun of(v: Any?): CslName? {
        val o = Json.obj(v) ?: return null; fun t(k: String) = Json.text(o[k]).trim()
        val literal = t("literal").ifEmpty { t("name") }
        var family = t("family"); var given = t("given")
        if (family.isEmpty() && given.isEmpty()) return if (literal.isEmpty()) null else CslName(literal, "", "", "", "", false, true)
        if (family.isEmpty()) return CslName(given, "", "", "", "", false, true)
        var before = t("non-dropping-particle"); var dropping = t("dropping-particle"); var suffix = t("suffix")
        if (family.length > 1 && family.startsWith("\"") && family.endsWith("\"")) family = family.substring(1, family.length - 1)
        else if (before.isEmpty()) {
            // "van Gogh", "d'Artagnan": small words before the name
            val m = Regex("""^((?:\p{Ll}[\p{Ll}'’.]*\s+|\p{Ll}{1,3}['’-])+)(?=\p{Lu}|\S)""").find(family)
            if (m != null && m.value.length < family.length) { before = m.value.trim().let { if (it.last() in "'’" && m.value.last().isWhitespace()) "$it " else it }; family = family.substring(m.value.length) }
        }
        if (dropping.isEmpty() && given.isNotEmpty()) {
            val m = Regex("""^(.*\S)\s+((?:\p{Ll}[\p{Ll}'’]*\s*)+)$""").find(given)
            if (m != null) { given = m.groupValues[1]; dropping = m.groupValues[2].trim() }
        }
        if (suffix.isEmpty() && given.isNotEmpty()) Regex("""^(.*\S),!?\s*(\S.*)$""").find(given)?.let { given = it.groupValues[1]; suffix = it.groupValues[2] }
        return CslName(family, given, before, dropping, suffix, o["comma-suffix"] == true || Json.text(o["comma-suffix"]) == "true", false)
    }

    /** "Jean-Luc Marie" → "J.-L. M." with [w] after each letter. [all] false: only what is an initial already. */
    fun initials(given: String, w: String, hyphen: Boolean, all: Boolean): String {
        val bare = w.trimEnd(); val out = StringBuilder()
        val words = given.replace(Regex("""(?<=\p{Lu}\.)(?=\p{Lu})"""), " ").split(' ').filter { it.isNotEmpty() }
        for (x in words) {
            val one = StringBuilder(); val parts = x.split('-', '–')
            for ((i, p) in parts.withIndex()) {
                if (p.isEmpty()) continue
                val initial = p.trimEnd('.').let { t -> t.length == 1 || t.length == 2 && t[0].isUpperCase() && !t[1].isLetter() } && p[0].isUpperCase()
                if (i > 0 && one.isNotEmpty()) { if (hyphen || !(all || initial)) { while (one.isNotEmpty() && one.last() == ' ') one.setLength(one.length - 1); one.append('-') } }
                if (p[0].isLowerCase() || !p[0].isLetter()) { if (i > 0) { if (all) one.append(p[0].uppercase()).append(w) else one.append(p) } else one.append(p).append(' ') }
                else if (all || initial) { val n = if (all && p.length > 1 && p.all { it.isUpperCase() || it == '.' } && p.length <= 3 && '.' !in p) p.toList().joinToString(w) { it.toString() } else p[0].toString(); one.append(n).append(w) }
                else one.append(p).append(' ')
            }
            out.append(one)
        }
        val s = out.toString().trim(); return if (bare.isEmpty() && w.isEmpty()) s else s
    }
}

/** One or two days, or words for a time. */
internal class CslDay(val from: List<Int>, val to: List<Int>?, val circa: Boolean, val literal: String) {
    fun sortable(parts: String?): String {
        val use = parts?.split('-')
        fun one(x: List<Int>): String { val y = x.getOrNull(0) ?: 0; val m = (x.getOrNull(1) ?: 0).let { if (it > 12) ((it - 1) % 4 + 1) * 3 else it }; val d = x.getOrNull(2) ?: 0
            return (if (y < 0) "0" + (9999 + y).toString().padStart(4, '0') else "1" + y.toString().padStart(4, '0')) + (if (use != null && "month" !in use) "00" else m.toString().padStart(2, '0')) + (if (use != null && "day" !in use) "00" else d.toString().padStart(2, '0')) }
        return if (from.isEmpty()) literal else one(from) + (to?.let { "-" + one(it) } ?: "")
    }
}

/** A work as a style asks about it. */
internal class CslItem(val csl: Map<String, Any?>) {
    val id: String = Json.text(csl["id"])
    private val extra: Map<String, String> = HashMap<String, String>().also { m ->
        // "Original date: 1920" in the note is what Zotero's own people write there for what has no field
        val note = csl["note"] as? String ?: return@also
        for (l in note.lines()) { val x = Regex("""^([A-Za-z][A-Za-z -]{2,30}):\s*(\S.*)$""").find(l) ?: if (m.isEmpty() && l == note.lines().first()) null else break; if (x == null) continue
            val k = x.groupValues[1].trim().lowercase().replace(' ', '-').let { if (it == "doi" || it == "url" || it == "isbn" || it == "issn" || it == "pmid" || it == "pmcid") it.uppercase() else it }; if (k in EXTRA && csl[k] == null) m[k] = x.groupValues[2].trim() }
    }
    val type: String = (extra["type"] ?: Json.text(csl["type"])).let { if (it == "book" && false) it else it.ifEmpty { "document" } }
    private val texts = HashMap<String, String>()
    fun text(v: String, short: Boolean = false): String = texts.getOrPut(if (short) "$v|s" else v) {
        val keys = when {
            short && v == "container-title" -> listOf("container-title-short", "journalAbbreviation", v)
            short && v == "title" -> listOf("title-short", "shortTitle", v)
            short -> listOf("$v-short", v)
            v == "container-title-short" -> listOf(v, "journalAbbreviation"); v == "title-short" -> listOf(v, "shortTitle")
            v == "event-title" -> listOf(v, "event"); false -> emptyList()
            else -> listOf(v)
        }
        var r = ""
        if (v == "page-first") r = text("page").let { p -> Regex("""^\s*([^\s,&–-]+)""").find(p)?.groupValues?.get(1) ?: "" }
        for (k in keys) if (r.isEmpty()) r = csl[k].let { if (it is String || it is Number || it is Boolean) Json.text(it) else "" }.ifEmpty { extra[k].orEmpty() }
        r.trim()
    }
    private val people = HashMap<String, List<CslName>>()
    fun names(v: String): List<CslName> = people.getOrPut(v) { (csl[v] as? List<*>)?.mapNotNull { CslNames.of(it) } ?: emptyList() }
    private val days = HashMap<String, CslDay?>()
    fun date(v: String): CslDay? = days.getOrPut(v) {
        val o = Json.obj(csl[v]) ?: extra[v]?.let { CslDate.of(it) } ?: return@getOrPut null; val p = CslDate.parts(o)
        val circa = o["circa"].let { it != null && it != false && Json.text(it).let { s -> s.isNotEmpty() && s != "0" && s != "false" } } || Json.text(o["raw"]).let { it.endsWith("~") || it.endsWith("?") || it.endsWith("%") }
        val literal = Json.text(o["literal"]).ifEmpty { if (p.isEmpty()) Json.text(o["raw"]) else "" }
        if (p.isEmpty() && literal.isEmpty()) null else CslDay(p.firstOrNull() ?: emptyList(), p.getOrNull(1), circa, literal)
    }
    fun has(v: String): Boolean = if (v == "page-first") text("page").isNotEmpty() else names(v).isNotEmpty() || date(v) != null || text(v).isNotEmpty()
    fun firstNames(uses: Set<String>): List<CslName> = names("author").ifEmpty { listOf("editor", "translator", "director", "composer", "performer").firstNotNullOfOrNull { names(it).ifEmpty { null } } ?: emptyList() }

    companion object {
        private val EXTRA = Fields.kinds.flatMap { it.fields }.toSet() + setOf("type", "volume-title", "supplement-number", "division", "printing-number", "original-author") - setOf("note", "title")
    }
}

internal object CslNumbers {
    private val ONE = Regex("""^[A-Za-z]{0,3}\d+[A-Za-z]{0,3}$""")
    fun isNumeric(s: String): Boolean { val t = s.trim().split(Regex("""\s*[,&–-]\s*|\s+and\s+""")); return t.isNotEmpty() && t.all { ONE.matches(it) } }
    fun several(s: String): Boolean = Regex("""\d[A-Za-z]{0,3}\s*(?:[-–,&]|and|et|und|y)\s*[A-Za-z]{0,3}\d""").containsMatchIn(s)
    /** Each number in [s] put through [of], what stands between them as it is read. */
    fun each(s: String, dash: String, of: (Int) -> String): String {
        val t = Regex("""[A-Za-z]{0,3}\d+[A-Za-z]{0,3}""").replace(s.trim()) { m -> m.value.toIntOrNull()?.let(of) ?: m.value }
        return t.replace(Regex("""\s*[-–]\s*"""), dash).replace(Regex("""\s*,\s*"""), ", ").replace(Regex("""\s*&\s*"""), " & ")
    }
    fun roman(n: Int): String { if (n !in 1..3999) return "$n"; var x = n; val sb = StringBuilder(); for ((v, r) in listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")) while (x >= v) { sb.append(r); x -= v }; return sb.toString() }
    fun letters(k: Int): String { var n = k; val sb = StringBuilder(); do { sb.insert(0, 'a' + n % 26); n = n / 26 - 1 } while (n >= 0); return sb.toString() }
    fun unletters(s: String): Int { var n = 0; for (c in s) n = n * 26 + (c - 'a' + 1); return n - 1 }
    fun plain(d: Double): String = Json.text(d)

    /** "321-28" as [format] writes a run of pages. */
    fun pages(s: String, format: String, dash: String): String {
        return Regex("""([A-Za-z]*)(\d+)([A-Za-z]*)\s*[-–—]+\s*([A-Za-z]*)(\d+)([A-Za-z]*)""").replace(s) { m ->
            val (p1, a, s1, p2, b0, s2) = m.destructured
            if (s1.isNotEmpty() || s2.isNotEmpty() || p1 != p2 && p2.isNotEmpty()) return@replace p1 + a + s1 + dash + p2 + b0 + s2
            val b = if (b0.length < a.length) a.take(a.length - b0.length) + b0 else b0
            if (format.isEmpty()) return@replace p1 + a + dash + p2 + b0
            val x = a.toLongOrNull(); val y = b.toLongOrNull(); if (x == null || y == null || x >= y) return@replace p1 + a + dash + p2 + b0
            fun cut(least: Int): String { if (a.length != b.length) return b; var i = 0; while (i < b.length - least && a[i] == b[i]) i++; return b.substring(i) }
            val end = when (format) {
                "expanded" -> p1 + b
                "minimal" -> cut(1); "minimal-two" -> cut(2)
                "chicago", "chicago-15", "chicago-16" -> when { x < 100 || x % 100 == 0L -> b; x % 100 in 1..9 -> cut(1); else -> { val c = cut(2); if (format != "chicago-16" && a.length == 4 && c.length == 3) b else c } }
                else -> b
            }
            p1 + a + dash + end
        }.replace(Regex("""\s*,\s*"""), ", ").replace(Regex("""\s*&\s*"""), " & ")
    }
}
