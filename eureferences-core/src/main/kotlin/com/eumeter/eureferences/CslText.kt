package com.eumeter.eureferences

/**
 * TEXT AS A CITATION STYLE WRITES IT: what a style and a title ask for (italics, small capitals, quotation marks inside
 * quotation marks), put together, with the stops and commas that meet at a join settled. Written from the CSL 1.0.2
 * specification and from what comes out of other programs, no line of another processor in it (docs/EUREFERENCES.md
 * "The styles").
 */
data class Look(val italic: Boolean = false, val bold: Boolean = false, val smallCaps: Boolean = false, val underline: Boolean = false, /** 1 raised, -1 lowered. */ val up: Int = 0)

/** A citation or an entry, finished: its stretches in order, each with one look. */
class Rich(val parts: List<Part>) {
    class Run(val text: String, val look: Look)
    /** [kind]: "" in the line, "left-margin" the number before a hanging entry, "right-inline" what follows it, "block" and "indent" lines of their own. */
    class Part(val kind: String, val runs: List<Run>) { val text: String get() = runs.joinToString("") { it.text } }

    val runs: List<Run> get() = parts.flatMap { it.runs }
    /** The words alone; a number at the margin is followed by a tab's width. */
    val text: String by lazy {
        val sb = StringBuilder()
        for ((i, p) in parts.withIndex()) {
            if (i > 0 && (p.kind == "block" || p.kind == "indent" || parts[i - 1].kind.let { it == "block" || it == "indent" })) sb.append('\n')
            val t = p.text; sb.append(t)
            if (p.kind == "left-margin" && i < parts.lastIndex && !t.endsWith(" ")) sb.append(' ')
        }
        sb.toString().trim()
    }
    val isEmpty: Boolean get() = parts.all { p -> p.runs.all { it.text.isBlank() } }
    /** As [Styled], which knows italics and nothing else. */
    fun styled(): Styled {
        val t = StringBuilder(); val it = ArrayList<IntRange>()
        for ((i, p) in parts.withIndex()) {
            if (i > 0 && parts[i - 1].kind == "left-margin" && !t.endsWith(" ")) t.append(' ') else if (i > 0 && p.kind in setOf("block", "indent")) t.append(' ')
            for (r in p.runs) { if (r.look.italic && r.text.isNotEmpty()) { val last = it.lastOrNull(); if (last != null && last.last + 1 == t.length) it[it.lastIndex] = last.first until t.length + r.text.length else it += t.length until t.length + r.text.length }; t.append(r.text) }
        }
        return Styled(t.toString(), it)
    }
    fun html(): String = parts.joinToString("") { p -> val x = p.runs.joinToString("") { html(it) }; if (p.kind.isEmpty()) x else "<div class=\"csl-${p.kind}\">$x</div>" }

    companion object {
        val EMPTY = Rich(emptyList())
        fun of(text: String) = Rich(listOf(Part("", listOf(Run(text, Look())))))
        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        private fun html(r: Run): String {
            var t = esc(r.text); val l = r.look
            if (l.smallCaps) t = "<span style=\"font-variant:small-caps;\">$t</span>"
            if (l.underline) t = "<span style=\"text-decoration:underline;\">$t</span>"
            if (l.up > 0) t = "<sup>$t</sup>" else if (l.up < 0) t = "<sub>$t</sub>"
            if (l.bold) t = "<b>$t</b>"; if (l.italic) t = "<i>$t</i>"
            return t
        }
    }
}

// ── the tree a style builds ──────────────────────────────────────────────

internal sealed class Blob
/** Words. [fixed]: a capital rule leaves them alone (a "nocase" stretch). */
internal class Lit(val text: String, val fixed: Boolean = false) : Blob()
/** Parts set together: looks, signs around them, quotation marks. [flip]: markup of a title, which turns a look it stands in back. */
internal class Box(val kids: List<Blob>, val look: Map<String, String> = emptyMap(), val prefix: String = "", val suffix: String = "", val quotes: Boolean = false, val display: String = "", val flip: Boolean = false,
    /** Signs around it are the style's own outside its look; a layout's are inside. */ val inside: Boolean = false, val tag: Any? = null, /** The mark that opened it in the title itself. */ val mark: String = "") : Blob()

internal object CslText {
    /** A field's text with the markup titles carry (<i>, <b>, <sup>, <sub>, small capitals, "nocase") and its quotation marks, as a tree. */
    fun field(s: String): Blob {
        if (s.none { it == '<' || it == '"' || it == '\'' || it == '“' || it == '”' || it == '‘' || it == '’' || it == '«' }) return Lit(s)
        return Reader(s).read()
    }

    private class Reader(val s: String) {
        private class Open(val end: String, val look: Map<String, String>, val fixed: Boolean, val quotes: Boolean, val from: String) { val kids = ArrayList<Blob>(); val sb = StringBuilder() }
        private val TAGS = listOf(
            Triple("<i>", "</i>", mapOf("font-style" to "italic")), Triple("<b>", "</b>", mapOf("font-weight" to "bold")), Triple("<sup>", "</sup>", mapOf("vertical-align" to "sup")), Triple("<sub>", "</sub>", mapOf("vertical-align" to "sub")),
            Triple("<sc>", "</sc>", mapOf("font-variant" to "small-caps")), Triple("<span style=\"font-variant:small-caps;\">", "</span>", mapOf("font-variant" to "small-caps")), Triple("<span style=\"font-variant: small-caps;\">", "</span>", mapOf("font-variant" to "small-caps")),
            Triple("<span class=\"nocase\">", "</span>", emptyMap()),
        )
        fun read(): Blob {
            val open = arrayListOf(Open("", emptyMap(), false, false, ""))
            fun put(o: Open) { if (o.sb.isNotEmpty()) { o.kids += Lit(o.sb.toString(), open.any { it.fixed }); o.sb.clear() } }
            fun begin(o: Open) { put(open.last()); open += o }
            fun close() { val o = open.last(); put(o); open.removeAt(open.lastIndex); open.last().kids += Box(o.kids, o.look, quotes = o.quotes, flip = true, mark = if (o.quotes) o.from else "") }
            /** Something opened that never closed was only words. */
            fun giveUp(o: Open) { put(o); val at = open.indexOf(o); open.removeAt(at); val p = open[at - 1]; p.sb.append(o.from); put(p); p.kids += o.kids; p.sb.append(o.sb) }
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '<') {
                    val t = TAGS.firstOrNull { s.startsWith(it.first, i) }
                    if (t != null && s.indexOf(t.second, i) > 0) { begin(Open(t.second, t.third, t.third.isEmpty(), false, t.first)); i += t.first.length; continue }
                    val at = open.indexOfLast { it.end.isNotEmpty() && it.end[0] == '<' && s.startsWith(it.end, i) }
                    if (at > 0) { val e = open[at].end; while (open.lastIndex > at) giveUp(open.last()); close(); i += e.length; continue }
                }
                val before = if (i == 0) ' ' else s[i - 1]; val after = if (i + 1 < s.length) s[i + 1] else ' '
                val opens = before.isWhitespace() || before in "([{-–—/“‘\"'>" ; val shuts = after.isWhitespace() || !after.isLetterOrDigit()
                when {
                    c == '“' -> { begin(Open("”", emptyMap(), false, true, "“")) }
                    c == '‘' && !s.substring(i + 1).startsWith("s ") -> { begin(Open("’", emptyMap(), false, true, "‘")) }
                    c == '«' -> { begin(Open("»", emptyMap(), false, true, "«")) }
                    (c == '”' || c == '»') && open.any { it.end == c.toString() } -> { while (open.last().end != c.toString()) giveUp(open.last()); close() }
                    c == '"' && open.any { it.end == "\"" } && !(opens && !shuts) -> { while (open.last().end != "\"") giveUp(open.last()); close() }
                    c == '"' && opens && after != ' ' -> begin(Open("\"", emptyMap(), false, true, "\""))
                    c == '’' && open.last().end == "’" && shuts -> close()
                    c == '\'' && open.last().end == "'" && shuts && !opens -> close()
                    c == '\'' && opens && !after.isWhitespace() && Regex("'(?=[\\s.,;:!?)\\]]|$)").find(s, i + 1) != null -> begin(Open("'", emptyMap(), false, true, "'"))
                    c == '\'' -> open.last().sb.append('’')
                    else -> open.last().sb.append(c)
                }
                i++
            }
            while (open.size > 1) giveUp(open.last())
            put(open[0])
            return if (open[0].kids.size == 1) open[0].kids[0] else Box(open[0].kids)
        }
    }

    // ── capitals ─────────────────────────────────────────────────────────

    private val SMALL = ("a about above across afore after against al along alongside amid amidst among amongst an and anenst apropos apud around as aside astride at athwart atop barring before behind below beneath beside besides between beyond but by circa " +
        "despite d’ d' down during et except for forenenst from given in inside into lest like modulo near next nor notwithstanding of off on onto or out over per plus pro qua sans since so than that the through thru throughout thruout till to toward towards under underneath until unto up upon versus vs. v. vs v via vis-à-vis with within without yet " +
        "according to ahead of apart from as for as of as per as regards aside from back to because of close to due to except for far from inside of instead of near to next to on to out from out of outside of prior to pursuant to rather than regardless of such as that of up to where as or").split(' ').filter { it.isNotEmpty() }.toSet() - setOf("according", "ahead", "apart", "back", "because", "close", "due", "far", "instead", "outside", "prior", "pursuant", "rather", "regardless", "regards", "such", "where")

    private fun up1(c: Char): Char = c.uppercase().let { if (it.length == 1) it[0] else c }
    private fun low1(c: Char): Char = c.lowercase().let { if (it.length == 1) it[0] else c }

    /** [b] with the capitals [case] asks for; [english] says whether title capitals are for it. */
    fun cased(b: Blob, case: String?, english: Boolean = true): Blob {
        if (case == null) return b
        val lits = ArrayList<Lit>(); fun walk(x: Blob) { when (x) { is Lit -> lits += x; is Box -> x.kids.forEach(::walk) } }; walk(b)
        val all = lits.joinToString("") { it.text }; if (all.isEmpty()) return b
        val fixed = BooleanArray(all.length); var at = 0
        for (l in lits) { if (l.fixed) for (k in at until at + l.text.length) fixed[k] = true; at += l.text.length }
        val c = all.toCharArray()
        fun firstUp(from: Int, to: Int) { var k = from; while (k < to && !c[k].isLetterOrDigit()) k++; if (k < to && !fixed[k]) c[k] = up1(c[k]) }
        when (case) {
            "lowercase" -> for (k in c.indices) if (!fixed[k]) c[k] = low1(c[k])
            "uppercase" -> for (k in c.indices) if (!fixed[k]) c[k] = up1(c[k])
            // a name written with its capital inside (bioRxiv, medRxiv, arXiv, eLife) is left as its owner writes it
            "capitalize-first" -> { var k = 0; while (k < c.size && c[k].isWhitespace()) k++; var e = k; while (e < c.size && !c[e].isWhitespace()) e++
                if (k < c.size && !fixed[k] && (k + 1 until e).none { c[it].isUpperCase() }) c[k] = up1(c[k]) }
            "capitalize-all" -> words(all) { f, t -> if (low(all, f, t)) firstUp(f, t) }
            "sentence" -> {
                val shout = all.any { it.isLetter() } && all.none { it.isLetter() && it.isLowerCase() }
                var first = true
                words(all) { f, t -> if (shout) for (k in f until t) if (!fixed[k]) c[k] = low1(c[k]); if (first) { if (shout || low(all, f, t)) firstUp(f, t); first = false } }
            }
            "title" -> if (english) {
                val spans = ArrayList<IntRange>(); words(all) { f, t -> spans += f until t }
                for ((n, r) in spans.withIndex()) {
                    val f = r.first; val t = r.last + 1
                    val word = all.substring(f, t).lowercase(); val bare = word.trim { !it.isLetterOrDigit() && it != '.' }
                    val opens = n == 0 || all.substring(0, f).trimEnd().let { p -> val e = p.trimEnd('"', '”', '’', '»'); e.isNotEmpty() && e.last() in ":?!" } || (f > 0 && all.substring(0, f).trimEnd().lastOrNull()?.let { it in "—–" } == true && all[f - 1] == ' ')
                    val joined = f > 0 && all[f - 1] in "-–/" || t < all.length && all[t] in "-–/"
                    val stop = bare.trimEnd('.') in SMALL || bare in SMALL
                    if (!low(all, f, t)) continue
                    if (stop && !opens && n != spans.lastIndex) continue
                    if (joined && stop && !opens) continue
                    firstUp(f, t)
                }
            }
        }
        var p = 0; val new = HashMap<Lit, Lit>()
        for (l in lits) { new[l] = Lit(c.concatToString(p, p + l.text.length), l.fixed); p += l.text.length }
        return swap(b) { new[it] ?: it }
    }
    private fun low(s: String, f: Int, t: Int): Boolean { var any = false; for (k in f until t) { if (s[k].isUpperCase()) return false; if (s[k].isLetter()) any = true }; return any }
    private inline fun words(s: String, each: (Int, Int) -> Unit) {
        var i = 0
        while (i < s.length) { while (i < s.length && (s[i].isWhitespace() || s[i] in "-–—/:")) i++; val f = i; while (i < s.length && !(s[i].isWhitespace() || s[i] in "-–—/" || s[i] == ':')) i++; if (i > f) each(f, i) }
    }
    /** The same tree with each word-part put through [of]. */
    fun swap(b: Blob, of: (Lit) -> Lit): Blob = when (b) { is Lit -> of(b); is Box -> Box(b.kids.map { swap(it, of) }, b.look, b.prefix, b.suffix, b.quotes, b.display, b.flip, b.inside, b.tag, b.mark) }
    fun bare(b: Blob): Blob = swap(b) { if ('.' in it.text) Lit(it.text.replace(".", ""), it.fixed) else it }
    /** Whether there is anything to read in it. */
    fun blank(b: Blob?): Boolean = when (b) { null -> true; is Lit -> b.text.isEmpty(); is Box -> b.kids.all { blank(it) } }

    /** What is compared: no markup, no marks. */
    fun plain(s: String): String = s.replace(Regex("<[^>]*>"), "").trim()
    private fun key(s: String): String { val sb = StringBuilder(); for (c in Platform.nfkd(s)) { if (c.category == CharCategory.NON_SPACING_MARK) continue; if (c in "“”‘’\"'«»") continue; if (sb.isEmpty() && !c.isLetterOrDigit()) continue; sb.append(low1(c)) }; return sb.toString() }
    private fun rank(c: Char) = if (c.isWhitespace()) 0 else if (c.isDigit()) 2 else if (c.isLetter()) 3 else 1
    /** As a reader of the list expects it: accents and capitals count only between words that are else the same. */
    fun collate(a: String, b: String): Int {
        val x = key(a); val y = key(b); val n = minOf(x.length, y.length)
        for (i in 0 until n) { val p = x[i]; val q = y[i]; if (p != q) { val r = rank(p) - rank(q); return if (r != 0) r else p.compareTo(q) } }
        if (x.length != y.length) return x.length - y.length
        return a.lowercase().compareTo(b.lowercase()).let { if (it != 0) it else -a.compareTo(b) }
    }

    // ── put together ─────────────────────────────────────────────────────

    class Marks(val open: String, val close: String, val innerOpen: String, val innerClose: String, /** American: a stop or a comma goes inside the closing mark. */ val inQuote: Boolean)
    private class Seg(var text: String, val look: Look, val shut: Boolean = false, val opens: Boolean = false, val part: Int = 0)

    fun finish(b: Blob?, m: Marks): Rich {
        if (b == null) return Rich.EMPTY
        val segs = ArrayList<Seg>(); val kinds = arrayListOf(""); var part = 0
        fun with(l: Look, b: Box): Look {
            if (b.look.isEmpty()) return l
            var x = l
            for ((k, v) in b.look) x = when (k) {
                "font-style" -> x.copy(italic = if (b.flip) !x.italic else v == "italic" || v == "oblique")
                "font-weight" -> x.copy(bold = if (b.flip) !x.bold else v == "bold")
                "font-variant" -> x.copy(smallCaps = if (b.flip) !x.smallCaps else v == "small-caps")
                "text-decoration" -> x.copy(underline = v == "underline")
                "vertical-align" -> x.copy(up = if (v == "sup") 1 else if (v == "sub") -1 else 0)
                else -> x
            }
            return x
        }
        // round brackets inside round brackets are square
        var round = 0
        fun go(b: Blob, l: Look, deep: Int) {
            when (b) {
                is Lit -> if (b.text.isNotEmpty()) segs += Seg(b.text, l, part = part)
                is Box -> {
                    if (b.display.isNotEmpty()) { part = kinds.size; kinds += b.display }
                    val inner = with(l, b); val out = if (b.inside) inner else l
                    val turns = b.prefix.endsWith("(") && b.suffix.startsWith(")"); val square = turns && round % 2 == 1; if (turns) round++
                    if (b.prefix.isNotEmpty()) segs += Seg(if (square) b.prefix.dropLast(1) + "[" else b.prefix, out, part = part)
                    // the kind of mark a title was typed with counts while it stands in no others
                    val outer = deep % 2 == 0 && !(deep == 0 && b.mark.isNotEmpty() && (b.mark == "'" || b.mark == m.innerOpen && b.mark != m.open))
                    // marks of another language typed into a title are its own and stay
                    val typed = if (b.mark.isEmpty() || b.mark in "\"'" || b.mark == m.open || b.mark == m.innerOpen) null else when (b.mark) { "“" -> "”"; "‘" -> "’"; "«" -> "»"; else -> null }
                    if (b.quotes) segs += Seg(if (typed != null) b.mark else if (outer) m.open else m.innerOpen, if (b.flip) inner else out, opens = true, part = part)
                    for (k in b.kids) go(k, inner, if (b.quotes) deep + 1 else deep)
                    if (b.quotes) segs += Seg(if (typed != null) typed else if (outer) m.close else m.innerClose, if (b.flip) inner else out, shut = true, part = part)
                    if (b.suffix.isNotEmpty()) segs += Seg(if (square) "]" + b.suffix.drop(1) else b.suffix, out, part = part)
                    if (turns) round--
                    if (b.display.isNotEmpty()) { part = kinds.size; kinds += "" }
                }
            }
        }
        go(b, Look(), 0)
        settle(segs, m)
        // neighbours of one look are one run
        val parts = ArrayList<Rich.Part>(); var runs = ArrayList<Rich.Run>(); var now = -1; val sb = StringBuilder(); var look = Look()
        fun run() { if (sb.isNotEmpty()) runs.add(Rich.Run(sb.toString(), look)); sb.clear() }
        for (s in segs) {
            if (s.text.isEmpty()) continue
            if (s.part != now) { run(); if (runs.isNotEmpty()) parts += Rich.Part(kinds[now], runs); runs = ArrayList(); now = s.part }
            if (s.look != look) { run(); look = s.look }
            sb.append(s.text)
        }
        run(); if (runs.isNotEmpty()) parts += Rich.Part(kinds[now.coerceAtLeast(0)], runs)
        return Rich(parts.filter { it.kind.isNotEmpty() || it.text.isNotBlank() })
    }

    /** What becomes of a sign meeting another at a join: the pair, as one reads it. */
    private val MEET: Map<String, String> = HashMap<String, String>().also { m ->
        fun row(a: String, vararg p: String) { for (x in p) { val (b, r) = x.split('>'); m[a + b] = r } }
        row("!", ".>!", "?>!?", ":>!", ",>!,", ";>!;", "!>!")
        row("?", "!>?!", ".>?", ":>?", ",>?,", ";>?;", "?>?")
        row(".", "!>.!", "?>.?", ":>.:", ",>.,", ";>.;", ".>.")
        row(":", "!>!", "?>?", ".>:", ",>:,", ";>:;", ":>:")
        row(",", "!>,!", "?>,?", ":>,:", ".>,.", ";>,;", ",>,")
        row(";", "!>!", "?>?", ":>;", ".>;", ",>;,", ";>;")
    }

    private fun settle(l: ArrayList<Seg>, m: Marks) {
        var i = 0
        while (i < l.size) {
            val b = l[i]; if (b.text.isEmpty()) { i++; continue }
            var j = i - 1; while (j >= 0 && l[j].text.isEmpty()) j--
            if (j < 0 || l[j].part != b.part) { i++; continue }
            val a = l[j]; val x = a.text.last(); val y = b.text.first()
            // after a closing mark: the sign goes inside it where the language does that
            if (a.shut && !b.shut && y in ".,") {
                var k = j - 1; while (k >= 0 && (l[k].text.isEmpty() || l[k].shut)) k--
                if (k >= 0) {
                    val z = l[k].text.last()
                    if (m.inQuote) { if (z in ".,;:!?") { val r = MEET["$z$y"]; if (r != null && r.length == 1) { l[k].text = l[k].text.dropLast(1) + r; b.text = b.text.drop(1); continue } ; if (z == y) { b.text = b.text.drop(1); continue } }
                        l[k].text += y; b.text = b.text.drop(1); continue }
                    else if (y == '.' && z in ".!?") { b.text = b.text.drop(1); continue }
                }
            }
            if (a.shut || b.shut || a.opens) { if (x == ' ' && y == ' ') { b.text = b.text.drop(1); continue }; i++; continue }
            if (x == ' ' && y == ' ') { b.text = b.text.drop(1); if (b.text.isEmpty()) { i++ }; continue }
            val r = MEET["$x$y"]
            if (r != null) {
                if (r.length == 1) { a.text = a.text.dropLast(1) + r; b.text = b.text.drop(1); continue }
            }
            i++
        }
    }
}
