package com.eumeter.eubooks.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * THE PARTS OF A PAGE THAT STAND APART FROM ITS TEXT, by what is drawn round and in them ([PdfPage.ink], its pictures):
 * a figure (its strokes, pictures and labels are one picture), a frame or tinted box of text (read by itself, not line by
 * line with the text beside it), a table between its rules. [PdfBook] takes their letters out of the page first; what is
 * left is the running text, and only that decides columns and paragraphs.
 */
internal object PdfAreas {
    enum class Kind { FIGURE, FRAME, TABLE }
    class Area(val kind: Kind, var x: Float, var y: Float, var r: Float, var b: Float) {
        /** How many strokes or pictures it was found by. */
        var drawn = 1
        /** A table's level rules, from the top. */
        var rules: List<Float> = emptyList()
        /** A picture that stands in it cannot be read; and there is nothing else in it. */
        var lost = false; var bare = false
        fun holds(g: Glyph) = g.x + g.w / 2 in x..r && g.y - g.size * 0.3f in y..b
        fun holds(u: Run) = (u.x + u.r) / 2 in x..r && u.y - u.size * 0.3f in y..b
        fun touches(o: Area, pad: Float = 0f) = x < o.r + pad && o.x < r + pad && y < o.b + pad && o.y < b + pad
        fun take(o: Area) { x = min(x, o.x); y = min(y, o.y); r = max(r, o.r); b = max(b, o.b) }
    }

    /** Letters in a row without a wide gap or an upright rule. */
    class Run(val x: Float, var r: Float, val y: Float, val size: Float, var chars: Int, var letters: Int, var said: String, /** What it is set in. */ val face: Any? = null) {
        /** Reads as a line of running text: many letters, close together. */
        val prose get() = letters >= 25 && letters > chars * 0.6f
        val caption get() = CAPTION.containsMatchIn(said)
    }

    fun runs(gs: List<Glyph>, posts: List<FloatArray>): List<Run> {
        val out = ArrayList<Run>()
        for (row in gs.filter { it.text.isNotBlank() }.groupBy { (it.y * 2).toInt() }.values) {
            var u: Run? = null; val at = row[0].y - row[0].size * 0.3f; val by = posts.filter { it[1] < at && it[2] > at }
            for (g in row.sortedBy { it.x }) {
                val l = g.text.count { it.isLetter() }
                if (u != null && g.x - u.r < min(g.size, max(u.size, g.size * 0.7f)) * 1.1f && by.none { it[0] > u!!.r - 1f && it[0] < g.x + 1f }) { u.r = max(u.r, g.x + g.w); u.chars += g.text.length; u.letters += l; if (u.said.length < 12) u.said += g.text }
                else { u = Run(g.x, g.x + g.w, g.y, g.size, g.text.length, l, g.text, g.set); out += u }
            }
        }
        return out.sortedWith(compareBy({ it.y }, { it.x }))
    }

    /** A TINT BEHIND SOME WORDS OF A LINE, or a line round them (as web pages print code), is how the words look: it is no drawing, no frame, and parts nothing. Each with its letters. */
    fun tinted(ink: List<PdfStroke>, gs: List<Glyph>): List<Pair<PdfStroke, List<Glyph>>> = ink.filter { s -> (s.fill || !s.plain) && s.h in 5f..40f && s.w > 3f }.mapNotNull { s ->
        val on = gs.filter { it.text.isNotBlank() && it.x + it.w / 2 in s.x..s.x + s.w && it.y - it.size * 0.3f in s.y..s.y + s.h }
        (s to on).takeIf { on.any { g -> g.text[0].isLetter() } && on.all { abs(it.y - on[0].y) < it.size * 0.4f } && s.h < on.maxOf { it.size } * 2f } }

    private fun rowsOf(us: List<Run>): List<List<Run>> { val out = ArrayList<ArrayList<Run>>(); for (u in us) { val l = out.lastOrNull(); if (l != null && u.y - l[0].y < u.size * 0.4f) l += u else out += arrayListOf(u) }; return out }

    fun find(p: PdfPage, gs: List<Glyph>, pics: List<PdfImage>): List<Area> {
        val ink = p.ink.filter { !(it.w > p.width * 0.9f && it.h > p.height * 0.8f) }
        val upright = upright(ink); val runs = runs(gs, upright); val letters = runs.sumOf { it.letters }
        val out = ArrayList<Area>()
        val tints = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<PdfStroke, Boolean>()); for ((s, _) in tinted(ink, gs)) tints += s
        // (a label's tint at the edge of something drawn belongs to the drawing)
        tints.removeAll(ink.filter { it !in tints && it.h > 2.5f }.flatMap { o -> tints.filter { o.h > it.h && o.x < it.x + it.w + 0.5f && o.x + o.w > it.x - 0.5f && o.y < it.y + it.h + 0.5f && o.y + o.h > it.y - 0.5f &&
            !(o.x < it.x - 1 && o.x + o.w > it.x + it.w + 1 && o.y < it.y - 1 && o.y + o.h > it.y + it.h + 1) } }.toSet())

        // ── figures: drawings that hang together ──
        for (d in drawings(p, ink.filter { !(it.plain && it.fill && it.h > 14 && it.w > 60) && it !in tints })) {
            val a = d.a; val inside = runs.filter { a.holds(it) }
            // lines of text that go on past its sides: it lies behind them, and parts nothing
            if (d.odd <= 12 && runs.count { it.letters >= 5 && it.y in a.y..a.b && (it.x < a.x - 3 && it.r > a.x + 3 || it.x < a.r - 3 && it.r > a.r + 3) } >= 3) continue
            // a frame with round corners, a tint with one odd corner: text that fills it is text
            val filled = inside.sumOf { ((it.r - it.x) * it.size).toDouble() } / ((a.r - a.x) * (a.b - a.y)).coerceAtLeast(1f)
            val prose = inside.count { it.prose && it.r - it.x > (a.r - a.x) * 0.55f }
            // nothing drawn but its edge: a frame, whatever stands in it (code, a few words)
            if (d.odd in 1..8 && d.inner == 0 && inside.isNotEmpty()) { if (rowsOf(inside).size >= 2 && inside.sumOf { it.letters } < letters * 0.85) out += Area(Kind.FRAME, a.x, a.y, a.r, a.b); continue }
            if (d.odd >= 1 && a.r - a.x > 40 && a.b - a.y > 24 && prose < 3 && !(prose >= 1 && filled > 0.3)) { a.drawn = d.odd; out += a }
            else if (d.odd in 1..12 && prose >= 2 && inside.sumOf { it.letters } < letters * 0.85) out += Area(Kind.FRAME, a.x, a.y, a.r, a.b)
        }
        // what is drawn of level and upright strokes alone (a box plot, bars, a map of small squares, points in a frame) is a figure too
        // where there is far more drawing than writing in it; a table is the other way round
        for (d in drawings(p, ink.filter { it !in tints }, 16f)) {
            val a = d.a; val inside = runs.filter { a.holds(it) }
            if (a.r - a.x > 40 && a.b - a.y > 24 && d.marks >= 6 && d.marks > inside.size * 2 && inside.none { it.prose } && out.none { it.kind == Kind.FRAME && it.touches(a) }) { a.drawn = d.marks; out += a }
        }
        for (im in pics) out += Area(Kind.FIGURE, im.x, im.y, im.x + im.w, im.y + im.h).also { it.drawn = 9 }
        // drawings and pictures of one figure: near each other, with no line of text between them
        fun parted(a: Area, b: Area): Boolean { val y0 = min(a.b, b.b); val y1 = max(a.y, b.y); val x0 = min(a.x, b.x); val x1 = max(a.r, b.r)
            return runs.any { (it.prose || it.caption) && it.y in y0..y1 + it.size && it.x < x1 && it.r > x0 && !a.holds(it) && !b.holds(it) } }
        var more = true
        while (more) more = run {
            for (i in out.indices) for (j in i + 1 until out.size) if (out[i].kind == Kind.FIGURE && out[j].kind == Kind.FIGURE && out[i].touches(out[j], 14f) && !parted(out[i], out[j])) { out[i].take(out[j]); out[i].drawn += out[j].drawn; out.removeAt(j); return@run true }
            false }
        for (a in out) if (a.kind == Kind.FIGURE) labels(a, runs)
        // one odd stroke by itself is an ornament or a rule drawn by hand, not a figure
        out.removeAll { it.kind == Kind.FIGURE && it.drawn < 2 && runs.none { u -> it.holds(u) } }

        // ── tables between level rules of one length (the edges of tinted rows are such rules too) ──
        val lines = level(ink.flatMap { s -> if (s.plain && s.fill && s.h >= 2.5f) listOf(PdfStroke(s.x, s.y, s.w, 0f, true, false), PdfStroke(s.x, s.y + s.h, s.w, 0f, true, false)) else listOf(s) })
        // where a row's cells after the first begin, end and have their middle
        fun edges(r: List<Run>) = r.drop(1).map { floatArrayOf(it.x, it.r, (it.x + it.r) / 2) }
        /** Two cells of one column: they begin, end or have their middle at one place. */
        fun under(a: FloatArray, b: FloatArray) = a.indices.any { abs(a[it] - b[it]) < 3 }
        /** Many rows with something only left and many with something only right: two texts side by side, each with lines of its own, and no table. */
        fun beside(rows: List<List<Run>>, x0: Float, x1: Float): Boolean { val lone = rows.filter { it.size == 1 && it[0].r - it[0].x < (x1 - x0) * 0.6f }.map { it[0].x < x0 + (x1 - x0) * 0.1f }
            return min(lone.count { it }, lone.count { !it }) * 6 > rows.size }
        fun tables(least: Int) { for (group in lines.filter { it[2] - it[1] > 60 }.groupBy { (it[1] / 4).roundToInt() to (it[2] / 4).roundToInt() }.values) {
            val rules = group.sortedBy { it[0] }; var from = 0
            while (from < rules.size - 1) {
                var to = from; var full = from; val x0 = rules[from][1] - 3; val x1 = rules[from][2] + 3; val wide = (x1 - x0) * 0.6f; val known = ArrayList<FloatArray>()
                while (to + 1 < rules.size) {
                    val rows = rowsOf(runs.filter { it.y > rules[to][0] && it.y - it.size * 0.3f < rules[to + 1][0] && it.x < x1 && it.r > x0 })
                    // (a caption under a table's last rule ends it; one with many lines under it stands between the rules of two figures)
                    if (rows.any { r -> r.any { it.caption } } && (to > from || rows.size > 3 && rows.count { r -> r.any { it.prose && it.r - it.x > wide } } >= 2)) break
                    // between two rules stands a row, or some, each of them cells or what a cell goes on with; no lines of text right across, and no two columns of text
                    if (rows.isEmpty() && rules[to + 1][0] - rules[to][0] > 6 || rows.any { r -> r.any { it.x < x0 - 3 || it.r > x1 + 3 } } || rows.count { r -> r.any { it.prose && it.r - it.x > wide && it.x < x0 + (x1 - x0) * 0.1f } } * 2 > rows.size ||
                        rows.size > 2 && rows.none { it.size >= 2 } || rows.size >= 8 && beside(rows, x0, x1) || rows.count { r -> r.count { it.prose } >= 2 } > 8) break
                    // (one table keeps its columns: cells that stand under none of those above are another's, and so is a line between the two)
                    val here = rows.filter { it.size >= 2 }.map(::edges)
                    if (known.isNotEmpty() && here.isNotEmpty() && here.all { r -> r.count { x -> known.any { under(it, x) } } * 2 < r.size }) { to = full; break }
                    known += here.flatten(); to++; if (here.isNotEmpty()) full = to
                }
                if (to - from >= least - 1) { val a = Area(Kind.TABLE, x0, rules[from][0] - 1, x1, rules[to][0] + 1)
                    // (its head row may stand over the first rule)
                    rowsOf(runs.filter { it.y < rules[from][0] + 1 && it.y > rules[from][0] - it.size * 1.6f }).lastOrNull()?.let { r ->
                        if (r.size >= 2 && r.none { it.prose || it.caption || it.x < x0 || it.r > x1 }) a.y = r.minOf { it.y - it.size } }
                    // (and rows with no tint of their own under the last tinted one, their cells under those above)
                    val under = rowsOf(runs.filter { it.y - it.size * 0.3f > a.b && it.x > x0 && it.r < x1 }); var last = a.b
                    if (to - from >= least - 1 && known.size >= 4) for (r in under) { if (r[0].y - last > r[0].size * 2f || runs.none { a.holds(it) && abs(it.size - r[0].size) < 0.3f } || r.any { it.caption } || edges(r).let { e -> e.isEmpty() && last == a.b || e.count { x -> known.any { under(it, x) } } * 2 < e.size }) break; last = r[0].y; a.b = r[0].y + r[0].size * 0.4f }
                    a.rules = rules.subList(from, to + 1).map { it[0] }
                    // A FEW RULES ARE A PAGE'S HEAD AND FOOT, OR A BOX'S EDGES, AS OFTEN AS A TABLE'S: a table between them has columns,
                    // rows with a cell under or over another row's. Between two alone it has no lines of running text either
                    val rows = rowsOf(runs.filter { a.holds(it) }); val cells = rows.filter { it.size >= 2 }
                    val even = cells.count { r -> edges(r).any { x -> cells.any { o -> o !== r && edges(o).any { under(it, x) } } } }
                    val columns = to - from >= 5 || if (to - from >= 2) even * 3 >= rows.size && !beside(rows, x0, x1) else even * 2 >= rows.size && rows.none { r -> r.any { it.prose && it.r - it.x > wide * 0.75f } }
                    // (two upright rules from the first to the last make cells of anything)
                    val boxed = upright.count { it[0] > x0 + 8 && it[0] < x1 - 8 && it[1] < rules[from][0] + 3 && it[2] > rules[to][0] - 3 } >= 2
                    if (!(cells.size >= 2 && columns || boxed && cells.isNotEmpty())) { from++; continue }
                    if (out.none { it.touches(a, -1f) }) out += a }
                from = to + 1
            }
        } }
        // (many rules under each other are a table's, though a tinted row of it with two lines would look like a box)
        tables(5)

        // ── frames and tinted boxes ──
        val level = level(ink)
        val boxes = ArrayList<Area>()
        for (s in ink) if (s.plain && s.w > 60 && s.h > 9) boxes += Area(Kind.FRAME, s.x, s.y, s.x + s.w, s.y + s.h)
        for ((i, u) in upright.withIndex()) for (v in upright.drop(i + 1)) if (u[2] - u[1] > 18 && abs(u[1] - v[1]) < 2 && abs(u[2] - v[2]) < 2 && abs(v[0] - u[0]) > 60 &&
            listOf(u[1], u[2]).all { y -> level.any { abs(it[0] - y) < 2 && it[1] < min(u[0], v[0]) + 3 && it[2] > max(u[0], v[0]) - 3 } }) boxes += Area(Kind.FRAME, min(u[0], v[0]), u[1], max(u[0], v[0]), u[2])
        // one box under the other with the same sides is one box (a tint laid behind each line)
        val joined = ArrayList<Area>()
        for (b in boxes.sortedBy { it.y }) { val on = joined.lastOrNull { abs(it.x - b.x) < 2 && abs(it.r - b.r) < 2 && b.y < it.b + 3 }; if (on != null) on.take(b) else if (joined.none { it.x <= b.x + 1 && it.y <= b.y + 1 && it.r >= b.r - 1 && it.b >= b.b - 1 }) joined += b }
        for (b in joined) {
            // one beside the other is a table's cells
            fun beside(a: Area, o: Area) = o.y < a.b - 4 && o.b > a.y + 4 && (abs(o.r - a.x) < 3 || abs(a.r - o.x) < 3)
            if (boxes.any { it !== b && beside(b, it) }) continue
            if (boxes.count { it !== b && it.x > b.x - 3 && it.r < b.r + 3 && it.y > b.y - 3 && it.b < b.b + 3 && it.r - it.x < b.r - b.x - 6 && boxes.any { o -> o !== b && beside(it, o) } } >= 2) continue
            if (joined.any { it !== b && it.y < b.b - 4 && it.b > b.y + 4 && (abs(it.r - b.x) < 3 || abs(b.r - it.x) < 3) }) continue
            // a rule at its edge that goes on past it, or level and upright rules within it: cells, however narrow the ones beside it
            if (level.any { (abs(it[0] - b.y) < 2 || abs(it[0] - b.b) < 2) && it[1] < b.x + 3 && it[2] > b.r - 3 && (it[1] < b.x - 10 || it[2] > b.r + 10) }) continue
            if (upright.any { it[0] > b.x + 4 && it[0] < b.r - 4 && it[1] < b.y + 3 && it[2] > b.b - 3 } && level.any { it[0] > b.y + 4 && it[0] < b.b - 4 && it[1] < b.x + 3 && it[2] > b.r - 3 }) continue
            if (out.any { it.touches(b, -1f) }) continue
            val inside = runs.filter { b.holds(it) }
            if (runs.any { it.y - it.size * 0.3f in b.y..b.b && !b.holds(it) && it.x < b.r - 3 && it.r > b.x + 3 } || inside.any { it.x < b.x - 3 || it.r > b.r + 3 }) continue
            if (rowsOf(inside).size < 2 || inside.sumOf { it.letters } > letters * 0.85) continue
            // (a listing's lines are often counted outside its frame, on its left: the numbers are its own)
            val count = runs.filter { it.r <= b.x + 1 && it.r > b.x - 24 && it.y > b.y && it.y < b.b + 2 && it.said.all(Char::isDigit) }
            if (count.size >= 3 && count.size * 2 >= rowsOf(inside).size) b.x = count.minOf { it.x } - 1
            // (a drawing of boxes with a few short words in and round them, not a box of text)
            val drawn = inside.none { it.letters >= 12 } && level.count { it[0] > b.y + 4 && it[0] < b.b - 4 && it[1] > b.x - 1 && it[2] < b.r + 1 } >= 2 && upright.count { it[0] > b.x + 4 && it[0] < b.r - 4 && it[1] > b.y - 1 && it[2] < b.b + 1 } >= 2
            out += if (drawn) Area(Kind.FIGURE, b.x, b.y, b.r, b.b) else b
        }

        tables(2)
        // ── words set into the text ──
        out += inlays(runs.filter { u -> out.none { it.holds(u) } })
        return out
    }

    /**
     * WORDS SET INTO THE TEXT, which goes round them: a quotation pulled out of it, a box with no frame, a note in the
     * margin. They are set in another size or face than the text, on lines of their own, and beside them the text is
     * narrower than right above or below them. Read line by line with it, both would be spoilt.
     */
    private fun inlays(runs: List<Run>): List<Area> {
        fun most(key: (Run) -> Any?) = runs.filter { it.prose }.groupBy(key).maxByOrNull { e -> e.value.sumOf { it.letters } }?.key
        val size = most { it.size } as Float? ?: return emptyList(); val face = most { it.face }
        fun text(u: Run) = abs(u.size - size) < size * 0.06f && u.face == face
        class Set(val runs: ArrayList<Run>, val a: Area)
        val sets = ArrayList<Set>()
        for (u in runs) { if (text(u)) continue
            val near = Area(Kind.FRAME, u.x, u.y - u.size, u.r, u.y + u.size * 0.3f)
            val on = sets.firstOrNull { s -> u.y - s.runs.last().y < max(u.size, s.runs.last().size) * 2.4f && u.x < s.a.r && u.r > s.a.x }
            if (on != null) { on.runs += u; on.a.take(near) } else sets += Set(arrayListOf(u), near) }
        return sets.filter { s -> val a = s.a; val rows = rowsOf(s.runs)
            val beside = runs.filter { text(it) && it.prose.or(it.letters >= 8) && it.y > a.y && it.y - it.size * 0.6f < a.b && (it.r < a.x + 1 || it.x > a.r - 1) }
            if (rows.size < 2 || beside.size < 2 || s.runs.sumOf { it.letters } < 8 || runs.any { it !in s.runs && it.x < a.r && it.r > a.x && it.y > a.y && it.y - it.size * 0.6f < a.b } || rows.count { r -> beside.any { abs(it.y - r[0].y) < size * 0.15f } } * (if (abs(s.runs[0].size - size) > size * 0.15f) 2 else 3) > rows.size) return@filter false
            // the lines right above and below reach over into its place from the side where the text beside it stands
            val near = runs.filter { text(it) && (it.y in a.y - size * 4..a.y + size * 0.3f || it.y in a.b..a.b + size * 4) && min(it.r, a.r) - max(it.x, a.x) > (a.r - a.x) * 0.3f }
            val left = beside.filter { it.r < a.x }.maxOfOrNull { it.r }; val right = beside.filter { it.x > a.r }.minOfOrNull { it.x }
            val over = near.count { left != null && it.x < left - size * 2 || right != null && it.r > right + size * 2 }
            over >= 1 && over * 2 >= near.size || a.r - a.x < (beside.maxOf { it.r } - beside.minOf { it.x }) * 0.6f && runs.none { text(it) && it.prose && it.x < a.r && it.r > a.x } }.map { it.a }
    }

    /** A figure's own words: short, and close to it or to words that are its own already. */
    private fun labels(a: Area, runs: List<Run>) {
        // what the text is set in, and what the figure's words are set in where that is something else: those are known a little further off
        val text = runs.filter { it.prose && !a.holds(it) }.map { it.face }.toSet()
        repeat(4) {
            val own = runs.filter { a.holds(it) }.map { it.face }.toSet() - text
            var grew = false
            for (u in runs) {
                // (numbers in a face the text does not have are an axis's, though no other word stands in the figure yet)
                val its = u.face in own || own.isEmpty() && u.letters == 0 && u.face !in text
                if (!its && (u.prose || u.letters > 24) || u.caption || a.holds(u) && u.x >= a.x && u.r <= a.r) continue
                val near = Area(Kind.FIGURE, u.x, u.y - u.size * 0.8f, u.r, u.y + u.size * 0.25f)
                if (!a.touches(near, u.size * (if (its) 2.2f else 0.7f))) continue
                // not the end of a line of text that stands beside or over the figure
                if (runs.any { it !== u && (it.prose || it.caption) && !a.holds(it) && abs(it.y - u.y) < it.size * 1.6f && abs(it.size - u.size) < 0.6f }) continue
                val y0 = a.y; val x0 = a.x; val r0 = a.r; val b0 = a.b
                a.take(near); if (a.y < y0 - 0.5f || a.x < x0 - 0.5f || a.r > r0 + 0.5f || a.b > b0 + 0.5f) grew = true
            }
            if (!grew) return
        }
    }

    private class Drawing(val a: Area, var odd: Int) { /** Odd strokes that are not its whole edge. */ var inner = 0; val odds = ArrayList<PdfStroke>()
        /** How much is drawn: rules, however many pieces they come in, areas, and odd strokes. */
        var marks = 0 }

    /** The strokes that hang together, found on a coarse net laid over the page; on a [wide] one, with all that lies inside them. */
    private fun drawings(p: PdfPage, ink: List<PdfStroke>, wide: Float? = null): List<Drawing> {
        val step = wide ?: 7f; val cols = (p.width / step).toInt() + 2; val rows = (p.height / step).toInt() + 2
        val net = IntArray(cols * rows); val at = IntArray(ink.size); val lead = ArrayList<Int>().apply { add(0) }
        fun root(i: Int): Int { var k = i; while (lead[k] != k) k = lead[k]; return k }
        for ((n, s) in ink.withIndex()) {
            val c0 = (s.x / step).toInt().coerceIn(0, cols - 1); val c1 = ((s.x + s.w) / step).toInt().coerceIn(0, cols - 1)
            val r0 = (s.y / step).toInt().coerceIn(0, rows - 1); val r1 = ((s.y + s.h) / step).toInt().coerceIn(0, rows - 1)
            val me = lead.size; lead += me; at[n] = me
            for (r in r0..r1) for (c in c0..c1) {
                // a frame is its edge, not what lies in it
                if (s.plain && !s.fill && r != r0 && r != r1 && c != c0 && c != c1) continue
                val k = r * cols + c; if (net[k] == 0) net[k] = me else { val a = root(net[k]); val b = root(me); if (a != b) lead[max(a, b)] = min(a, b) }
            }
        }
        val sets = HashMap<Int, Drawing>()
        for ((n, s) in ink.withIndex()) {
            val a = Area(Kind.FIGURE, s.x, s.y, s.x + s.w, s.y + s.h)
            val d = sets.getOrPut(root(at[n])) { Drawing(a, 0) }; if (d.a !== a) d.a.take(a); if (!s.plain) { d.odd++; if (d.odds.size < 20) d.odds += s }
        }
        if (wide != null) {
            val of = ink.indices.groupBy { root(at[it]) }.mapValues { (_, n) -> n.map { ink[it] }.toMutableList() }.toMutableMap(); val all = sets.entries.sortedByDescending { (it.value.a.r - it.value.a.x) * (it.value.a.b - it.value.a.y) }.map { it.key }
            val out = ArrayList<Int>()
            for (k in all) { val a = sets.getValue(k).a; val into = out.firstOrNull { o -> sets.getValue(o).a.let { it.x <= a.x + 1 && it.r >= a.r - 1 && it.y <= a.y + 1 && it.b >= a.b - 1 } }; if (into != null) of.getValue(into) += of.getValue(k) else out += k }
            return out.map { k -> sets.getValue(k).also { d -> val ss = of.getValue(k); d.marks = level(ss).size + upright(ss).size + ticks(ss) + ss.count { !it.plain || it.fill && min(it.w, it.h) >= 2.5f } } }
        }
        // (a thick bar down one side, its ends cut aslant, is the edge too)
        for (d in sets.values) d.inner = d.odds.count { s -> val a = d.a; val wide = s.w > (a.r - a.x) * 0.94f; val tall = s.h > (a.b - a.y) * 0.9f
            !(wide && tall || tall && s.w < 8 && (s.x < a.x + 1 || s.x + s.w > a.r - 1) || wide && s.h < 8 && (s.y < a.y + 1 || s.y + s.h > a.b - 1)) }
        return sets.values.toList()
    }

    /** The short strokes along an axis, each height and each place counted once (a dashed rule is one). */
    private fun ticks(ink: List<PdfStroke>): Int { val s = ink.filter { it.plain && max(it.w, it.h) in 2f..5f && min(it.w, it.h) < 1.5f }
        return s.filter { it.w > it.h }.map { it.y.roundToInt() }.distinct().size + s.filter { it.h >= it.w }.map { it.x.roundToInt() }.distinct().size }

    /** Level lines as (y, from, to), the pieces of one line joined. */
    fun level(ink: List<PdfStroke>): List<FloatArray> = join(ink.filter { it.plain && it.h < 2.5f && it.w > 5 }.map { floatArrayOf(it.y + it.h / 2, it.x, it.x + it.w) } +
        ink.filter { it.plain && !it.fill && it.h >= 2.5f && it.w > 5 }.flatMap { listOf(floatArrayOf(it.y, it.x, it.x + it.w), floatArrayOf(it.y + it.h, it.x, it.x + it.w)) })
    /** Upright lines as (x, from, to). */
    fun upright(ink: List<PdfStroke>): List<FloatArray> = join(ink.filter { it.plain && it.w < 2.5f && it.h > 5 }.map { floatArrayOf(it.x + it.w / 2, it.y, it.y + it.h) }).take(300)
    private fun join(ls: List<FloatArray>): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        for (l in ls.sortedWith(compareBy({ (it[0] * 1.5f).toInt() }, { it[1] }))) { val o = out.lastOrNull(); if (o != null && abs(o[0] - l[0]) < 1f && l[1] < o[2] + 3) o[2] = max(o[2], l[2]) else out += l.copyOf() }
        return out
    }

    /** The first letters of a caption, its spaces gone. */
    private val CAPTION = Regex("""^(fig(ure|\.)?|table|tab\.|chart|plate|map|box|scheme|algorithm|listing|abb(ildung|\.)?|tabelle|tableau|figura|tabla|\u56F3|\u8868)[0-9IVX]+""", RegexOption.IGNORE_CASE)
}
