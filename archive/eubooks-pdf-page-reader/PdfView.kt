package com.eumeter.eubooks

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.eumeter.eubooks.core.PdfBox
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * THE PAGES OF A PDF ON THE SCREEN (docs/EUBOOKS.md, "A PDF is its pages"): where each page lies for the way
 * chosen (one page, continuous, two pages), how close it is looked at and where, and the hand on it. Beside the
 * reflow engine, not in it: nothing here sets text. The reader round it (bars, lists, highlights) is PdfReader.kt.
 */

/** One page where it lies in the window: [box] the part of it shown (points), [turn] quarter turns to the right, [dest] the pixels it covers. */
internal class Sheet(val page: Int, val box: PdfBox, val turn: Int, val dest: Rect) {
    /** Pixels a point. */
    val scale: Float = if (turn % 2 == 0) dest.width / box.w else dest.width / box.h

    /** A point of the window → the point of the page under it. */
    fun toPage(p: Offset): Offset {
        var dx = p.x - dest.center.x; var dy = p.y - dest.center.y
        repeat(turn) { val t = dx; dx = dy; dy = -t }
        return Offset(box.x + box.w / 2 + dx / scale, box.y + box.h / 2 + dy / scale)
    }

    /** The part of the page that [window] shows, in points; null when none of it does. */
    fun seen(window: Rect): PdfBox? {
        val r = dest.intersect(window)
        if (r.width <= 0f || r.height <= 0f) return null
        val a = toPage(r.topLeft); val b = toPage(r.bottomRight)
        val x0 = max(box.x, min(a.x, b.x)); val y0 = max(box.y, min(a.y, b.y)); val x1 = min(box.right, max(a.x, b.x)); val y1 = min(box.bottom, max(a.y, b.y))
        return if (x1 - x0 > 0.5f && y1 - y0 > 0.5f) PdfBox(x0, y0, x1 - x0, y1 - y0) else null
    }
}

/**
 * Where the reader is in a PDF and how it looks at it. [page] is the open page (the first of two side by side; in
 * continuous reading the one at the window's top, [dy] pixels of it gone above). [zoom] 1 is fitted: the whole page
 * (or both) in the window, or in continuous reading the page's width.
 */
internal class PdfViewState(val doc: PdfDoc, private val density: Float, private val pointer: Boolean) {
    var layout by mutableStateOf(PdfLayout.PAGE)
    var crop by mutableStateOf(PdfCrop.OFF)
    var turn by mutableStateOf(0)
    var coverAlone by mutableStateOf(true)
    var page by mutableStateOf(0)
    var zoom by mutableStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var dy by mutableStateOf(0f)
    var view by mutableStateOf(IntSize.Zero)
    /** Two fingers are on the page. */
    var pinching by mutableStateOf(false)
    /** The turn of a fitted page (curl, slide); a new one whenever the page was looked at closely in between. */
    var turner by mutableStateOf(TurnState())
    internal var zoomedAt = 0L

    private val gap get() = 10f * density
    private val edge get() = if (pointer) 10f * density else 0f
    val paged get() = layout != PdfLayout.SCROLL
    /** The fitted page, turned by the curl: nothing zoomed, no two fingers. */
    val flat get() = paged && zoom <= 1.001f && !pinching
    val maxZoom get() = 10f

    /** Page [i] as shown: its part, and that part's width and height once turned. */
    fun box(i: Int): PdfBox { doc.arrived; return doc.shown(i, crop) }
    private fun turned(b: PdfBox): Pair<Float, Float> = if (turn % 2 == 0) b.w to b.h else b.h to b.w

    // ── which pages stand together ──────────────────────────────────────────

    fun leafOf(p: Int): IntRange {
        val i = p.coerceIn(0, (doc.count - 1).coerceAtLeast(0))
        if (layout != PdfLayout.SPREAD) return i..i
        if (coverAlone && i == 0) return 0..0
        val a = if (coverAlone) i - (i - 1) % 2 else i - i % 2
        return a..min(a + 1, doc.count - 1)
    }
    fun leafAfter(p: Int): Int? = (leafOf(p).last + 1).takeIf { it < doc.count }
    fun leafBefore(p: Int): Int? = (leafOf(p).first - 1).takeIf { it >= 0 }?.let { leafOf(it).first }

    // ── where the pages lie ─────────────────────────────────────────────────

    /** Pixels a point for a leaf fitted whole into the window. */
    private fun fit(leaf: IntRange): Float {
        var w = 0f; var h = 0f
        for (i in leaf) { val (pw, ph) = turned(box(i)); w += pw; h = max(h, ph) }
        return min((view.width - 2 * edge) / w.coerceAtLeast(1f), (view.height - 2 * edge) / h.coerceAtLeast(1f)).coerceAtLeast(0.01f)
    }

    private fun leafSize(leaf: IntRange, z: Float): Size { val s = fit(leaf) * z; var w = 0f; var h = 0f; for (i in leaf) { val (pw, ph) = turned(box(i)); w += pw * s; h = max(h, ph * s) }; return Size(w, h) }

    /** The pages of the leaf holding [p], laid in the window at [z] times fitted, moved by [shift] from its middle. */
    fun leafSheets(p: Int, z: Float = zoom, shift: Offset = pan): List<Sheet> {
        if (view.width <= 0 || view.height <= 0 || doc.count == 0) return emptyList()
        val leaf = leafOf(p); val s = fit(leaf) * z; val all = leafSize(leaf, z)
        var x = view.width / 2f + shift.x - all.width / 2; val cy = view.height / 2f + shift.y
        return leaf.map { i ->
            val b = box(i); val (pw, ph) = turned(b)
            val left = x.roundToInt().toFloat(); val top = (cy - ph * s / 2).roundToInt().toFloat()
            x += pw * s
            Sheet(i, b, turn, Rect(left, top, left + pw * s, top + ph * s))
        }
    }

    private fun scrollScale(i: Int): Float = (view.width - 2 * edge) / turned(box(i)).first.coerceAtLeast(1f) * zoom
    private fun scrollHeight(i: Int): Float = turned(box(i)).second * scrollScale(i)

    private fun scrollSheets(): List<Sheet> {
        if (view.width <= 0 || view.height <= 0 || doc.count == 0) return emptyList()
        val out = ArrayList<Sheet>()
        val w = (view.width - 2 * edge) * zoom
        val left = (view.width / 2f + pan.x - w / 2).roundToInt().toFloat()
        var y = -dy; var i = page.coerceIn(0, doc.count - 1)
        while (i < doc.count && y < view.height && out.size < 40) {
            val h = scrollHeight(i)
            out += Sheet(i, box(i), turn, Rect(left, y.roundToInt().toFloat(), left + w, y.roundToInt() + h)); y += h + gap; i++
        }
        return out
    }

    /** The pages now in the window. */
    fun sheets(): List<Sheet> = if (paged) leafSheets(page) else scrollSheets()
    fun sheetAt(p: Offset): Sheet? = sheets().firstOrNull { it.dest.contains(p) }

    /** The page a place is kept by: the open one; in continuous reading the one that fills the window's upper part. */
    val current: Int get() {
        if (paged || doc.count == 0) return page.coerceIn(0, (doc.count - 1).coerceAtLeast(0))
        val p = page.coerceIn(0, doc.count - 1)
        return if (p < doc.count - 1 && scrollHeight(p) - dy < view.height * 0.35f) p + 1 else p
    }

    // ── moving ──────────────────────────────────────────────────────────────

    /** Everything back inside its bounds: the page never leaves the window, the book has a first and a last page. */
    fun settle() {
        if (doc.count == 0 || view.width <= 0) return
        if (paged) {
            zoom = zoom.coerceIn(1f, maxZoom)
            page = leafOf(page).first
            val all = leafSize(leafOf(page), zoom)
            val mx = max(0f, (all.width + 2 * edge - view.width) / 2); val my = max(0f, (all.height + 2 * edge - view.height) / 2)
            pan = Offset(pan.x.coerceIn(-mx, mx), pan.y.coerceIn(-my, my)); dy = 0f
            return
        }
        zoom = zoom.coerceIn(0.4f, maxZoom)
        var p = page.coerceIn(0, doc.count - 1); var d = dy
        while (d < 0 && p > 0) { p--; d += scrollHeight(p) + gap }
        if (d < 0) d = 0f
        while (p < doc.count - 1 && d >= scrollHeight(p) + gap) { d -= scrollHeight(p) + gap; p++ }
        // the last page's foot stops at the window's foot
        var rest = -d; var q = p
        while (q < doc.count && rest < view.height) { rest += scrollHeight(q) + if (q < doc.count - 1) gap else 0f; q++ }
        if (rest < view.height) {
            d -= view.height - rest
            while (d < 0 && p > 0) { p--; d += scrollHeight(p) + gap }
            if (d < 0) d = 0f
        }
        page = p; dy = d
        val mx = max(0f, ((view.width - 2 * edge) * zoom + 2 * edge - view.width) / 2)
        pan = Offset(pan.x.coerceIn(-mx, mx), 0f)
    }

    /** Moves what is seen by ([dx], [dy]) pixels (down and right are positive). False when it was already at its edge that way. */
    fun scrollBy(dx: Float, dyBy: Float): Boolean {
        val was = Triple(page, dy, pan)
        if (paged) pan = Offset(pan.x - dx, pan.y - dyBy) else { dy += dyBy; pan = Offset(pan.x - dx, 0f) }
        settle()
        return was != Triple(page, dy, pan)
    }

    /** Looks [z] times as close, the point under [at] staying where it is. */
    fun zoomAt(z: Float, at: Offset) {
        val to = z.coerceIn(if (paged) 1f else 0.4f, maxZoom); val r = to / zoom
        if (abs(r - 1f) < 0.0005f) return
        val c = Offset(view.width / 2f, view.height / 2f)
        if (paged) pan = at + (c + pan - at) * r - c
        else { pan = Offset((at + (c + pan - at) * r - c).x, 0f); dy = (dy + at.y) * r - at.y }
        zoom = to; zoomedAt = System.nanoTime()
        settle()
    }

    /** Opens page [p]; with [top], that many points from its top at the window's top where the way of reading allows. */
    fun goTo(p: Int, top: Float? = null) {
        val i = p.coerceIn(0, (doc.count - 1).coerceAtLeast(0))
        if (paged) {
            page = leafOf(i).first
            // looked at closely: the new page from its top
            pan = if (zoom > 1.001f) Offset(pan.x, Float.MAX_VALUE / 4) else Offset.Zero
        } else { page = i; dy = if (top != null && turn == 0) ((top - box(i).y).coerceAtLeast(0f) * scrollScale(i)) else 0f }
        settle()
    }

    /** The leaf after or before, at once (the fitted page's animated turn is [turner]'s). False at the book's end. */
    fun turnLeaf(d: Dir): Boolean {
        val to = (if (d == Dir.NEXT) leafAfter(page) else leafBefore(page)) ?: return false
        page = to
        pan = if (zoom > 1.001f) Offset(pan.x, if (d == Dir.NEXT) Float.MAX_VALUE / 4 else -Float.MAX_VALUE / 4) else Offset.Zero
        settle()
        return true
    }

    /** The page's width the window's width, from the page's top: read down it, then on. Continuous reading is that already. */
    fun fitWidth() {
        if (doc.count == 0 || view.width <= 0) return
        if (!paged) { zoom = 1f; pan = Offset.Zero; settle(); return }
        val all = leafSize(leafOf(page), 1f)
        zoom = ((view.width - 2 * edge) / all.width.coerceAtLeast(1f)).coerceIn(1f, maxZoom)
        pan = Offset(0f, Float.MAX_VALUE / 4); zoomedAt = System.nanoTime()
        settle()
    }

    /** As close as [b] of [sheet] filling the window's width, [at] staying at its height; or back to fitted when already close. */
    fun zoomToBlock(sheet: Sheet, b: PdfBox?, at: Offset) {
        if (zoom > 1.05f) { if (paged) { zoom = 1f; pan = Offset.Zero; settle() } else zoomAt(1f, at); zoomedAt = System.nanoTime(); return }
        val wide = if (b == null || turn != 0) 0f else b.w * sheet.scale
        val to = if (wide > 20f) (zoom * (view.width * 0.96f) / wide).coerceIn(1.3f, 6f) else 2.2f
        if (to / zoom < 1.12f) { zoomAt(2.2f, at); return }
        zoomAt(to, at)
        if (b != null && turn == 0) {
            // the block's middle to the window's middle
            val now = sheets().firstOrNull { it.page == sheet.page } ?: return
            val bx = now.dest.left + (b.x + b.w / 2 - now.box.x) * now.scale
            pan = Offset(pan.x + view.width / 2f - bx, pan.y); settle()
        }
    }
}

/** How the page's own colours are changed for the paper chosen; null: not at all. */
internal fun paperFilter(p: PdfPaper): ColorFilter? = when (p) {
    PdfPaper.ASIS -> null
    // light to dark, each colour's hue kept: the colours turned about and their hue turned back, set a little off black and white
    PdfPaper.DARK -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        0.494f, -1.230f, -0.124f, 0f, 232f,
        -0.366f, -0.370f, -0.124f, 0f, 232f,
        -0.366f, -1.230f, 0.736f, 0f, 232f,
        0f, 0f, 0f, 1f, 0f)))
    PdfPaper.SEPIA -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 0.94f, 0f, 0f, 0f,
        0f, 0f, 0.82f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f)))
}

internal fun paperColor(p: PdfPaper): Color = when (p) { PdfPaper.ASIS -> Color.White; PdfPaper.DARK -> Color(0xFF0D0D0D); PdfPaper.SEPIA -> Color(0xFFFFF0D1) }

/** A coloured box over the page's words: a highlight, the words being chosen, a place found. */
internal class PageMarkBox(val box: PdfBox, val color: Color, /** Drawn round (the mark of a note), not as a stretch of words. */ val dot: Boolean = false)

/** Draws the pages where they lie: the paper, the page as last drawn, over it the part drawn for looking closely, then the marks. */
internal fun DrawScope.drawSheets(doc: PdfDoc, sheets: List<Sheet>, paper: PdfPaper, filter: ColorFilter?, marks: (Int) -> List<PageMarkBox>) {
    doc.arrived
    for (s in sheets) {
        val c = s.dest.center
        val w = s.box.w * s.scale; val h = s.box.h * s.scale
        val ox = (c.x - w / 2).roundToInt().toFloat(); val oy = (c.y - h / 2).roundToInt().toFloat()
        rotate(90f * s.turn, c) {
            clipRect(ox, oy, ox + w, oy + h) {
                drawRect(paperColor(paper), Offset(ox, oy), Size(w, h))
                fun lay(d: Drawn) {
                    val dw = (d.box.w * s.scale).roundToInt(); val dh = (d.box.h * s.scale).roundToInt()
                    if (dw < 1 || dh < 1) return
                    // drawn at the very size it is shown: laid pixel on pixel, nothing smoothed
                    val exact = abs(dw - d.image.width) <= 1 && abs(dh - d.image.height) <= 1
                    drawImage(d.image, IntOffset.Zero, IntSize(d.image.width, d.image.height),
                        IntOffset((ox + (d.box.x - s.box.x) * s.scale).roundToInt(), (oy + (d.box.y - s.box.y) * s.scale).roundToInt()),
                        if (exact) IntSize(d.image.width, d.image.height) else IntSize(dw, dh),
                        colorFilter = filter, filterQuality = if (exact) FilterQuality.None else FilterQuality.Medium)
                }
                val base = doc.base(s.page)
                base?.let(::lay)
                doc.sharp(s.page)?.takeIf { base == null || it.perPoint > base.perPoint * 1.05f }?.let(::lay)
                for (m in marks(s.page)) if (m.dot) drawCircle(m.color, m.box.w * s.scale / 2, Offset(ox + (m.box.x + m.box.w / 2 - s.box.x) * s.scale, oy + (m.box.y + m.box.h / 2 - s.box.y) * s.scale))
                else drawRect(m.color, Offset(ox + (m.box.x - s.box.x) * s.scale, oy + (m.box.y - s.box.y) * s.scale), Size(m.box.w * s.scale, m.box.h * s.scale),
                    blendMode = if (paper == PdfPaper.DARK) BlendMode.SrcOver else BlendMode.Multiply)
            }
        }
    }
}

/** What the hand does on the pages, told to the reader. Points are the window's. */
internal class PdfHands(
    /** A click or a tap: never selects, never highlights. */
    val tap: (Offset) -> Unit,
    /** Whether words stand under a point (a mouse's drag from there selects; from elsewhere it moves the page). */
    val words: (Offset) -> Boolean,
    val press: (Offset) -> Unit, val pressMove: (Offset) -> Unit, val pressEnd: () -> Unit,
    val double: (Offset) -> Unit,
    /** The book's first or last page was asked past. */
    val limit: (Dir) -> Unit,
    /** The pointer stirred (a mouse moved without a button down). */
    val stir: (Offset) -> Unit,
    /** Whether a click at a point turns the page (its sides) or not (its middle): any book's rule, handed to the turner. */
    val zone: (Offset) -> Boolean = { false },
)

/**
 * THE PAGES, UNDER THE HAND. Fitted and paged, the page turns as a book's does (the family's curl, slide or none:
 * Turn.kt's [PageTurner], drawing page pictures). Looked at closely, or read continuously, the hand moves the page:
 * a drag pans (from words, with a mouse, it selects), the wheel scrolls, Ctrl+wheel and two fingers zoom about the
 * point under them, a double click or tap goes close to the column there and back. One push of the wheel is one
 * page when pages are fitted; continuous reading scrolls smoothly.
 */
@Composable
internal fun PdfSurface(state: PdfViewState, style: TurnStyle, paper: PdfPaper, ground: Color, marks: (Int) -> List<PageMarkBox>, hands: PdfHands, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val doc = state.doc
    val h by rememberUpdatedState(hands)
    val filter = paperFilter(paper)
    val look = PageLook(ground, Color.White, Color.Gray)
    var glide by androidx.compose.runtime.remember { mutableStateOf<Job?>(null) }
    val wheel = androidx.compose.runtime.remember { floatArrayOf(0f, 0f) }
    var wheeling by androidx.compose.runtime.remember { mutableStateOf<Job?>(null) }

    fun go(d: Dir) {
        if (state.flat) state.turner.launchTurn(scope, d, if (style == TurnStyle.SCROLL) TurnStyle.SLIDE else style)
        else if (!state.turnLeaf(d)) h.limit(d)
    }

    WantPages(state)

    Box(modifier.fillMaxSize().onSizeChanged { if (it != state.view) { state.view = it; state.settle() } }
        // two fingers: closer and further about the point between them, whatever lies under
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var two = false
                try {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val down = e.changes.filter { it.pressed }
                        if (down.isEmpty()) break
                        if (down.size >= 2 && down.all { it.type == PointerType.Touch }) {
                            if (!two) { two = true; state.pinching = true; state.turner = TurnState(); glide?.cancel() }
                            val z = e.calculateZoom(); val c = e.calculateCentroid(useCurrent = true); val p = e.calculatePan()
                            if (c != Offset.Unspecified) { state.zoomAt(state.zoom * z, c); state.scrollBy(-p.x, -p.y) }
                        }
                        if (two) e.changes.forEach { it.consume() }
                    }
                } finally { if (two) { state.pinching = false; if (state.zoom <= 1.02f && state.paged) { state.zoom = 1f; state.settle() } } }
            }
        }
        // the wheel, and the pointer's stir
        .pointerInput(Unit) {
            awaitPointerEventScope {
                var last = 0L; var way = 0
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: continue
                    if (e.type == PointerEventType.Move && c.type == PointerType.Mouse && !c.pressed) { h.stir(c.position); continue }
                    if (e.type != PointerEventType.Scroll) continue
                    val d = c.scrollDelta; val now = c.uptimeMillis
                    val w = sign(if (d.y != 0f) d.y else d.x).toInt()
                    val fresh = w != 0 && (now - last > WHEEL_STILL_MS || w != way)
                    when {
                        e.keyboardModifiers.isCtrlPressed -> if (d.y != 0f) state.zoomAt(state.zoom * if (d.y < 0) 1.18f else 1 / 1.18f, c.position)
                        state.flat -> if (fresh) go(if (w > 0) Dir.NEXT else Dir.PREV)
                        state.paged -> { val moved = state.scrollBy(d.x * 70f * density, d.y * 70f * density); if (!moved && fresh && d.y != 0f) go(if (w > 0) Dir.NEXT else Dir.PREV) }
                        else -> {
                            // continuous: what the wheel asked for is given over a few frames, so a notch glides
                            wheel[0] += d.x * 90f * density; wheel[1] += d.y * 90f * density
                            if (wheeling?.isActive != true) wheeling = scope.launch {
                                while (abs(wheel[0]) > 0.5f || abs(wheel[1]) > 0.5f) {
                                    withFrameNanos { }
                                    val tx = wheel[0] * 0.4f; val ty = wheel[1] * 0.4f; wheel[0] -= tx; wheel[1] -= ty
                                    if (!state.scrollBy(tx, ty)) { wheel[0] = 0f; wheel[1] = 0f }
                                }
                            }
                        }
                    }
                    if (w != 0) { way = w; last = now }
                    c.consume()
                }
            }
        }) {
        if (state.flat) {
            PageTurner(state = state.turner, style = if (style == TurnStyle.SCROLL) TurnStyle.SLIDE else style,
                canNext = state.leafAfter(state.page) != null, canPrev = state.leafBefore(state.page) != null, look = look,
                drawPage = { rel ->
                    drawRect(ground)
                    val p = when (rel) { 0 -> state.page; 1 -> state.leafAfter(state.page); else -> state.leafBefore(state.page) }
                    if (p != null) drawSheets(doc, state.leafSheets(p, 1f, Offset.Zero), paper, filter, marks)
                },
                onTurned = { d -> state.turnLeaf(d) },
                onTap = { p, _ -> h.tap(p) },
                onPress = { p -> h.press(p) }, onPressMove = { p -> h.pressMove(p) }, onPressEnd = { h.pressEnd() },
                modifier = Modifier.fillMaxSize(),
                onLimit = { d -> h.limit(d) }, onWords = { p -> h.words(p) }, onDouble = { p -> h.double(p) }, onZone = { p -> h.zone(p) })
        } else {
            Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                var lastUp = 0L; var lastAt = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    glide?.cancel()
                    val mouse = down.type == PointerType.Mouse
                    val slop = viewConfiguration.touchSlop
                    val onText = h.words(down.position)
                    val first: String = withTimeoutOrNull(if (mouse) Long.MAX_VALUE / 4 else viewConfiguration.longPressTimeoutMillis) {
                        var r: String? = null
                        while (r == null) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            r = when {
                                c == null || !c.pressed -> "up"
                                c.isConsumed -> "gone"
                                (c.position - down.position).getDistance() > slop -> if (mouse && onText) "press" else "drag"
                                else -> null
                            }
                        }
                        r
                    } ?: "press"
                    when (first) {
                        "up" -> {
                            val now = down.uptimeMillis
                            if (now - lastUp <= viewConfiguration.doubleTapTimeoutMillis && (down.position - lastAt).getDistance() < slop * 3) { lastUp = 0L; h.double(down.position) }
                            else { lastUp = now; lastAt = down.position; h.tap(down.position) }
                        }
                        "press" -> {
                            h.press(down.position)
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed || c.isConsumed) break
                                h.pressMove(c.position); c.consume()
                            }
                            h.pressEnd()
                        }
                        "drag" -> {
                            val tracker = VelocityTracker(); tracker.addPosition(down.uptimeMillis, down.position)
                            var at = down.position; var taken = false
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (c.isConsumed) { taken = true; break }
                                tracker.addPosition(c.uptimeMillis, c.position)
                                if (!c.pressed) break
                                state.scrollBy(at.x - c.position.x, at.y - c.position.y); at = c.position; c.consume()
                            }
                            // a finger's flick runs on and slows, as a list does
                            if (!mouse && !taken) {
                                val v = tracker.calculateVelocity(); val decay = splineBasedDecay<Float>(this)
                                glide = scope.launch {
                                    var px = 0f; var py = 0f
                                    launch { AnimationState(0f, -v.x).animateDecay(decay) { val d = value - px; px = value; if (!state.scrollBy(d, 0f)) cancelAnimation() } }
                                    AnimationState(0f, -v.y).animateDecay(decay) { val d = value - py; py = value; if (!state.scrollBy(0f, d)) cancelAnimation() }
                                }
                            }
                        }
                    }
                }
            }) {
                drawRect(ground)
                drawSheets(doc, state.sheets(), paper, filter, marks)
            }
        }
    }
}

/**
 * WHAT IS DRAWN, AND WHEN. The pages in the window are drawn at the size they are shown (so fitted they are sharp
 * to the pixel), up to a cap; closer than the cap, only the part in the window is drawn again at that closeness
 * once the hand has rested, over the page's own picture, which stays under it meanwhile. Then the neighbours, so a
 * turn has its page ready. Whatever was asked for and is no longer wanted is dropped by the next asking.
 */
@Composable
private fun WantPages(state: PdfViewState) {
    val doc = state.doc
    val host = LocalHost.current
    val cap = if (host.pointer) 2400f else 1800f
    class Want(val page: Int, val box: PdfBox, val px: Int, val keep: Boolean) { val key get() = "$page:${box.x.roundToInt()}:${box.y.roundToInt()}:${box.w.roundToInt()}:${box.h.roundToInt()}:$px" }
    fun want(s: Sheet, fitted: Boolean): Want {
        val per = min(s.scale, cap / max(s.box.w, s.box.h))
        return Want(s.page, s.box, (s.box.w * per).roundToInt(), fitted && per == s.scale)
    }
    val sheets = state.sheets()
    val seen = sheets.map { want(it, state.paged && state.zoom <= 1.001f || !state.paged && abs(state.zoom - 1f) < 0.001f) }
    val near: List<Want> = if (state.paged) listOfNotNull(state.leafAfter(state.page), state.leafBefore(state.page)).flatMap { p -> state.leafSheets(p, 1f, Offset.Zero).map { want(it, true) } }
        else sheets.firstOrNull()?.let { one -> listOf((sheets.lastOrNull()?.page ?: 0) + 1, one.page - 1).filter { it in 0 until doc.count }.map { p -> Want(p, state.box(p), seen.firstOrNull()?.px ?: 0, seen.firstOrNull()?.keep == true) } }.orEmpty()
    LaunchedEffect(seen.joinToString("|") { it.key }, near.joinToString("|") { it.key }, state.crop) {
        // a hand still changing how close it looks: wait for it to rest
        if (System.nanoTime() - state.zoomedAt < 200_000_000L) delay(140)
        for (w in seen) doc.draw(w.page, w.box, w.px, w.keep)
        doc.findContent(seen.map { it.page } + near.map { it.page }, state.crop)
        for (w in near) if (w.px > 0) doc.draw(w.page, w.box, w.px, w.keep)
    }
    // closer than a page's own picture holds: the part in the window, drawn at that closeness
    val window = Rect(0f, 0f, state.view.width.toFloat(), state.view.height.toFloat())
    val close = sheets.mapNotNull { s -> if (s.scale <= cap / max(s.box.w, s.box.h) * 1.05f) null else s.seen(window)?.let { s to it } }.sortedByDescending { it.second.w * it.second.h }.take(2)
    LaunchedEffect(close.joinToString("|") { (s, v) -> "${s.page}:${(v.x / 4).roundToInt()}:${(v.y / 4).roundToInt()}:${(v.w / 4).roundToInt()}:${(v.h / 4).roundToInt()}:${(s.scale * 50).roundToInt()}" }) {
        if (close.isEmpty()) { doc.dropSharp(); return@LaunchedEffect }
        delay(150)
        val most = if (host.pointer) 8_000_000f else 4_000_000f
        for ((s, v) in close) {
            val had = doc.sharp(s.page)
            if (had != null && abs(had.perPoint - s.scale) < s.scale * 0.03f && had.box.x <= v.x + 0.5f && had.box.y <= v.y + 0.5f && had.box.right >= v.right - 0.5f && had.box.bottom >= v.bottom - 0.5f) continue
            // a little more than is seen, so a small move has its picture already
            val mx = v.w * 0.12f; val my = v.h * 0.12f
            val x0 = max(s.box.x, v.x - mx); val y0 = max(s.box.y, v.y - my); val x1 = min(s.box.right, v.right + mx); val y1 = min(s.box.bottom, v.bottom + my)
            val per = min(s.scale, kotlin.math.sqrt(most / ((x1 - x0) * (y1 - y0)).coerceAtLeast(1f)))
            doc.drawSharp(s.page, PdfBox(x0, y0, x1 - x0, y1 - y0), per)
        }
    }
}
