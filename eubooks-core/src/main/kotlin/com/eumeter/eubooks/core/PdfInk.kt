package com.eumeter.eubooks.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * WHAT IS DRAWN ON A PAGE BESIDE ITS LETTERS AND PICTURES: the rules of a table, the line of a fraction, the frame round
 * a box of text, the strokes of a figure. The converter ([PdfBook]) knows by them where a figure stands and that a line
 * of cells is a table. Only the place of each stroke is kept, never its look.
 *
 * Both platforms' PDF libraries walk a page operator by operator and hand each one here ([op]), so it is worked out once.
 */
class PdfInk {
    /** One subpath's box, in the page's own space (y up). [plain]: a rule or a frame, level and upright and no more; [fill]: an area, not a line. */
    class Box(var x0: Float, var y0: Float, var x1: Float, var y1: Float, var plain: Boolean, var fill: Boolean) {
        /** Where it began, how often it has turned a corner since, which way it goes now, and whether it came back: a curve that climbs in steps is level and upright too, and no frame. */
        internal val fx = x0; internal val fy = y0; internal var turns = 0; internal var way = 0; internal var shut = false
    }

    val boxes = ArrayList<Box>()
    private class State(val white: Boolean, val clip: FloatArray?)
    private var white = false
    private var clip: FloatArray? = null
    private val kept = ArrayList<State>()
    private var path = ArrayList<Box>()
    private var sub: Box? = null
    private var lx = 0f; private var ly = 0f
    private var clips = false

    fun clear() { boxes.clear(); kept.clear(); path = ArrayList(); sub = null; white = false; clip = null; clips = false }

    /** Before and after a form is drawn inside the page: it leaves nothing changed. */
    fun save() { if (kept.size < 500) kept += State(white, clip) }
    fun restore() { if (kept.isNotEmpty()) kept.removeAt(kept.size - 1).let { white = it.white; clip = it.clip } }

    /** [name]: the operator; [n]: its numbers; [m]: the matrix a b c d e f that stands at it. */
    fun op(name: String, n: FloatArray, m: () -> FloatArray) {
        fun at(i: Int, t: FloatArray): Pair<Float, Float> = (t[0] * n[i] + t[2] * n[i + 1] + t[4]) to (t[1] * n[i] + t[3] * n[i + 1] + t[5])
        fun line(x: Float, y: Float) { val s = sub ?: return
            if (abs(x - lx) > 0.6f && abs(y - ly) > 0.6f) s.plain = false
            val way = if (abs(x - lx) > 0.6f) 1 else if (abs(y - ly) > 0.6f) 2 else s.way
            if (way != s.way) { if (s.way != 0) s.turns++; s.way = way }
            s.shut = abs(x - s.fx) < 0.6f && abs(y - s.fy) < 0.6f
            s.x0 = min(s.x0, x); s.x1 = max(s.x1, x); s.y0 = min(s.y0, y); s.y1 = max(s.y1, y); lx = x; ly = y }
        fun begin(x: Float, y: Float) { lx = x; ly = y; sub = Box(x, y, x, y, true, false).also { if (path.size < MOST) path += it } }
        when (name) {
            "q" -> save()
            "Q" -> restore()
            "m" -> if (n.size >= 2) at(0, m()).let { (x, y) -> begin(x, y) }
            "l" -> if (n.size >= 2) at(0, m()).let { (x, y) -> line(x, y) }
            "c", "v", "y" -> if (n.size >= 4) { val t = m(); for (i in 0..n.size - 2 step 2) at(i, t).let { (x, y) -> line(x, y) }; sub?.plain = false }
            "re" -> if (n.size >= 4) { val t = m(); val (x, y) = at(0, t); begin(x, y); val x1 = n[0] + n[2]; val y1 = n[1] + n[3]
                for ((u, v) in listOf(x1 to n[1], x1 to y1, n[0] to y1, n[0] to n[1])) line(t[0] * u + t[2] * v + t[4], t[1] * u + t[3] * v + t[5]) }
            "h" -> sub?.let { it.shut = true; lx = it.fx; ly = it.fy }
            "W", "W*" -> clips = true
            "n" -> done(false, false)
            "S" -> done(true, false)
            "s" -> { sub?.shut = true; done(true, false) }
            "f", "F", "f*" -> done(!white, true)
            "B", "B*", "b", "b*" -> done(true, !white)
            "sh" -> clip?.let { add(Box(it[0], it[1], it[2], it[3], false, true)) }
            "g" -> white = n.isNotEmpty() && n[0] > 0.97f
            "rg" -> white = n.size >= 3 && n.all { it > 0.97f }
            "k" -> white = n.size >= 4 && n.all { it < 0.03f }
            "cs" -> white = false
            "sc", "scn" -> white = n.size == 3 && n.all { it > 0.97f } || n.size == 4 && n.all { it < 0.03f }
        }
    }

    private fun done(shown: Boolean, fill: Boolean) {
        // (a corner or two of a frame left open are drawn, and so is what turns more often than a frame has corners)
        if (shown) for (b in path) { b.fill = fill; if (b.turns > 4 || b.turns > 1 && !b.shut && !fill) b.plain = false; add(b) }
        if (clips && path.isNotEmpty()) { val c = clip
            var x0 = path.minOf { it.x0 }; var y0 = path.minOf { it.y0 }; var x1 = path.maxOf { it.x1 }; var y1 = path.maxOf { it.y1 }
            if (c != null) { x0 = max(x0, c[0]); y0 = max(y0, c[1]); x1 = min(x1, c[2]); y1 = min(y1, c[3]) }
            clip = floatArrayOf(x0, y0, x1, y1) }
        clips = false; path = ArrayList(); sub = null
    }

    private fun add(b: Box) {
        clip?.let { c -> b.x0 = max(b.x0, c[0]); b.y0 = max(b.y0, c[1]); b.x1 = min(b.x1, c[2]); b.y1 = min(b.y1, c[3]); if (b.x1 < b.x0 - 0.5f || b.y1 < b.y0 - 0.5f) return }
        // (a drawing of a hundred thousand strokes is one place on the page: what comes past the bound only widens the last)
        if (boxes.size >= MOST) boxes.last().let { l -> l.x0 = min(l.x0, b.x0); l.y0 = min(l.y0, b.y0); l.x1 = max(l.x1, b.x1); l.y1 = max(l.y1, b.y1); l.plain = false }
        else boxes += b
    }

    private companion object { const val MOST = 4000 }
}
