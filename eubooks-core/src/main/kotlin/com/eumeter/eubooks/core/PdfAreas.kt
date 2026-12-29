package com.eumeter.eubooks.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
        fun holds(g: Glyph) = g.x + g.w / 2 in x..r && g.y - g.size * 0.3f in y..b
        fun holds(u: Run) = (u.x + u.r) / 2 in x..r && u.y - u.size * 0.3f in y..b
        fun touches(o: Area, pad: Float = 0f) = x < o.r + pad && o.x < r + pad && y < o.b + pad && o.y < b + pad
        fun take(o: Area) { x = min(x, o.x); y = min(y, o.y); r = max(r, o.r); b = max(b, o.b) }
    }

    /** Letters in a row without a wide gap or an upright rule. */
    class Run(val x: Float, var r: Float, val y: Float, val size: Float, var chars: Int, var letters: Int, var said: String) {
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
                if (u != null && g.x - u.r < g.size * 1.1f && by.none { it[0] > u!!.r - 1f && it[0] < g.x + 1f }) { u.r = max(u.r, g.x + g.w); u.chars += g.text.length; u.letters += l; if (u.said.length < 12) u.said += g.text }
                else { u = Run(g.x, g.x + g.w, g.y, g.size, g.text.length, l, g.text); out += u }
            }
        }
        return out.sortedWith(compareBy({ it.y }, { it.x }))
    }

    private fun rowsOf(us: List<Run>): List<List<Run>> { val out = ArrayList<ArrayList<Run>>(); for (u in us) { val l = out.lastOrNull(); if (l != null && u.y - l[0].y < u.size * 0.4f) l += u else out += arrayListOf(u) }; return out }

    fun find(p: PdfPage, gs: List<Glyph>, pics: List<PdfImage>): List<Area> {
        val ink = p.ink.filter { !(it.w > p.width * 0.9f && it.h > p.height * 0.8f) }
        if (ink.isEmpty() && pics.isEmpty()) return emptyList()
        val upright = upright(ink); val runs = runs(gs, upright); val letters = runs.sumOf { it.letters }
        val out = ArrayList<Area>()

        // ── figures: drawings that hang together ──
        for (d in drawings(p, ink.filter { !(it.plain && it.fill && it.h > 14 && it.w > 60) })) {
            val a = d.a; val inside = runs.filter { a.holds(it) }
            // a frame with round corners, a tint with one odd corner: text that fills it is text
            val filled = inside.sumOf { ((it.r - it.x) * it.size).toDouble() } / ((a.r - a.x) * (a.b - a.y)).coerceAtLeast(1f)
            val prose = inside.count { it.prose && it.r - it.x > (a.r - a.x) * 0.55f }
            // nothing drawn but its edge: a frame, whatever stands in it (code, a few words)
            if (d.odd in 1..8 && d.inner == 0 && inside.isNotEmpty()) { if (rowsOf(inside).size >= 2 && inside.sumOf { it.letters } < letters * 0.85) out += Area(Kind.FRAME, a.x, a.y, a.r, a.b); continue }
            if (d.odd >= 1 && a.r - a.x > 40 && a.b - a.y > 24 && prose < 3 && !(prose >= 1 && filled > 0.3)) { a.drawn = d.odd; out += a }
            else if (d.odd in 1..12 && prose >= 2 && inside.sumOf { it.letters } < letters * 0.85) out += Area(Kind.FRAME, a.x, a.y, a.r, a.b)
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
            out += b
        }

        // ── tables between level rules of one length ──
        for (group in level.filter { it[2] - it[1] > 60 }.groupBy { (it[1] / 4).toInt() to (it[2] / 4).toInt() }.values) {
            val rules = group.sortedBy { it[0] }; var from = 0
            while (from < rules.size - 1) {
                var to = from; val x0 = rules[from][1] - 3; val x1 = rules[from][2] + 3
                while (to + 1 < rules.size) {
                    val rows = rowsOf(runs.filter { it.y > rules[to][0] && it.y - it.size * 0.3f < rules[to + 1][0] && it.x < x1 && it.r > x0 })
                    val many = rows.count { r -> r.size >= 2 && r.none { it.prose && it.r - it.x > (x1 - x0) * 0.6f } }
                    if (rows.isEmpty() && rules[to + 1][0] - rules[to][0] > 6 || rows.any { r -> r.any { it.x < x0 - 3 || it.r > x1 + 3 } } || many * 2 < rows.size) break
                    to++
                }
                if (to > from) { val a = Area(Kind.TABLE, x0, rules[from][0] - 1, x1, rules[to][0] + 1)
                    // (its head row may stand over the first rule)
                    rowsOf(runs.filter { it.y < rules[from][0] + 1 && it.y > rules[from][0] - it.size * 1.6f }).lastOrNull()?.let { r ->
                        if (r.size >= 2 && r.none { it.prose || it.caption || it.x < x0 || it.r > x1 }) a.y = r.minOf { it.y - it.size } }
                    if (rowsOf(runs.filter { a.holds(it) }).count { it.size >= 2 } >= 2 && out.none { it.touches(a, -1f) }) out += a }
                from = to + 1
            }
        }
        return out
    }

    /** A figure's own words: short, and close to it or to words that are its own already. */
    private fun labels(a: Area, runs: List<Run>) {
        repeat(4) {
            var grew = false
            for (u in runs) {
                if (u.prose || u.letters > 24 || u.caption || a.holds(u) && u.x >= a.x && u.r <= a.r) continue
                val near = Area(Kind.FIGURE, u.x, u.y - u.size * 0.8f, u.r, u.y + u.size * 0.25f)
                if (!a.touches(near, u.size * 0.7f)) continue
                // not the end of a line of text that stands beside or over the figure
                if (runs.any { it !== u && it.prose && !a.holds(it) && abs(it.y - u.y) < it.size * 1.6f && abs(it.size - u.size) < 0.6f }) continue
                val y0 = a.y; val x0 = a.x; val r0 = a.r; val b0 = a.b
                a.take(near); if (a.y < y0 - 0.5f || a.x < x0 - 0.5f || a.r > r0 + 0.5f || a.b > b0 + 0.5f) grew = true
            }
            if (!grew) return
        }
    }

    private class Drawing(val a: Area, var odd: Int) { /** Odd strokes that are not its whole edge. */ var inner = 0; val odds = ArrayList<PdfStroke>() }

    /** The strokes that hang together, found on a coarse net laid over the page. */
    private fun drawings(p: PdfPage, ink: List<PdfStroke>): List<Drawing> {
        val step = 7f; val cols = (p.width / step).toInt() + 2; val rows = (p.height / step).toInt() + 2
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
        for (d in sets.values) d.inner = d.odds.count { it.w < (d.a.r - d.a.x) * 0.94f || it.h < (d.a.b - d.a.y) * 0.9f }
        return sets.values.toList()
    }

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
